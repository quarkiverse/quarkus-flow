package io.quarkiverse.flow.opentelemetry.it;

import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.TASK_SPAN_PREFIX;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.awaitRequestTrace;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.awaitWorkflowTrace;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.byId;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.echoClientSpans;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.echoName;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.nameOf;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.serverSpan;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkiverse.flow.Flow;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.smallrye.common.annotation.Identifier;

/**
 * The client span of an HTTP, OpenAPI or gRPC call task must be a child of that task's {@code task.execute} span, and
 * a task span must never leak into the following tasks or into what runs after the workflow.
 * <p>
 * Each workflow is run several times because a wrong parent only showed up in some runs.
 *
 * @see <a href="https://github.com/quarkiverse/quarkus-flow/issues/1071">#1071</a>
 */
@QuarkusTest
class HttpCallTaskSpanIT {

    private static final int RUNS = 10;

    /**
     * For each workflow, the task expected to send the request to each {@code /http-echo/<name>} endpoint.
     */
    private static final Map<String, Map<String, String>> TASK_BY_ECHO = Map.of(
            "otel-http-simple", Map.of("one", "callEcho1", "two", "callEcho2"),
            "otel-http-fork", Map.of("one", "branch1", "two", "call2OnBranch2", "three", "call3OnBranch2"),
            "otel-openapi", Map.of("one", "openapi1", "two", "openapi2"),
            HttpAfterJavaFlow.NAME, Map.of("two", "http2", "four", "http4"),
            HttpBasicAuthFlow.NAME, Map.of("one", "auth1", "three", "auth3"));

    @Inject
    InMemorySpanExporter exporter;

    @Inject
    @Identifier("otel:otel-http-simple:1.0.0")
    Flow httpSimpleFlow;

    @Inject
    @Identifier("otel:otel-http-fork:1.0.0")
    Flow httpForkFlow;

    @Inject
    HttpAfterJavaFlow httpAfterJavaFlow;

    @TestHTTPResource
    URL baseUrl;

    @BeforeEach
    void reset() {
        exporter.reset();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "otel-http-simple", "otel-http-fork", "otel-openapi", HttpAfterJavaFlow.NAME,
            HttpBasicAuthFlow.NAME })
    @DisplayName("test_client_spans_are_children_of_their_own_task_span_when_started_from_a_request")
    void test_client_spans_are_children_of_their_own_task_span_when_started_from_a_request(String workflow) {
        Map<String, String> taskByEcho = TASK_BY_ECHO.get(workflow);
        for (int run = 0; run < RUNS; run++) {
            exporter.reset();
            postWorkflow(workflow);

            List<SpanData> spans = awaitRequestTrace(exporter, workflow, taskByEcho.size());
            assertClientSpansParentedToOwnTask(spans, taskByEcho, run);
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "otel-http-simple", "otel-http-fork", HttpAfterJavaFlow.NAME })
    @DisplayName("test_client_spans_are_children_of_their_own_task_span_when_started_directly")
    void test_client_spans_are_children_of_their_own_task_span_when_started_directly(String workflow) {
        Flow flow = switch (workflow) {
            case "otel-http-simple" -> httpSimpleFlow;
            case "otel-http-fork" -> httpForkFlow;
            default -> httpAfterJavaFlow;
        };
        Map<String, String> taskByEcho = TASK_BY_ECHO.get(workflow);
        for (int run = 0; run < RUNS; run++) {
            exporter.reset();
            flow.instance(Map.of("baseUrl", baseUrl())).start().join();

            List<SpanData> spans = awaitWorkflowTrace(exporter, workflow, taskByEcho.size());
            assertClientSpansParentedToOwnTask(spans, taskByEcho, run);
        }
    }

    @Test
    @DisplayName("test_spans_after_the_workflow_are_children_of_the_server_span")
    void test_spans_after_the_workflow_are_children_of_the_server_span() {
        for (int run = 0; run < RUNS; run++) {
            exporter.reset();
            postWorkflow(HttpAfterJavaFlow.NAME);

            List<SpanData> spans = awaitRequestTrace(exporter, HttpAfterJavaFlow.NAME, 2,
                    OTelWorkflowsResource.AFTER_WORKFLOW_SPAN);
            Map<String, SpanData> byId = byId(spans);
            SpanData afterWorkflow = spans.stream()
                    .filter(span -> span.getName().equals(OTelWorkflowsResource.AFTER_WORKFLOW_SPAN))
                    .findFirst()
                    .orElseThrow();

            assertThat(afterWorkflow.getParentSpanId())
                    .as("parent of %s in run %d (%s)", afterWorkflow.getName(), run, nameOf(byId, afterWorkflow))
                    .isEqualTo(serverSpan(spans, HttpAfterJavaFlow.NAME).getSpanId());
        }
    }

    private void postWorkflow(String workflow) {
        RestAssured.given()
                .contentType("application/json")
                .body(Map.of("baseUrl", baseUrl()))
                .post("/otel-workflows/" + workflow)
                .then()
                .statusCode(200);
    }

    private String baseUrl() {
        return baseUrl.toString().replaceAll("/$", "");
    }

    private static void assertClientSpansParentedToOwnTask(List<SpanData> spans, Map<String, String> taskByEcho,
            int run) {
        Map<String, SpanData> byId = byId(spans);
        assertThat(echoClientSpans(spans))
                .as("echo client spans of run %d", run)
                .hasSize(taskByEcho.size())
                .allSatisfy(client -> assertThat(nameOf(byId, client))
                        .as("parent of the client span calling %s in run %d", echoName(client), run)
                        .isEqualTo(TASK_SPAN_PREFIX + taskByEcho.get(echoName(client))));
    }
}
