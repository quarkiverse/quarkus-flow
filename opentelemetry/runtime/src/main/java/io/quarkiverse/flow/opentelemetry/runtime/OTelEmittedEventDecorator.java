package io.quarkiverse.flow.opentelemetry.runtime;

import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.microprofile.config.ConfigProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.events.EmittedEventDecorator;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapSetter;
import io.quarkiverse.flow.opentelemetry.runtime.config.FlowOTelConfig;
import io.quarkus.runtime.LaunchMode;

public class OTelEmittedEventDecorator implements EmittedEventDecorator {
    private static final Logger LOGGER = LoggerFactory.getLogger(OTelEmittedEventDecorator.class);
    private static final AtomicReference<Boolean> ENABLED = new AtomicReference<>();

    @Override
    public void decorate(CloudEventBuilder decorated, WorkflowContext workflowContext, TaskContext taskContext) {
        if (!isOtelEnabled()) {
            return;
        }
        String workflowInstanceId = workflowContext.instanceData().id();
        String taskId = taskContext.position().jsonPointer();
        int iteration = taskContext.iteration();
        int retryAttempt = taskContext.retryAttempt();

        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug("Decorating cloud event for workflowInstanceId: {}, taskId: {}, iteration: {}, retryAttempt: {}",
                    workflowInstanceId, taskId, iteration, retryAttempt);
        }

        WorkflowInstrumentationContext workflowInstrumentationContext = WorkflowInstrumentationContext
                .getWorkflowInstrumentationContext(workflowContext.instanceData());
        if (workflowInstrumentationContext == null) {
            LOGGER.warn(
                    "No instrumentation context was found for workflowApplicationId: {}, workflowNamespace: {}, workflowName: {}, workflowInstanceId: {}, workflowVersion: {}",
                    workflowContext.definition().application().id(), workflowContext.definition().id().namespace(),
                    workflowContext.definition().id().name(), workflowInstanceId, workflowContext.definition().id().version());
            return;
        }

        InstrumentationContext taskInstanceContext = workflowInstrumentationContext.getTaskInstanceContext(taskId,
                iteration, retryAttempt);

        if (taskInstanceContext == null) {
            LOGGER.warn(
                    "No taskInstanceContext was found for workflowInstanceId: {}, taskId: {}, iteration: {}, retryAttempt: {}",
                    workflowInstanceId, taskId, iteration, retryAttempt);
            return;
        }

        TextMapSetter<CloudEventBuilder> setter = (carrier, name, value) -> {
            if (carrier != null) {
                if (LOGGER.isDebugEnabled()) {
                    LOGGER.debug("Setting cloud event context attribute name: {}, with value: {}", name, value);
                }
                carrier.withContextAttribute(name, value);
            }
        };

        Context propagatedContext = taskInstanceContext.getStartSpan().storeInContext(taskInstanceContext.getParentContext());
        GlobalOpenTelemetry.getPropagators().getTextMapPropagator().inject(
                propagatedContext,
                decorated,
                setter);
    }

    private static boolean isOtelEnabled() {
        if (LaunchMode.current().isDev()) {
            return readIsEnabled();
        }
        if (ENABLED.get() == null) {
            ENABLED.set(readIsEnabled());
        }
        return ENABLED.get();
    }

    private static boolean readIsEnabled() {
        return ConfigProvider.getConfig()
                .getOptionalValue(FlowOTelConfig.QUARKUS_FLOW_OTEL_ENABLED, Boolean.class)
                .orElse(true);
    }
}
