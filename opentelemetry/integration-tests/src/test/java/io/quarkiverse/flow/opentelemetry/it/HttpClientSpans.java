package io.quarkiverse.flow.opentelemetry.it;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;

/**
 * Helpers to find the client spans of the requests sent to {@link io.quarkiverse.flow.opentelemetry.it.HttpEchoResource}
 * and their parents.
 */
final class HttpClientSpans {

    static final String SERVER_SPAN_PREFIX = "POST /otel-workflows/";
    static final String TASK_SPAN_PREFIX = "task.execute ";
    static final String WORKFLOW_SPAN_PREFIX = "workflow.";

    private static final AttributeKey<String> URL_FULL = AttributeKey.stringKey("url.full");
    private static final String ECHO_PATH = "/http-echo/";

    private HttpClientSpans() {
    }

    /**
     * Waits until the server span of the workflow's request, the given number of echo client spans and every named span
     * of the same trace have been exported.
     *
     * @return the exported spans of the request's trace
     */
    static List<SpanData> awaitRequestTrace(InMemorySpanExporter exporter, String workflow, int echoCalls,
            String... spanNames) {
        return awaitTrace(exporter, span -> span.getName().equals(SERVER_SPAN_PREFIX + workflow), echoCalls, spanNames);
    }

    /**
     * Waits until the root span of a workflow started outside any request and the given number of echo client spans of
     * the same trace have been exported.
     *
     * @return the exported spans of the workflow's trace
     */
    static List<SpanData> awaitWorkflowTrace(InMemorySpanExporter exporter, String workflow, int echoCalls) {
        return awaitTrace(exporter,
                span -> !span.getParentSpanContext().isValid() && span.getName().startsWith(WORKFLOW_SPAN_PREFIX)
                        && span.getName().endsWith(" " + workflow),
                echoCalls);
    }

    private static List<SpanData> awaitTrace(InMemorySpanExporter exporter, Predicate<SpanData> root, int echoCalls,
            String... spanNames) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> {
                    List<SpanData> spans = trace(exporter.getFinishedSpanItems(), root);
                    return echoClientSpans(spans).size() >= echoCalls
                            && Arrays.stream(spanNames)
                                    .allMatch(name -> spans.stream().anyMatch(span -> span.getName().equals(name)));
                });
        return trace(exporter.getFinishedSpanItems(), root);
    }

    private static List<SpanData> trace(List<SpanData> spans, Predicate<SpanData> root) {
        return spans.stream()
                .filter(root)
                .findFirst()
                .map(rootSpan -> spans.stream().filter(span -> span.getTraceId().equals(rootSpan.getTraceId())).toList())
                .orElse(List.of());
    }

    static List<SpanData> echoClientSpans(List<SpanData> spans) {
        return spans.stream()
                .filter(span -> span.getKind() == SpanKind.CLIENT)
                .filter(span -> {
                    String url = span.getAttributes().get(URL_FULL);
                    return url != null && url.contains(ECHO_PATH);
                })
                .toList();
    }

    /**
     * @return the {@code <name>} of the {@code /http-echo/<name>} endpoint called by the client span
     */
    static String echoName(SpanData client) {
        String url = client.getAttributes().get(URL_FULL);
        return url.substring(url.indexOf(ECHO_PATH) + ECHO_PATH.length());
    }

    static Map<String, SpanData> byId(List<SpanData> spans) {
        return spans.stream().collect(Collectors.toMap(SpanData::getSpanId, Function.identity(), (a, b) -> a));
    }

    /**
     * @return the name of the span's parent, or a description of the parent when it was not exported
     */
    static String nameOf(Map<String, SpanData> byId, SpanData span) {
        SpanData parent = byId.get(span.getParentSpanId());
        return parent != null ? parent.getName() : "not exported (" + span.getParentSpanId() + ")";
    }

    static SpanData serverSpan(List<SpanData> spans, String workflow) {
        return spans.stream()
                .filter(span -> span.getName().equals(SERVER_SPAN_PREFIX + workflow))
                .findFirst()
                .orElseThrow();
    }
}
