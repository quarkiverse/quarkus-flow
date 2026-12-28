package io.quarkiverse.flow.deployment.test.devui;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.assertj.core.api.SoftAssertions;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;
import io.restassured.RestAssured;
import io.vertx.core.json.JsonArray;
import tools.jackson.databind.JsonNode;

public class LifecycleManagementDevUIJsonRPCTest extends DevUIJsonRPCTest {

    @RegisterExtension
    static final QuarkusDevModeTest devMode = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addAsResource(new StringAsset("""
                            quarkus.http.port=0
                            """),
                            "application.properties")
                    .addClasses(GreetingResource.class, DevUIWorkflow.class));

    public LifecycleManagementDevUIJsonRPCTest() {
        super("quarkus-flow");
    }

    @Test
    void should_not_get_due_to_pagination_size_as_zero() throws Exception {

        executeDevUIWorkflow(1);

        JsonNode root = super.executeJsonRPCMethod("listAllWorkflowInstances", Map.of(
                "page", 0,
                "size", 0,
                "sort", "START_TIME_ASC"));

        JsonArray array = new JsonArray(root.toString());

        Assertions.assertThat(array)
                .as("should not have items because the page is 0 and the size is 0")
                .isEmpty();
    }

    @Test
    void paginate_options_should_work_as_expected() throws Exception {

        executeDevUIWorkflow(5);

        SoftAssertions softly = new SoftAssertions();

        JsonNode sizeJson = super.executeJsonRPCMethod("listAllWorkflowInstances", Map.of(
                "page", 0,
                "size", 3,
                "sort", "START_TIME_ASC"));

        JsonArray array = new JsonArray(sizeJson.toString());

        softly.assertThat(array.size()).isEqualTo(3)
                .as("should have only three workflow instances because we are in the page 0 and the size is 5");

        JsonNode pageJson = super.executeJsonRPCMethod("listAllWorkflowInstances", Map.of(
                "page", 1,
                "size", 10,
                "sort", "START_TIME_ASC"));

        JsonArray pageArray = new JsonArray(pageJson.toString());

        softly.assertThat(pageArray)
                .as("should not have workflow instances because the page is 1 (there is no item in page 1 with size 10")
                .isEmpty();

        softly.assertAll();
    }

    @Test
    @DisplayName("Lists the instances of one workflow without their payloads")
    void should_list_the_instances_of_a_workflow() throws Exception {
        executeDevUIWorkflow(2);
        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(new DevUIWorkflow().descriptor());

        JsonNode instances = this.executeJsonRPCMethod("listWorkflowInstances", Map.of("id", workflowId));

        Assertions.assertThat(instances.size()).isGreaterThanOrEqualTo(2);
        JsonNode latest = instances.get(0);
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(latest.path("instanceId").asString()).isNotBlank();
            softly.assertThat(latest.path("status").asString()).isEqualTo("COMPLETED");
            softly.assertThat(latest.path("startTime").asLong())
                    .isGreaterThanOrEqualTo(instances.get(1).path("startTime").asLong());
            softly.assertThat(latest.path("endTime").asLong()).isPositive();
            softly.assertThat(latest.has("input")).isFalse();
        });
    }

    @Test
    @DisplayName("Lists the instances of all workflows without their payloads, each with its workflow")
    void should_list_the_instances_of_all_workflows() throws Exception {
        executeDevUIWorkflow(2);

        JsonNode instances = this.executeJsonRPCMethod("listInstanceSummaries");

        Assertions.assertThat(instances.size()).isGreaterThanOrEqualTo(2);
        JsonNode latest = instances.get(0);
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(latest.path("workflowId").path("name").asString())
                    .isEqualTo(new DevUIWorkflow().descriptor().getDocument().getName());
            softly.assertThat(latest.path("startTime").asLong())
                    .isGreaterThanOrEqualTo(instances.get(1).path("startTime").asLong());
            softly.assertThat(latest.has("input")).isFalse();
        });
    }

    @Test
    void should_get_by_status() throws Exception {
        executeDevUIWorkflow(1);

        JsonNode root = this.executeJsonRPCMethod("findByStatus", Map.of("status", "COMPLETED"));

        SoftAssertions softly = new SoftAssertions();

        for (JsonNode jsonNode : root) {
            softly.assertThat(jsonNode.get("status").asString()).isEqualTo("COMPLETED");
        }

        JsonNode faulted = this.executeJsonRPCMethod("findByStatus", Map.of("status", "FAULTED", "page", 0, "size", 10));

        softly.assertThat(faulted)
                .as("should not have faulted workflows")
                .isEmpty();

        softly.assertAll();
    }

    @Test
    void should_get_workflow_instance_by_id() throws Exception {

        executeDevUIWorkflow(1);

        JsonNode root = this.executeJsonRPCMethod("findByStatus", Map.of("status", "COMPLETED", "page", 0, "size", 10));
        JsonNode workflowInstance = root.valueStream().findFirst().orElseThrow();

        SoftAssertions softly = new SoftAssertions();

        String instanceId = workflowInstance.get("instanceId").asString();
        softly.assertThat(instanceId).isNotNull();
        softly.assertThat(instanceId).isNotBlank();

        JsonNode jsonNode = this.executeJsonRPCMethod("findByWorkflowInstanceId", Map.of(
                "instanceId", instanceId));

        softly.assertThat(jsonNode.get("instanceId").asString()).isEqualTo(instanceId).as(
                "the instance ID must be the same value");

        softly.assertAll();
    }

    @Test
    void list_all_workflow_instances_should_expose_serialized_input_and_output() throws Exception {
        String instanceId = RestAssured.given()
                .get("/hello/async")
                .then()
                .statusCode(202)
                .extract()
                .path("id");

        await().atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> {
                    JsonNode result = this.executeJsonRPCMethod("findByWorkflowInstanceId", Map.of("instanceId", instanceId));
                    Assertions.assertThat(result.get("status").asString()).isEqualTo("COMPLETED");
                });

        JsonNode root = this.executeJsonRPCMethod("listAllWorkflowInstances", Map.of(
                "page", 0,
                "size", 20,
                "sort", "LAST_UPDATE_DESC"));

        JsonNode workflowInstance = root.valueStream()
                .filter(node -> instanceId.equals(node.path("instanceId").asString()))
                .findFirst()
                .orElseThrow();

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(workflowInstance.path("input").path("name").asString()).isEqualTo("Quarkiverse");
            softly.assertThat(workflowInstance.path("input").has("null")).isFalse();
            softly.assertThat(workflowInstance.path("output").path("message").asString())
                    .isEqualTo("Message from Alice to me!");
            softly.assertThat(workflowInstance.path("output").has("null")).isFalse();
        });
    }

    @Test
    @DisplayName("Serves the task runs of an instance in order, with their payloads")
    void should_get_task_runs_in_order() throws Exception {
        String instanceId = runAsyncAndWaitForCompletion();

        JsonNode runs = this.executeJsonRPCMethod("getTaskRuns", Map.of("instanceId", instanceId));

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(runs.valueStream().map(run -> run.path("taskName").asString()))
                    .containsExactly("taskHello", "aliceFn", "messageFn");
            softly.assertThat(runs.valueStream().map(run -> run.path("status").asString())).containsOnly("COMPLETED");
            softly.assertThat(runs.valueStream()).allMatch(run -> run.path("startTime").isNumber()
                    && run.path("endTime").isNumber());
            softly.assertThat(runs.path(1).path("output").path("name").asString()).isEqualTo("Alice");
            softly.assertThat(runs.path(2).path("output").path("message").asString())
                    .isEqualTo("Message from Alice to me!");
        });
    }

    @Test
    @DisplayName("An unknown instance has no task runs")
    void should_get_no_task_runs_for_an_unknown_instance() throws Exception {
        JsonNode runs = this.executeJsonRPCMethod("getTaskRuns", Map.of("instanceId", "unknown"));

        Assertions.assertThat(runs.isArray()).isTrue();
        Assertions.assertThat(runs).isEmpty();
    }

    @Test
    @DisplayName("Listing instances does not carry their task runs")
    void list_should_not_carry_task_runs() throws Exception {
        runAsyncAndWaitForCompletion();

        JsonNode instances = this.executeJsonRPCMethod("listAllWorkflowInstances", Map.of(
                "page", 0,
                "size", 20,
                "sort", "LAST_UPDATE_DESC"));

        Assertions.assertThat(instances).isNotEmpty();
        Assertions.assertThat(instances.valueStream()).noneMatch(instance -> instance.has("taskRuns"));
    }

    private String runAsyncAndWaitForCompletion() {
        String instanceId = RestAssured.given()
                .get("/hello/async")
                .then()
                .statusCode(202)
                .extract()
                .path("id");
        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> Assertions.assertThat(
                        this.executeJsonRPCMethod("findByWorkflowInstanceId", Map.of("instanceId", instanceId))
                                .get("status").asString())
                        .isEqualTo("COMPLETED"));
        return instanceId;
    }

    private static void executeDevUIWorkflow(int times) {
        for (int i = 0; i < times; i++) {
            RestAssured.given()
                    .get("/hello")
                    .then()
                    .statusCode(200);
        }
    }
}
