package io.quarkiverse.flow.oidc.it;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE;

import java.net.URI;
import java.time.Duration;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.configurers.AuthenticationConfigurer;

/**
 * Exchanges a short-lived token, waits while the token cache monitor evicts it, then calls again: the second call must
 * obtain a new token.
 */
@ApplicationScoped
public class ShortLivedTokenFlow extends Flow {

    public static final String NAME = "short-lived-token-it";

    @ConfigProperty(name = "exchange.service.url")
    String service;

    @ConfigProperty(name = "auth.base-url")
    String baseUrl;

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow(NAME, "quarkus-flow")
                .tasks(
                        FlowDSL.call(FlowDSL.http("beforeEviction").get()
                                .header("Accept", "application/json")
                                .uri(URI.create(service), exchange())),
                        FlowDSL.wait("waitForMonitor", Duration.ofSeconds(2)),
                        FlowDSL.call(FlowDSL.http("afterEviction").get()
                                .header("Accept", "application/json")
                                .uri(URI.create(service), exchange())))
                .build();
    }

    private AuthenticationConfigurer exchange() {
        return FlowDSL.oauth2(baseUrl, URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE, "quarkus-flow",
                "dummy-client-secret", e -> e.token(TokenExchangeFlow.TOKEN_PATH));
    }
}
