package io.quarkiverse.flow.runner.resources;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import io.quarkiverse.flow.runner.model.AsyncExecutionResponse;
import io.quarkiverse.flow.runner.model.ExecutionResponse;
import io.quarkiverse.flow.runner.model.StatusResponse;
import io.quarkiverse.flow.runner.security.AuthzConsts;
import io.quarkiverse.flow.runner.security.FlowRunnerEndpoint;
import io.smallrye.mutiny.Uni;

@FlowRunnerEndpoint
@Path("/q/flow/exec")
@RolesAllowed({ AuthzConsts.ROLE_ADMIN, AuthzConsts.ROLE_INVOKER })
@Tag(name = "Workflow Execution", description = "Execute and manage workflow instances")
@SecurityRequirement(name = "BearerAuth")
public class RunnerExecResource {

    private static final String LATEST = WorkflowDefinitionLookup.LATEST;

    @Inject
    WorkflowApplication application;

    @Inject
    WorkflowDefinitionLookup definitionLookup;

    private Map<String, CompletableFuture<Boolean>> completableMap;

    @PostConstruct
    void init() {
        completableMap = new ConcurrentHashMap<>();
    }

    @POST
    @Path("/{namespace}/{name}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "executeLatestWorkflow", summary = "Execute workflow (latest version)", description = "Executes the latest version of the specified workflow asynchronously. "
            +
            "Returns immediately with 202 Accepted" +
            "Response includes the workflowApplicationId of the Runner instance that executed the workflow. " +
            "Namespace access is validated when namespace authorization is enabled.")
    @APIResponse(responseCode = "202", description = "Workflow accepted for async processing (when wait=false). Always returned with workflowOutput=null, regardless of whether the workflow has completed.", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AsyncExecutionResponse.class)))
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied to requested namespace")
    @APIResponse(responseCode = "404", description = "Workflow not found")
    public Uni<Response> executeWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @RequestBody(description = "Workflow input data (can be object, array, string, number, or boolean)", required = false) Object request,
            @Deprecated @QueryParam("wait") @DefaultValue("false") boolean wait) {
        return executeWorkflowAsync(request, new WorkflowDefinitionId(namespace, name, LATEST), wait);
    }

    @POST
    @Path("/{namespace}/{name}/{version}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "executeWorkflowVersion", summary = "Execute workflow (specific version)", description = "Executes a specific version of the workflow asynchronusly. "
            +
            "Returns immediately with 202 Accepted, workflowOutput is always null regardless of completion status. " +
            "Response includes the workflowApplicationId of the Runner instance that executed the workflow. " +
            "Namespace access is validated when namespace authorization is enabled.")
    @APIResponse(responseCode = "202", description = "Workflow accepted for async processing (when wait=false). Always returned with workflowOutput=null, regardless of whether the workflow has completed.", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AsyncExecutionResponse.class)))
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied to requested namespace")
    @APIResponse(responseCode = "404", description = "Workflow version not found")
    public Uni<Response> executeWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow version", required = true) @PathParam("version") String version,
            @RequestBody(description = "Workflow input data (can be object, array, string, number, or boolean)", required = false) Object request,
            @Deprecated @QueryParam("wait") @DefaultValue("false") boolean wait) {
        return executeWorkflowAsync(request, new WorkflowDefinitionId(namespace, name, version), wait);
    }

    @POST
    @Path("/{namespace}/{name}/sync")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "executeLatestWorkflowSync", summary = "Execute workflow (latest version)", description = "Executes the latest version of the specified workflow synchronously. "
            +
            "Returns workflow output after completion" +
            "Namespace access is validated when namespace authorization is enabled.")
    @APIResponse(responseCode = "200", description = "Workflow execution completed. Returns workflow output.", content = @Content(mediaType = MediaType.APPLICATION_JSON))
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied to requested namespace")
    @APIResponse(responseCode = "404", description = "Workflow not found")
    public Response executeWorkflowSync(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @RequestBody(description = "Workflow input data (can be object, array, string, number, or boolean)", required = false) Object request) {
        return executeWorkflowSync(request, new WorkflowDefinitionId(namespace, name, LATEST));
    }

    @POST
    @Path("/{namespace}/{name}/{version}/sync")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "executeWorkflowVersionSync", summary = "Execute workflow (specific version)", description = "Executes a specific version of the workflow synchronusly. "
            +
            "Returns workflow output after completion. " +
            "Namespace access is validated when namespace authorization is enabled.")
    @APIResponse(responseCode = "200", description = "Workflow execution completed. Returns workflow output.", content = @Content(mediaType = MediaType.APPLICATION_JSON))
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied to requested namespace")
    @APIResponse(responseCode = "404", description = "Workflow version not found")
    public Response executeWorkflowSync(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow version", required = true) @PathParam("version") String version,
            @RequestBody(description = "Workflow input data (can be object, array, string, number, or boolean)", required = false) Object request) {
        return executeWorkflowSync(request, new WorkflowDefinitionId(namespace, name, version));
    }

    @POST
    @Path("/{namespace}/{name}/{version}/{instanceId}/suspend")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "suspendWorkflowVersion", summary = "Suspend workflow execution", description = "Suspend workflow execution upon user request. "
            + "This means that once the current task is completed, the next task wont start till the user explicitly resumes the wokflow")
    @APIResponse(responseCode = "200", description = "Workflow suspended successfully")
    @APIResponse(responseCode = "304", description = "Workflow not in a state that can be suspended", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = StatusResponse.class)))
    @APIResponse(responseCode = "404", description = "Workflow instance not found")
    public Uni<Response> suspendWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow version", required = true) @PathParam("version") String version,
            @Parameter(description = "Workflow instance id", required = true) @PathParam("instanceId") String instanceId) {
        return instanceOperation(namespace, name, version, instanceId, WorkflowInstance::suspendFuture);
    }

    @POST
    @Path("/{namespace}/{name}/{instanceId}/suspend")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "suspendLatestWorkflow", summary = "Suspend workflow execution", description = "Suspend workflow execution upon user request. "
            + "This means that once the current task is completed, the next task wont start till the user explicitly resumes the wokflow")
    @APIResponse(responseCode = "200", description = "Workflow suspended successfully")
    @APIResponse(responseCode = "304", description = "Workflow not in a state that can be suspended", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = StatusResponse.class)))
    @APIResponse(responseCode = "404", description = "Workflow instance not found")
    public Uni<Response> suspendWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow instance id", required = true) @PathParam("instanceId") String instanceId) {
        return instanceOperation(namespace, name, LATEST, instanceId, WorkflowInstance::suspendFuture);
    }

    @POST
    @Path("/{namespace}/{name}/{version}/{instanceId}/resume")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "resumeWorkflowVersion", summary = "Resume workflow execution", description = "Resume workflow execution upon user request. "
            + "The workflow will continue with the next task.")
    @APIResponse(responseCode = "200", description = "Workflow resumed successfully")
    @APIResponse(responseCode = "304", description = "Workflow not in a state that can be resumed", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = StatusResponse.class)))
    @APIResponse(responseCode = "404", description = "Workflow instance not found")
    public Uni<Response> resumeWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow version", required = true) @PathParam("version") String version,
            @Parameter(description = "Workflow instance id", required = true) @PathParam("instanceId") String instanceId) {
        return instanceOperation(namespace, name, version, instanceId, WorkflowInstance::resumeFuture);
    }

    @POST
    @Path("/{namespace}/{name}/{instanceId}/resume")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "resumeLatestWorkflow", summary = "Resume workflow execution", description = "Resume workflow execution upon user request. "
            + "The workflow will continue with the next task.")
    @APIResponse(responseCode = "200", description = "Workflow resumed successfully")
    @APIResponse(responseCode = "304", description = "Workflow not in a state that can be resumed", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = StatusResponse.class)))
    @APIResponse(responseCode = "404", description = "Workflow instance not found")
    public Uni<Response> resumeWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow instance id", required = true) @PathParam("instanceId") String instanceId) {
        return instanceOperation(namespace, name, LATEST, instanceId, WorkflowInstance::resumeFuture);
    }

    @POST
    @Path("/{namespace}/{name}/{version}/{instanceId}/cancel")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "cancelWorkflowVersion", summary = "Cancel workflow execution", description = "Cancel workflow execution upon user request. "
            + "It might try to cancel current task. Once that task is done, the workflow will not continue with the next task and will remain cancelled forever.")
    @APIResponse(responseCode = "200", description = "Workflow cancelled successfully")
    @APIResponse(responseCode = "304", description = "Workflow not in a state that can be cancelled", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = StatusResponse.class)))
    @APIResponse(responseCode = "404", description = "Workflow instance not found")
    public Uni<Response> cancelWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow version", required = true) @PathParam("version") String version,
            @Parameter(description = "Workflow instance id", required = true) @PathParam("instanceId") String instanceId) {
        return instanceOperation(namespace, name, version, instanceId, WorkflowInstance::cancelFuture);
    }

    @POST
    @Path("/{namespace}/{name}/{instanceId}/cancel")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "cancelLatestWorkflow", summary = "Cancel workflow execution", description = "Cancel workflow execution upon user request. "
            + "It might try to cancel current task. Once that task is done, the workflow will not continue with the next task and will remain cancelled forever.")
    @APIResponse(responseCode = "200", description = "Workflow cancelled successfully")
    @APIResponse(responseCode = "304", description = "Workflow not in a state that can be cancelled", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = StatusResponse.class)))
    @APIResponse(responseCode = "404", description = "Workflow instance not found")
    public Uni<Response> cancelWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow instance id", required = true) @PathParam("instanceId") String instanceId) {
        return instanceOperation(namespace, name, LATEST, instanceId, WorkflowInstance::cancelFuture);
    }

    private Uni<Response> instanceOperation(String namespace, String name, String version, String instanceId,
            Function<WorkflowInstance, CompletableFuture<Boolean>> function) {
        WorkflowDefinitionId definitionId = new WorkflowDefinitionId(namespace, name, version);
        WorkflowDefinition definition = definitionLookup.find(definitionId);
        return definition != null ? definition.activeInstance(instanceId)
                .map(instance -> completableMap
                        .compute(instanceId,
                                (k, v) -> v == null ? function.apply(instance) : v.thenCompose(__ -> function.apply(instance)))
                        .thenApply(v -> v ? Response.ok().build()
                                : Response.notModified().entity(StatusResponse.from(instance)).build()))
                .map(Uni.createFrom()::completionStage)
                .orElseGet(() -> notFoundResponse(instanceId)) : notFoundUniResponse(definitionId);
    }

    private Uni<Response> notFoundResponse(String instanceId) {
        return Uni.createFrom()
                .item(Response.status(Status.NOT_FOUND).entity("Workflow instance '" + instanceId + "' not found").build());
    }

    private Uni<Response> notFoundUniResponse(WorkflowDefinitionId definitionId) {
        return Uni.createFrom()
                .item(Response.status(Status.NOT_FOUND).entity("Workflow version '" + definitionId + "' not found").build());
    }

    private Response notFoundResponse(WorkflowDefinitionId definitionId) {
        return Response.status(Status.NOT_FOUND).entity("Workflow version '" + definitionId + "' not found").build();
    }

    private Uni<Response> executeWorkflowAsync(Object request, WorkflowDefinitionId id, boolean wait) {
        WorkflowDefinition definition = definitionLookup.find(id);

        if (definition == null) {
            return notFoundUniResponse(id);
        }
        String appId = application.id();
        WorkflowInstance instance = definition.instance(request);
        CompletableFuture<WorkflowModel> future = instance.start();
        return wait ? Uni.createFrom()
                .completionStage(future)
                .onItem()
                .transform(model -> Response.ok()
                        .entity(ExecutionResponse.from(appId, instance, model)).build())
                : Uni.createFrom()
                        .item(Response.status(Response.Status.ACCEPTED)
                                .entity(AsyncExecutionResponse.from(appId, instance)).build());
    }

    private Response executeWorkflowSync(Object request, WorkflowDefinitionId id) {
        WorkflowDefinition definition = definitionLookup.find(id);
        return definition == null ? notFoundResponse(id) : Response.ok(definition.instance(request).start().join()).build();
    }
}
