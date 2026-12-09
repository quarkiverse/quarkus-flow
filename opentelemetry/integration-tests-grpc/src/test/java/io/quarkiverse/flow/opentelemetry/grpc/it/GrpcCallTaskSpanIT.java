package io.quarkiverse.flow.opentelemetry.grpc.it;

import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.GRPC_CALLS;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.TASK_SPAN_PREFIX;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.awaitRequestTrace;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.awaitWorkflowTrace;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.byId;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.sayHelloClientSpans;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

/**
 * The client span of a gRPC call task must be a child of that task's {@code task.execute} span, and never of the Java
 * task that ran before it.
 * <p>
 * The workflow is run several times because a wrong parent only showed up in some runs.
 *
 * @see <a href="https://github.com/quarkiverse/quarkus-flow/issues/1071">#1071</a>
 */
@QuarkusTest
class GrpcCallTaskSpanIT {

    private static final int RUNS = 10;

    @Inject
    InMemorySpanExporter exporter;

    @Inject
    GrpcAfterJavaFlow flow;

    @BeforeEach
    void reset() {
        exporter.reset();
    }

    @Test
    @DisplayName("test_grpc_client_spans_are_children_of_their_own_task_span_when_started_from_a_request")
    void test_grpc_client_spans_are_children_of_their_own_task_span_when_started_from_a_request() {
        for (int run = 0; run < RUNS; run++) {
            exporter.reset();
            RestAssured.given()
                    .contentType("application/json")
                    .body(Map.of("name", "flow"))
                    .post("/grpc-workflows/" + GrpcAfterJavaFlow.NAME)
                    .then()
                    .statusCode(200);

            assertClientSpansParentedToOwnTask(awaitRequestTrace(exporter), run);
        }
    }

    @Test
    @DisplayName("test_grpc_client_spans_are_children_of_their_own_task_span_when_started_directly")
    void test_grpc_client_spans_are_children_of_their_own_task_span_when_started_directly() throws Exception {
        for (int run = 0; run < RUNS; run++) {
            exporter.reset();
            flow.instance(Map.of("name", "flow")).start().toCompletableFuture().get(10, TimeUnit.SECONDS);

            assertClientSpansParentedToOwnTask(awaitWorkflowTrace(exporter), run);
        }
    }

    /**
     * Each client span must be a child of a different gRPC task span, and must run within it, so it cannot be the
     * call of the other gRPC task.
     */
    private static void assertClientSpansParentedToOwnTask(List<SpanData> spans, int run) {
        Map<String, SpanData> byId = byId(spans);
        List<SpanData> clients = sayHelloClientSpans(spans);

        assertThat(clients).as("SayHello client spans of run %d", run).hasSize(GRPC_CALLS);
        assertThat(clients)
                .as("parents of the SayHello client spans in run %d", run)
                .extracting(client -> byId.containsKey(client.getParentSpanId())
                        ? byId.get(client.getParentSpanId()).getName()
                        : "not exported (" + client.getParentSpanId() + ")")
                .containsExactlyInAnyOrder(TASK_SPAN_PREFIX + "grpc2", TASK_SPAN_PREFIX + "grpc4");
        assertThat(clients).allSatisfy(client -> {
            SpanData task = byId.get(client.getParentSpanId());
            assertThat(client.getStartEpochNanos())
                    .as("start of the client span of %s in run %d", task.getName(), run)
                    .isGreaterThanOrEqualTo(task.getStartEpochNanos());
            assertThat(client.getEndEpochNanos())
                    .as("end of the client span of %s in run %d", task.getName(), run)
                    .isLessThanOrEqualTo(task.getEndEpochNanos());
        });
    }
}
