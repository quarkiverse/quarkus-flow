package io.quarkiverse.flow.internal;

import static java.util.function.Predicate.not;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import cloud.openworkflow.sdk.api.types.Document;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.api.types.WorkflowMetadata;
import cloud.openworkflow.sdk.fluent.spec.DocumentBuilder;

/**
 * Helper for storing and reading "agent" metadata on a workflow document.
 * <p>
 * A workflow whose document metadata carries {@link #META_AGENT_NAME} is an agent invocation. Generated agentic
 * workflows set it in every launch mode, and any other workflow may set it to opt in. Integrations such as
 * OpenTelemetry use it to type the workflow according to the GenAI semantic conventions.
 * <p>
 * A single task can also be an agent invocation, but that is not recorded in the workflow document: tasks created
 * with the Java DSL
 * {@link io.quarkiverse.flow.dsl.FlowDSL#agent(String, io.quarkiverse.flow.dsl.types.UniqueIdBiFunction) agent(..)}
 * hold an {@link io.quarkiverse.flow.dsl.types.AgentFunction}.
 * <p>
 * Metadata contract:
 * <ul>
 * <li>{@code META_AGENT_NAME} – workflow document metadata: non-blank name of the agent the workflow invokes</li>
 * </ul>
 */
public final class WorkflowAgentMetadata {

    /**
     * Name of the agent the workflow invokes. Its presence marks the workflow as an agent invocation.
     */
    public static final String META_AGENT_NAME = "io.quarkiverse.flow.agent.name";

    private WorkflowAgentMetadata() {
    }

    /**
     * Creates a Consumer that marks a workflow as an invocation of the given agent.
     *
     * @param agentName non-blank agent name
     * @return Consumer that sets the metadata
     */
    public static Consumer<DocumentBuilder.WorkflowMetadataBuilder> agentMetadata(String agentName) {
        Objects.requireNonNull(agentName, "agentName must not be null");
        if (agentName.isBlank()) {
            throw new IllegalArgumentException("agentName must not be blank");
        }
        return m -> m.metadata(META_AGENT_NAME, agentName);
    }

    /**
     * Returns the agent name of the given workflow, if its document metadata marks it as an agent invocation.
     *
     * @param workflow the workflow, may be {@code null}
     * @return the non-blank agent name, or empty if the workflow is not an agent invocation
     */
    public static Optional<String> agentNameOf(Workflow workflow) {
        return Optional.ofNullable(workflow)
                .map(Workflow::getDocument)
                .map(Document::getMetadata)
                .map(WorkflowMetadata::getAdditionalProperties)
                .map(properties -> properties.get(META_AGENT_NAME))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(not(String::isBlank));
    }
}
