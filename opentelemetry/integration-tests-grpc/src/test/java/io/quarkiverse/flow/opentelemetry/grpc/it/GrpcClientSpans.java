package io.quarkiverse.flow.opentelemetry.grpc.it;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;

/**
 * Helpers to find the client spans of the {@code SayHello} calls and their parents.
 */
final class GrpcClientSpans {

    static final String SERVER_SPAN = "POST /grpc-workflows/" + GrpcAfterJavaFlow.NAME;
    static final String TASK_SPAN_PREFIX = "task.execute ";
    static final int GRPC_CALLS = 2;

    private static final String SAY_HELLO_SPAN = "flow.Greeter/SayHello";
    private static final String WORKFLOW_SPAN_PREFIX = "workflow.";

    private GrpcClientSpans() {
    }

    /**
     * Waits until the request's server span and both {@code SayHello} client spans of its trace have been exported.
     *
     * @return the exported spans of the request's trace
     */
    static List<SpanData> awaitRequestTrace(InMemorySpanExporter exporter) {
        return awaitTrace(exporter, span -> span.getName().equals(SERVER_SPAN));
    }

    /**
     * Waits until the root span of a workflow started outside any request and both {@code SayHello} client spans of its
     * trace have been exported.
     *
     * @return the exported spans of the workflow's trace
     */
    static List<SpanData> awaitWorkflowTrace(InMemorySpanExporter exporter) {
        return awaitTrace(exporter,
                span -> !span.getParentSpanContext().isValid() && span.getName().startsWith(WORKFLOW_SPAN_PREFIX)
                        && span.getName().endsWith(" " + GrpcAfterJavaFlow.NAME));
    }

    private static List<SpanData> awaitTrace(InMemorySpanExporter exporter, Predicate<SpanData> root) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> sayHelloClientSpans(trace(exporter.getFinishedSpanItems(), root)).size() >= GRPC_CALLS);
        return trace(exporter.getFinishedSpanItems(), root);
    }

    private static List<SpanData> trace(List<SpanData> spans, Predicate<SpanData> root) {
        return spans.stream()
                .filter(root)
                .findFirst()
                .map(rootSpan -> spans.stream().filter(span -> span.getTraceId().equals(rootSpan.getTraceId())).toList())
                .orElse(List.of());
    }

    static List<SpanData> sayHelloClientSpans(List<SpanData> spans) {
        return spans.stream()
                .filter(span -> span.getKind() == SpanKind.CLIENT && span.getName().equals(SAY_HELLO_SPAN))
                .toList();
    }

    /**
     * @return the {@code SayHello} spans of the gRPC server, one per call that reached it
     */
    static List<SpanData> sayHelloServerSpans(List<SpanData> spans) {
        return spans.stream()
                .filter(span -> span.getKind() == SpanKind.SERVER && span.getName().equals(SAY_HELLO_SPAN))
                .toList();
    }

    static Map<String, SpanData> byId(List<SpanData> spans) {
        return spans.stream().collect(Collectors.toMap(SpanData::getSpanId, Function.identity(), (a, b) -> a));
    }

    static SpanData serverSpan(List<SpanData> spans) {
        return spans.stream().filter(span -> span.getName().equals(SERVER_SPAN)).findFirst().orElseThrow();
    }
}
