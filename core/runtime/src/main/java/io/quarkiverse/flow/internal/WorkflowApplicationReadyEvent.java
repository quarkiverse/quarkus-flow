package io.quarkiverse.flow.internal;

/**
 * Fired when the {@link cloud.openworkflow.sdk.impl.WorkflowApplication} is ready.
 *
 * @param id the {@link cloud.openworkflow.sdk.impl.WorkflowApplication} id.
 */
public record WorkflowApplicationReadyEvent(String id) {
}
