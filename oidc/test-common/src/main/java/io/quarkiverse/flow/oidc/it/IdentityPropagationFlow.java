package io.quarkiverse.flow.oidc.it;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;

/**
 * Forwards the caller's token (captured from the {@code SecurityIdentity} when the instance starts) to a service that
 * echoes the {@code Authorization} header. Routed to propagation by configuration; the policy's token endpoint is never
 * called.
 */
@ApplicationScoped
public class IdentityPropagationFlow extends Flow {

    public static final String NAME = "identity-propagation-it";

    @ConfigProperty(name = "echo.service.url")
    String service;

    @ConfigProperty(name = "auth.base-url")
    String baseUrl;

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow(NAME, "quarkus-flow")
                .tasks(FlowDSL.call(FlowDSL.http("whoAmI").get()
                        .header("Accept", "application/json")
                        .uri(URI.create(service), FlowDSL.oauth2(baseUrl, CLIENT_CREDENTIALS, "quarkus-flow",
                                "dummy-client-secret", e -> e.token("/identity-propagation/oauth2/token")))))
                .build();
    }
}
