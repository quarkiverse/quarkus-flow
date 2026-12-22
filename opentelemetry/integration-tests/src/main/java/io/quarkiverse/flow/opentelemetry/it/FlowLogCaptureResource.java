package io.quarkiverse.flow.opentelemetry.it;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response;

import org.jboss.logmanager.ExtLogRecord;

import io.quarkus.runtime.StartupEvent;

/**
 * Captures the Quarkus Flow lifecycle log records (trace logger and structured logging), with the MDC they were logged
 * with, so integration tests can check them against the exported spans.
 */
@ApplicationScoped
@Path("flow-log-capture")
public class FlowLogCaptureResource {

    static final List<String> CATEGORIES = List.of("io.quarkiverse.flow.tracing", "io.quarkiverse.flow.structuredlogging");

    private static final List<LogView> RECORDS = new CopyOnWriteArrayList<>();

    void onStart(@Observes StartupEvent ev) {
        Handler handler = new CapturingHandler();
        CATEGORIES.forEach(category -> Logger.getLogger(category).addHandler(handler));
    }

    @Path("records")
    @GET
    @Produces(APPLICATION_JSON)
    public List<LogView> records() {
        return List.copyOf(RECORDS);
    }

    @Path("records")
    @DELETE
    public Response reset() {
        RECORDS.clear();
        return Response.status(204).build();
    }

    public record LogView(String category, String message, Map<String, String> mdc) {
    }

    private static final class CapturingHandler extends Handler {

        @Override
        public void publish(LogRecord record) {
            // Must never throw: an exception here would also keep the record from reaching the other handlers
            try {
                if (record instanceof ExtLogRecord ext) {
                    Map<String, String> mdc = new HashMap<>(ext.getMdcCopy());
                    mdc.values().removeIf(Objects::isNull);
                    RECORDS.add(new LogView(ext.getLoggerName(), ext.getFormattedMessage(), mdc));
                }
            } catch (RuntimeException e) {
                RECORDS.add(new LogView(record.getLoggerName(), "capture failed: " + e, Map.of()));
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }
}
