package io.quarkiverse.flow.oidc.registry;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkiverse.flow.oidc.TokenAuthPolicy;
import io.quarkiverse.flow.oidc.TokenAuthPolicyExtractor;
import io.quarkus.arc.Unremovable;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.OidcClients;
import io.quarkus.oidc.client.runtime.OidcClientConfig;
import io.smallrye.mutiny.Uni;

@ApplicationScoped
@Unremovable
public class OidcClientWorkflowRegistrar {

    private static final Logger LOGGER = LoggerFactory.getLogger(OidcClientWorkflowRegistrar.class.getName());
    private final Set<WorkflowDefinitionId> processedWorkflows = new HashSet<>();

    @Inject
    OidcClients oidcClients;
    @Inject
    OidcClientRegistry registry;
    @Inject
    FlowOidcConfig config;
    @Inject
    OidcConfigResolver configResolver;

    public Uni<OidcClient> registerDynamicOidcClientFor(EndpointKey endpointKey, Duration creationTimeout,
            Duration connectionTimeout) {
        final OidcClientConfig clientConfig = OidcClientConfigFactory.from(endpointKey, connectionTimeout);
        return oidcClients.newClient(clientConfig)
                .ifNoItem().after(creationTimeout).fail()
                .invoke(client -> registry.register(client, endpointKey));
    }

    /**
     * Register static OAuth2 or OIDC definitions from the given workflow descriptor into {@link OidcClientRegistry}
     */
    public void registerStaticOidcClientsFor(Workflow workflow) {
        final WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);
        // guardrail for concurrency
        if (processedWorkflows.add(workflowId)) {
            final List<TokenAuthPolicy> policies = TokenAuthPolicyExtractor.extractStaticTokenAuthPolicies(workflow);
            for (TokenAuthPolicy policy : policies) {
                try {
                    createAndRegisterStaticClient(workflowId, policy);
                } catch (Exception e) {
                    throw new IllegalStateException(
                            "Failed to create OIDC client for workflow " + workflowId + " policy: " + policy.name(), e);
                }
            }
        }

    }

    private void createAndRegisterStaticClient(WorkflowDefinitionId workflowId, TokenAuthPolicy policy) {
        final String taskName = policy.taskName().orElse(null);
        final String authPolicyName = taskName == null ? policy.name() : null;

        // Resolve client name (respecting user routing config)
        final Optional<String> overrideName = configResolver.resolveOidcClientName(workflowId, taskName, authPolicyName);
        final String clientName = overrideName.orElse(policy.name());

        final OidcClient existingClient = registry.get(clientName);
        if (existingClient != null) {
            EndpointKey endpointKey = policy.endpointKey();
            LOGGER.debug("Client '{}' already exists, registering policy with EndpointKey: {}", clientName, endpointKey);
            // Client exists (pre-configured or from earlier registration), but we still need to
            // register this policy for endpoint-based matching in the factory
            registry.register(clientName, existingClient, endpointKey);
            return;
        }

        // A policy whose tokens are propagated never asks for one, so creating its client would only let settings it
        // doesn't use (an unreachable issuer, an unsupported client authentication) fail startup. Tasks that override
        // propagation off still get a client, created on their first call.
        if (configResolver.resolveTokenPropagation(workflowId, taskName, authPolicyName)) {
            LOGGER.debug("Skipping OIDC client '{}': its tokens are propagated", clientName);
            return;
        }

        // Resolve timeouts with cascade logic
        final Duration connectionTimeout = overrideName.isPresent()
                ? configResolver.namedConnectionTimeout(clientName)
                : configResolver.resolveConnectionTimeout(workflowId, taskName, authPolicyName);
        final Duration creationTimeout = configResolver.resolveCreationTimeout(workflowId, taskName, authPolicyName);

        // Create client
        final OidcClientConfig clientConfig = OidcClientConfigFactory.from(policy, connectionTimeout);
        final OidcClient client = oidcClients.newClient(clientConfig)
                .await()
                .atMost(creationTimeout);

        // Register with resolved name and policy (for endpoint-based lookup)
        EndpointKey endpointKey = policy.endpointKey();
        LOGGER.debug("Registering OIDC client '{}' with EndpointKey: {}", clientName, endpointKey);
        registry.register(clientName, client, endpointKey);

        if (overrideName.isPresent()) {
            LOGGER.info("Created runtime OIDC client: {} (routed from policy: {})", clientName, policy.name());
        } else {
            LOGGER.info("Created runtime OIDC client: {}", clientName);
        }
    }

}
