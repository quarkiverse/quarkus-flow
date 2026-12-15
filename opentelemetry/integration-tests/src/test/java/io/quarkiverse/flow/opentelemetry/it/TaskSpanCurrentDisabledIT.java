package io.quarkiverse.flow.opentelemetry.it;

import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.awaitRequestTrace;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.byId;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.echoClientSpans;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.nameOf;
import static io.quarkiverse.flow.opentelemetry.it.HttpClientSpans.serverSpan;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;

/**
 * With {@code quarkus.flow.otel.task-span-current=false}, task spans are not made current, so the client spans of
 * HTTP call tasks stay children of the request's server span.
 */
@QuarkusTest
@TestProfile(TaskSpanCurrentDisabledIT.TaskSpanCurrentDisabledProfile.class)
class TaskSpanCurrentDisabledIT {

    private static final int RUNS = 10;

    @Inject
    InMemorySpanExporter exporter;

    @TestHTTPResource
    URL baseUrl;

    @BeforeEach
    void reset() {
        exporter.reset();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({ "otel-http-simple,2", "otel-http-fork,3", HttpAfterJavaFlow.NAME + ",2" })
    @DisplayName("test_client_spans_are_children_of_the_server_span_when_task_span_current_is_disabled")
    void test_client_spans_are_children_of_the_server_span_when_task_span_current_is_disabled(String workflow,
            int echoCalls) {
        for (int run = 0; run < RUNS; run++) {
            exporter.reset();
            RestAssured.given()
                    .contentType("application/json")
                    .body(Map.of("baseUrl", baseUrl.toString().replaceAll("/$", "")))
                    .post("/otel-workflows/" + workflow)
                    .then()
                    .statusCode(200);

            List<SpanData> spans = awaitRequestTrace(exporter, workflow, echoCalls);
            Map<String, SpanData> byId = byId(spans);
            String serverSpanId = serverSpan(spans, workflow).getSpanId();
            int currentRun = run;
            assertThat(echoClientSpans(spans))
                    .hasSize(echoCalls)
                    .allSatisfy(client -> assertThat(client.getParentSpanId())
                            .as("parent of the client span in run %d (%s)", currentRun, nameOf(byId, client))
                            .isEqualTo(serverSpanId));
        }
    }

    public static class TaskSpanCurrentDisabledProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.flow.otel.task-span-current", "false");
        }
    }
}
