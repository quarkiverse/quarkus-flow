package io.quarkiverse.flow.opentelemetry.grpc.it;

import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.GRPC_CALLS;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.SERVER_SPAN;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.TASK_SPAN_PREFIX;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.byId;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.sayHelloClientSpans;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.sayHelloServerSpans;
import static io.quarkiverse.flow.opentelemetry.grpc.it.GrpcClientSpans.serverSpan;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;

/**
 * With {@code quarkus.flow.otel.task-span-current=false}, task spans are not made current, so the client spans of gRPC
 * call tasks are never children of task spans. The first call is a child of the request's server span. A call that
 * runs after a Java task may start a new trace, which is the behavior reported in #1071, or run under the previous call's
 * client span, in which case OTel suppresses its own client span. This shows that {@link GrpcCallTaskSpanIT} passes
 * because of the task-span handoff.
 */
@QuarkusTest
@TestProfile(GrpcTaskSpanCurrentDisabledIT.TaskSpanCurrentDisabledProfile.class)
class GrpcTaskSpanCurrentDisabledIT {

    private static final int RUNS = 10;

    @Inject
    InMemorySpanExporter exporter;

    @BeforeEach
    void reset() {
        exporter.reset();
    }

    @Test
    @DisplayName("test_grpc_client_spans_are_not_children_of_task_spans_when_task_span_current_is_disabled")
    void test_grpc_client_spans_are_not_children_of_task_spans_when_task_span_current_is_disabled() {
        for (int run = 0; run < RUNS; run++) {
            exporter.reset();
            RestAssured.given()
                    .contentType("application/json")
                    .body(Map.of("name", "flow"))
                    .post("/grpc-workflows/" + GrpcAfterJavaFlow.NAME)
                    .then()
                    .statusCode(200);

            await().atMost(Duration.ofSeconds(10))
                    .until(() -> sayHelloServerSpans(exporter.getFinishedSpanItems()).size() >= GRPC_CALLS
                            && !sayHelloClientSpans(exporter.getFinishedSpanItems()).isEmpty()
                            && exporter.getFinishedSpanItems().stream().anyMatch(span -> span.getName().equals(SERVER_SPAN)));
            List<SpanData> spans = exporter.getFinishedSpanItems();
            Map<String, SpanData> byId = byId(spans);
            String serverSpanId = serverSpan(spans).getSpanId();
            List<SpanData> clients = sayHelloClientSpans(spans);

            assertThat(clients)
                    .as("parents of the SayHello client spans in run %d", run)
                    .isNotEmpty()
                    .extracting(client -> byId.containsKey(client.getParentSpanId())
                            ? byId.get(client.getParentSpanId()).getName()
                            : "none or not exported")
                    .noneMatch(parent -> parent.startsWith(TASK_SPAN_PREFIX));
            assertThat(clients)
                    .as("client spans of run %d that are children of the server span", run)
                    .anyMatch(client -> client.getParentSpanId().equals(serverSpanId));
        }
    }

    public static class TaskSpanCurrentDisabledProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.flow.otel.task-span-current", "false");
        }
    }
}
