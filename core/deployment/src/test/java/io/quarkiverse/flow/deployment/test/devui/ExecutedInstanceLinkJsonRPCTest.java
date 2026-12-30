package io.quarkiverse.flow.deployment.test.devui;

import static io.quarkiverse.flow.dsl.FlowDSL.set;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import org.awaitility.Awaitility;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkus.test.QuarkusDevModeTest;
import tools.jackson.databind.JsonNode;

public class ExecutedInstanceLinkJsonRPCTest extends FlowDevUITestBase {

    @RegisterExtension
    static final QuarkusDevModeTest devMode = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addAsResource(new StringAsset("""
                            quarkus.flow.devui.backend.storage.enabled=true
                            quarkus.http.port=0
                            """),
                            "application.properties")
                    .addClasses(DevUIWorkflow.class, FailingWorkflow.class, SlowWorkflow.class,
                            InputTypeWorkflow.class));

    public ExecutedInstanceLinkJsonRPCTest() {
        super("quarkus-flow");
    }

    @Test
    @DisplayName("Executing a workflow returns the id of the recorded instance")
    void execution_returns_the_recorded_instance_id() throws Exception {
        JsonNode output = execute(new DevUIWorkflow());

        assertThat(output.path("data").has("message")).isTrue();
        assertThat(recordedStatus(output)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("A failed execution returns its error and the id of the recorded instance")
    void failed_execution_returns_the_error_and_the_instance_id() throws Exception {
        JsonNode output = execute(new FailingWorkflow());

        assertThat(output.path("error").asString()).contains("it went boom");
        assertThat(recordedStatus(output)).isEqualTo("FAULTED");
    }

    @Test
    @DisplayName("Starting a workflow returns the instance id while the workflow is still running")
    void start_returns_the_instance_id_before_the_workflow_ends() throws Exception {
        JsonNode started = start(new SlowWorkflow());
        String instanceId = started.path("instanceId").asString();

        Awaitility.await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(
                executeJsonRPCMethod("getTaskRuns", Map.of("instanceId", instanceId)).path(0).path("status").asString())
                .isEqualTo("RUNNING"));

        JsonNode output = result(started);
        assertThat(output.path("instanceId").asString()).isEqualTo(instanceId);
        assertThat(output.path("data").path("answer").asInt()).isEqualTo(42);
    }

    @Test
    @DisplayName("The result of a started workflow that fails carries its error")
    void result_of_a_failed_workflow_carries_the_error() throws Exception {
        JsonNode started = start(new FailingWorkflow());

        assertThat(result(started).path("error").asString()).contains("it went boom");
    }

    @ParameterizedTest(name = "{0} is received as {1}")
    @DisplayName("Any valid JSON reaches the workflow with its type, anything else as text")
    @CsvSource(delimiter = '|', textBlock = """
            {"a": 1}           | object
            []                 | array
            [{"a": 1}, "b"]    | array
            hello              | string
            [not json          | string
            42                 | number
            true               | boolean
            """)
    void input_reaches_the_workflow_with_its_type(String input, String type) throws Exception {
        JsonNode output = executeJsonRPCMethod("executeWorkflow",
                Map.of("id", WorkflowDefinitionId.of(new InputTypeWorkflow().descriptor()), "input", input));

        assertThat(output.path("data").path("type").asString()).isEqualTo(type);
    }

    @Test
    @DisplayName("Quotes around a JSON text are not part of the text")
    void quoted_input_reaches_the_workflow_without_quotes() throws Exception {
        JsonNode output = executeJsonRPCMethod("executeWorkflow",
                Map.of("id", WorkflowDefinitionId.of(new InputTypeWorkflow().descriptor()), "input", "\"quoted\""));

        assertThat(output.path("data").path("value").asString()).isEqualTo("quoted");
    }

    private JsonNode start(Flow flow) throws Exception {
        return executeJsonRPCMethod("startWorkflow",
                Map.of("id", WorkflowDefinitionId.of(flow.descriptor()), "input", "{}"));
    }

    private JsonNode result(JsonNode started) throws Exception {
        return executeJsonRPCMethod("getWorkflowResult", Map.of("executionId", started.path("executionId").asString()));
    }

    private JsonNode execute(Flow flow) throws Exception {
        return executeJsonRPCMethod("executeWorkflow",
                Map.of("id", WorkflowDefinitionId.of(flow.descriptor()), "input", "{}"));
    }

    private String recordedStatus(JsonNode output) throws Exception {
        return executeJsonRPCMethod("findByWorkflowInstanceId",
                Map.of("instanceId", output.path("instanceId").asString())).path("status").asString();
    }

    @ApplicationScoped
    public static class InputTypeWorkflow extends Flow {

        @Override
        public Workflow descriptor() {
            return FlowWorkflowBuilder.workflow("input-type").tasks(set("${ {type: type, value: .} }")).build();
        }
    }
}
