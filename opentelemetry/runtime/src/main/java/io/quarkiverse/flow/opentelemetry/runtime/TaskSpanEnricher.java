package io.quarkiverse.flow.opentelemetry.runtime;

import cloud.openworkflow.sdk.api.types.TaskBase;
import io.opentelemetry.api.trace.SpanBuilder;

@FunctionalInterface
public interface TaskSpanEnricher<T extends TaskBase> {
    void enrich(SpanBuilder span, T task);
}
