package io.quarkiverse.flow.opentelemetry.it;

import static io.quarkiverse.flow.opentelemetry.it.util.Utils.OBJECT_MAPPER;
import static io.quarkiverse.flow.opentelemetry.it.util.Utils.getWorkflowSpans;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.flow.opentelemetry.it.util.SpanInfo;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.RestAssured;
import io.restassured.common.mapper.TypeRef;
import tools.jackson.core.type.TypeReference;

/**
 * Flow lifecycle log lines carry the ids of the OpenTelemetry span of their event, including on the events that end
 * that span: in the MDC for the trace logger, and in the JSON payload for structured logging.
 */
@QuarkusIntegrationTest
@DisplayName("flow lifecycle logs correlate with the OpenTelemetry trace")
class LogTraceCorrelationIT extends OTelBaseIT {

    private static final String TRACE_LOGGER = "io.quarkiverse.flow.tracing.TraceLoggerExecutionListener";
    private static final String STRUCTURED_LOGGER = "io.quarkiverse.flow.structuredlogging";

    @Override
    String workflowName() {
        return "otel-set-task";
    }

    @BeforeEach
    void resetLogs() {
        RestAssured.given().delete("/flow-log-capture/records").then().statusCode(204);
    }

    @Test
    @DisplayName("trace_logger_mdc_carries_the_span_ids_of_each_event")
    void trace_logger_mdc_carries_the_span_ids_of_each_event() {
        Spans spans = runWorkflow();

        List<LogView> logs = awaitLogs(TRACE_LOGGER, spans.instanceId(), 4);

        assertThat(logs).extracting(l -> l.mdc().get("quarkus.flow.event"))
                .containsExactly("workflow.started", "task.started", "task.completed", "workflow.completed");
        assertThat(logs).allSatisfy(log -> {
            SpanInfo span = log.mdc().containsKey("quarkus.flow.task") ? spans.task() : spans.workflow();
            assertThat(log.mdc())
                    .as(log.mdc().get("quarkus.flow.event"))
                    .containsEntry("traceId", span.getTraceId())
                    .containsEntry("spanId", span.getSpanId())
                    .containsEntry("parentId", span.getParentSpanId())
                    .containsEntry("sampled", "true");
        });
    }

    @Test
    @DisplayName("structured_logging_json_carries_the_span_ids_of_each_event")
    void structured_logging_json_carries_the_span_ids_of_each_event() {
        Spans spans = runWorkflow();

        // workflow.status-changed is left out: the first one is emitted before the workflow span exists, so it only
        // carries the ids that were already in the MDC of the calling thread (here the HTTP request's span)
        List<Map<String, Object>> events = awaitLogs(STRUCTURED_LOGGER, spans.instanceId(), 6).stream()
                .map(log -> OBJECT_MAPPER.readValue(log.message(), new TypeReference<Map<String, Object>>() {
                }))
                .filter(json -> !String.valueOf(json.get("eventType")).contains("status-changed"))
                .toList();

        assertThat(events).hasSize(4).allSatisfy(json -> {
            SpanInfo span = json.containsKey("taskName") ? spans.task() : spans.workflow();
            assertThat(json)
                    .as(String.valueOf(json.get("eventType")))
                    .containsEntry("traceId", span.getTraceId())
                    .containsEntry("spanId", span.getSpanId())
                    .containsEntry("parentId", span.getParentSpanId())
                    .containsEntry("sampled", true);
        });
    }

    private Spans runWorkflow() {
        executeAndGetSpans(3);
        List<SpanInfo> spans = getWorkflowSpans(workflowName(), workVersion());
        SpanInfo workflow = spans.stream()
                .filter(s -> s.getName().startsWith("workflow.execute"))
                .findFirst().orElseThrow();
        SpanInfo task = spans.stream()
                .filter(s -> "setTask".equals(s.getTaskName()))
                .findFirst().orElseThrow();
        return new Spans(workflow.getWorkflowId(), workflow, task);
    }

    private static List<LogView> awaitLogs(String categoryPrefix, String instanceId, int expected) {
        return await().atMost(30, TimeUnit.SECONDS)
                .until(() -> logs(categoryPrefix, instanceId), logs -> logs.size() >= expected);
    }

    private static List<LogView> logs(String categoryPrefix, String instanceId) {
        List<LogView> all = RestAssured.given().get("/flow-log-capture/records").body().as(new TypeRef<>() {
        });
        return all.stream()
                .filter(log -> log.category().startsWith(categoryPrefix))
                .filter(log -> instanceId.equals(log.mdc().get("quarkus.flow.instanceId"))
                        || log.message().contains(instanceId))
                .toList();
    }

    record LogView(String category, String message, Map<String, String> mdc) {
    }

    record Spans(String instanceId, SpanInfo workflow, SpanInfo task) {
    }
}
