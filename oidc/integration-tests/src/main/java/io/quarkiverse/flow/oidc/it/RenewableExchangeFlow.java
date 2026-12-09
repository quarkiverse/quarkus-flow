package io.quarkiverse.flow.oidc.it;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.configurers.AuthenticationConfigurer;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;

/**
 * Calls a protected service twice with token exchange, configured to renew the exchanged token with a refresh token.
 * The exchanged token is short-lived, so the second call must renew it with the refresh grant instead of exchanging the
 * subject token again.
 */
@ApplicationScoped
public class RenewableExchangeFlow extends Flow {

    public static final String NAME = "renewable-exchange-it";
    public static final String TOKEN_PATH = "/renewable-exchange/oauth2/token";

    @ConfigProperty(name = "exchange.service.url")
    String service;

    @ConfigProperty(name = "auth.base-url")
    String baseUrl;

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow(NAME, "quarkus-flow")
                .tasks(
                        FlowDSL.call(FlowDSL.http("firstCall").get()
                                .header("Accept", "application/json")
                                .uri(URI.create(service), exchange())),
                        FlowDSL.call(FlowDSL.http("secondCall").get()
                                .header("Accept", "application/json")
                                .uri(URI.create(service), exchange())))
                .build();
    }

    private AuthenticationConfigurer exchange() {
        return FlowDSL.oauth2(baseUrl, URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE, "quarkus-flow",
                "dummy-client-secret", e -> e.token(TOKEN_PATH));
    }
}
