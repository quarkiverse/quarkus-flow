package io.quarkiverse.flow.opentelemetry.it;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;

@ApplicationScoped
@Path("otel-span-exporter")
public class OTelSpanExporterResource {

    @Inject
    InMemorySpanExporter exporter;

    @Path("spans")
    @GET
    @jakarta.ws.rs.Consumes(APPLICATION_JSON)
    @jakarta.ws.rs.Produces(APPLICATION_JSON)
    public List<SpanView> getSpans() {
        return exporter.getFinishedSpanItems().stream().map(SpanView::from).toList();
    }

    @Path("reset-spans")
    @DELETE
    @jakarta.ws.rs.Produces(APPLICATION_JSON)
    public Response resetSpans() {
        exporter.reset();
        return Response.status(204).build();
    }

    @ApplicationScoped
    static class InMemorySpanExporterProducer {
        @Produces
        @Singleton
        InMemorySpanExporter inMemorySpanExporter() {
            return InMemorySpanExporter.create();
        }
    }

    public record SpanView(String traceId, String spanId, String parentSpanId, String name, String kind,
            Map<String, Object> attributes, List<EventView> events) {

        static SpanView from(SpanData span) {
            return new SpanView(span.getTraceId(), span.getSpanId(), span.getParentSpanId(), span.getName(),
                    span.getKind().name(), toMap(span.getAttributes()),
                    span.getEvents().stream().map(EventView::from).toList());
        }
    }

    public record EventView(String name, Map<String, Object> attributes) {

        static EventView from(EventData event) {
            return new EventView(event.getName(), toMap(event.getAttributes()));
        }
    }

    private static Map<String, Object> toMap(Attributes attributes) {
        return attributes.asMap().entrySet().stream()
                .collect(Collectors.toMap(entry -> entry.getKey().getKey(), Map.Entry::getValue));
    }
}
