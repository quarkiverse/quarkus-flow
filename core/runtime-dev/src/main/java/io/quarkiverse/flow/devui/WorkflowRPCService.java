package io.quarkiverse.flow.devui;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.MediaType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.WorkflowFormat;
import cloud.openworkflow.sdk.api.types.Input;
import cloud.openworkflow.sdk.api.types.SchemaInline;
import cloud.openworkflow.sdk.api.types.SchemaUnion;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.mermaid.Mermaid;
import io.quarkiverse.flow.internal.WorkflowInvocationMetadata;
import io.quarkiverse.flow.internal.WorkflowInvoker;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.arc.ManagedContext;
import io.quarkus.logging.Log;
import io.quarkus.runtime.annotations.JsonRpcDescription;
import io.smallrye.common.annotation.Blocking;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@ApplicationScoped
public class WorkflowRPCService {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowRPCService.class);
    private static final String RESULT_WITH_AGENTIC_SCOPE_CLASS = "dev.langchain4j.agentic.scope.ResultWithAgenticScope";
    private final Map<WorkflowDefinitionId, Workflow> registryCache = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<WorkflowOutput>> results = new ConcurrentHashMap<>();

    @Inject
    ObjectMapper objectMapper;

    @Inject
    WorkflowApplication workflowApplication;

    @Inject
    ExecutorService executor;

    public WorkflowRPCService() {
    }

    @PostConstruct
    void buildCache() {
        workflowApplication.workflowDefinitions().forEach((key, value) -> registryCache.put(key, value.workflow()));
    }

    @JsonRpcDescription("Get numbers of workflows available in the application")
    public int getNumbersOfWorkflows() {
        // refresh when we open the main devui
        buildCache();
        return registryCache.size();
    }

    @JsonRpcDescription("Get info about workflows")
    public List<WorkflowInfo> getWorkflows() {
        return registryCache.entrySet().stream()
                .map(w -> new WorkflowInfo(
                        w.getKey(),
                        w.getValue().getDocument().getSummary()))
                .toList();
    }

    @JsonRpcDescription("Generate a mermaid diagram from the workflow's definition")
    public MermaidDefinition generateMermaidDiagram(
            @JsonRpcDescription("Workflow's id") WorkflowDefinitionId id) {
        LOG.info("Generating a mermaid diagram from the workflow's definition '{}'", id.name());
        final Workflow w = Objects.requireNonNull(registryCache.get(id), "Workflow with id '" + id + "' not found");
        final MermaidDefinition mermaidDefinition = new MermaidDefinition(new Mermaid().from(w));
        if (mermaidDefinition.mermaid.isEmpty()) {
            LOG.warn("Workflow with id '{}' has no diagram available or failed to generate it", id.name());
        }
        return mermaidDefinition;
    }

    @JsonRpcDescription("Get the workflow definition")
    public String getWorkflowDefinition(
            @JsonRpcDescription("Workflow's id") WorkflowDefinitionId id) {
        final Workflow workflow = Objects.requireNonNull(registryCache.get(id), "Workflow with id '" + id + "' not found");

        try {
            return WorkflowFormat.JSON.mapper().writeValueAsString(workflow);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize workflow definition", e);
        }
    }

    @Blocking
    @JsonRpcDescription("Execute a workflow given an input and wait for its result")
    public WorkflowOutput executeWorkflow(
            @JsonRpcDescription("Workflow's id") WorkflowDefinitionId id,
            @JsonRpcDescription("Workflow's input") String input) {
        return prepare(id, input).run().get();
    }

    @Blocking
    @JsonRpcDescription("Start a workflow given an input, without waiting for its result")
    public StartedWorkflow startWorkflow(
            @JsonRpcDescription("Workflow's id") WorkflowDefinitionId id,
            @JsonRpcDescription("Workflow's input") String input) {
        Execution execution = prepare(id, input);
        String executionId = UUID.randomUUID().toString();
        results.put(executionId, CompletableFuture.supplyAsync(() -> runInRequestContext(execution), executor));
        return new StartedWorkflow(executionId, execution.instanceId());
    }

    @JsonRpcDescription("Wait for the result of a workflow started with startWorkflow. It can be read only once")
    public CompletionStage<WorkflowOutput> getWorkflowResult(
            @JsonRpcDescription("The executionId returned by startWorkflow") String executionId) {
        CompletableFuture<WorkflowOutput> result = results.remove(executionId);
        return result != null ? result
                : CompletableFuture.failedFuture(
                        new IllegalArgumentException("Execution '" + executionId + "' not found"));
    }

    private Execution prepare(WorkflowDefinitionId id, String input) {
        final Workflow workflow = Objects.requireNonNull(registryCache.get(id), "Workflow with id '" + id + "' not found");
        Optional<WorkflowInvoker> invoker = WorkflowInvocationMetadata.beanInvokerOf(workflow);
        Object parsedInput = parseStringIfNeeded(input);

        if (invoker.isPresent()) {
            // The bean starts the workflow by itself, so the instance id is unknown here.
            return new Execution(null,
                    () -> WorkflowOutput.completed(null, invokeBeanEntryPoint(invoker.get(), parsedInput)));
        }

        WorkflowInstance instance = workflowApplication.workflowDefinition(workflow).instance(parsedInput);
        return new Execution(instance.id(), () -> run(instance, id.name()));
    }

    private WorkflowOutput run(WorkflowInstance instance, String workflowName) {
        try {
            return WorkflowOutput.completed(instance.id(), instance.start().join().asJavaObject());
        } catch (CompletionException | CancellationException e) {
            LOG.error("Workflow '{}' failed, instanceId={}", workflowName, instance.id(), e);
            Throwable cause = e.getCause() == null ? e : e.getCause();
            return WorkflowOutput.failed(instance.id(), cause.toString());
        }
    }

    private WorkflowOutput runInRequestContext(Execution execution) {
        ManagedContext requestContext = Arc.container().requestContext();
        requestContext.activate();
        try {
            return execution.run().get();
        } finally {
            requestContext.terminate();
        }
    }

    @JsonRpcDescription("Get the JSON Schema for the workflow input, if present")
    public Map<String, Object> getInputSchema(
            @JsonRpcDescription("Workflow's id") WorkflowDefinitionId id) {

        Workflow wf = Objects.requireNonNull(registryCache.get(id), "Workflow with id '" + id + "' not found");

        Input input = wf.getInput();
        if (input == null) {
            return null;
        }

        SchemaUnion schemaUnion = input.getSchema();
        if (schemaUnion == null) {
            return null;
        }

        SchemaInline inline = schemaUnion.getSchemaInline();
        if (inline == null) {
            return null;
        }

        Object document = inline.getDocument();
        if (document == null) {
            return null;
        }

        if (document instanceof ObjectNode node) {
            // Convert the JSON tree into a plain Map so the browser sees the real schema
            @SuppressWarnings("unchecked")
            Map<String, Object> map = objectMapper.convertValue(node, Map.class);
            return map;
        }

        if (document instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> result = (Map<String, Object>) map;
            return result;
        }

        // Fallback: try to convert any other type to a Map
        @SuppressWarnings("unchecked")
        Map<String, Object> map = objectMapper.convertValue(document, Map.class);
        return map;
    }

    /**
     * Use Arc to obtain the bean and invoke the configured method.
     */
    private Object invokeBeanEntryPoint(WorkflowInvoker invoker, Object parsedInput) {
        String beanClassName = invoker.beanClassName();
        String methodName = invoker.methodName();

        if (Log.isDebugEnabled()) {
            LOG.debug("Invoking workflow via bean: {}#{}", beanClassName, methodName);
        }

        try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            Class<?> beanClass = Class.forName(beanClassName, true, cl);

            InstanceHandle<?> handle = Arc.container().instance(beanClass);
            if (!handle.isAvailable()) {
                throw new IllegalStateException(
                        "Bean invoker class '" + beanClassName + "' not available in CDI");
            }

            Object bean = handle.get();
            Method method = resolveInvokerMethod(beanClass, invoker);
            Object[] args = resolveArgumentsForMethod(method, parsedInput);

            return sanitizeResultForDevUI(method.invoke(bean, args));
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(
                    "Failed to invoke workflow via bean invoker: " + beanClassName + "#" + methodName, e);
        }
    }

    private Object sanitizeResultForDevUI(Object result) {
        if (result == null) {
            return null;
        }

        try {
            Class<?> clazz = result.getClass();

            // Handle ResultWithAgenticScope<R> reflectively
            if (RESULT_WITH_AGENTIC_SCOPE_CLASS.equals(clazz.getName())) {
                // Prefer record-style accessor `result()`
                try {
                    var m = clazz.getMethod("result");
                    return m.invoke(result);
                } catch (NoSuchMethodException e) {
                    // Fallback: try JavaBean-style `getResult()`
                    var m = clazz.getMethod("getResult");
                    return m.invoke(result);
                }
            }

        } catch (Exception e) {
            LOG.debug("Unable to unwrap LC4J ResultWithAgenticScope for Dev UI, returning raw result", e);
        }

        return result;
    }

    private Method resolveInvokerMethod(Class<?> beanClass, WorkflowInvoker invoker) {
        String methodName = invoker.methodName();
        String[] expectedTypes = invoker.parameterTypeNames();

        return Arrays.stream(beanClass.getMethods())
                .filter(m -> m.getName().equals(methodName))
                .filter(m -> m.getParameterTypes().length == expectedTypes.length)
                .filter(m -> Arrays.equals(Arrays.stream(m.getParameterTypes()).map(Class::getName).toArray(), expectedTypes))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "No suitable method '" + methodName + "(" + String.join(",", expectedTypes) + ")' found on "
                                + beanClass.getName()));
    }

    /**
     * Simple argument resolution strategy:
     * <p>
     * - 0 params: ignore input
     * - 1 param: map the input's only field if it is named after the param, otherwise the whole parsed input
     * - N params: expect JSON object; map by parameter name
     */
    private Object[] resolveArgumentsForMethod(Method method, Object parsedInput) {
        int paramCount = method.getParameterCount();
        if (paramCount == 0) {
            return new Object[0];
        }

        if (paramCount == 1) {
            Parameter parameter = method.getParameters()[0];
            Object value = parsedInput instanceof Map<?, ?> map && map.size() == 1 && map.containsKey(parameter.getName())
                    ? map.get(parameter.getName())
                    : parsedInput;
            return new Object[] { objectMapper.convertValue(value, parameter.getType()) };
        }

        if (!(parsedInput instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(
                    "Expected JSON object for multi-argument method '" + method + "', but got: " + parsedInput);
        }

        Object[] args = new Object[paramCount];
        Parameter[] parameters = method.getParameters();
        for (int i = 0; i < paramCount; i++) {
            Parameter p = parameters[i];
            Object rawValue = map.get(p.getName());
            args[i] = objectMapper.convertValue(rawValue, p.getType());
        }
        return args;
    }

    /**
     * Parses the input string as JSON if possible, otherwise returns the original string.
     */
    private Object parseStringIfNeeded(String str) {
        try {
            return objectMapper.readValue(str, Map.class);
        } catch (Exception e) {
            // Not a JSON string, return as-is
            return str;
        }
    }

    public record MermaidDefinition(String mermaid) {
    }

    public record WorkflowInfo(WorkflowDefinitionId id, String description) {
    }

    private record Execution(String instanceId, Supplier<WorkflowOutput> run) {
    }

    /**
     * @param executionId identifies the execution in {@link #getWorkflowResult(String)}
     * @param instanceId the started instance, or {@code null} if a bean starts the workflow
     */
    public record StartedWorkflow(String executionId, String instanceId) {
    }

    /**
     * @param instanceId the executed instance, or {@code null} if a bean started the workflow
     * @param error why the instance failed, or {@code null} if it completed
     */
    public record WorkflowOutput(String mimetype, Object data, String instanceId, String error) {

        static WorkflowOutput completed(String instanceId, Object data) {
            return new WorkflowOutput(
                    (data instanceof String) ? MediaType.TEXT_PLAIN : MediaType.APPLICATION_JSON, data, instanceId, null);
        }

        static WorkflowOutput failed(String instanceId, String error) {
            return new WorkflowOutput(MediaType.TEXT_PLAIN, null, instanceId, error);
        }
    }
}
