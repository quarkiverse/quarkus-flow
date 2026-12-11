package io.quarkiverse.flow.oidc.it;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;

/**
 * Exchanges the caller's token (the subject, captured from the {@code SecurityIdentity}) for a service token, then
 * calls a service that echoes the {@code Authorization} header.
 */
@ApplicationScoped
public class IdentityExchangeFlow extends Flow {

    public static final String NAME = "identity-exchange-it";
    public static final String TOKEN_PATH = "/identity-exchange/oauth2/token";

    @ConfigProperty(name = "echo.service.url")
    String service;

    @ConfigProperty(name = "auth.base-url")
    String baseUrl;

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow(NAME, "quarkus-flow")
                .tasks(FlowDSL.call(FlowDSL.http("whoAmI").get()
                        .header("Accept", "application/json")
                        .uri(URI.create(service), FlowDSL.oauth2(baseUrl,
                                URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE, "quarkus-flow", "dummy-client-secret",
                                e -> e.token(TOKEN_PATH)))))
                .build();
    }
}
