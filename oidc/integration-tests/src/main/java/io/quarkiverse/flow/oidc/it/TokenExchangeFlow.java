package io.quarkiverse.flow.oidc.it;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.configurers.AuthenticationConfigurer;

/**
 * Calls a protected service twice with an RFC 8693 token-exchange policy that declares no {@code subject}: the subject
 * token comes from the workflow input ({@code subjectToken}).
 */
@ApplicationScoped
public class TokenExchangeFlow extends Flow {

    public static final String NAME = "token-exchange-it";
    public static final String TOKEN_PATH = "/exchange/oauth2/token";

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
