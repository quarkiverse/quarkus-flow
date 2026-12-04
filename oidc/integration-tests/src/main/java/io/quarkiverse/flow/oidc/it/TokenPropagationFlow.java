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
 * Calls a protected service with an OAuth2 policy routed to token propagation
 * ({@code quarkus.flow.oidc.client."quarkus-flow:token-propagation-it".token-propagation.enabled=true}): the subject
 * token is forwarded as is and the policy's token endpoint is never called.
 */
@ApplicationScoped
public class TokenPropagationFlow extends Flow {

    public static final String NAME = "token-propagation-it";
    public static final String TOKEN_PATH = "/propagation/oauth2/token";

    @ConfigProperty(name = "propagation.service.url")
    String service;

    @ConfigProperty(name = "auth.base-url")
    String baseUrl;

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow(NAME, "quarkus-flow")
                .tasks(FlowDSL.call(FlowDSL.http("whoAmI").get()
                        .header("Accept", "application/json")
                        .uri(URI.create(service), FlowDSL.oauth2(baseUrl, CLIENT_CREDENTIALS, "quarkus-flow",
                                "dummy-client-secret", e -> e.token(TOKEN_PATH)))))
                .build();
    }
}
