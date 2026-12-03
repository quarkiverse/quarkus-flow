package io.quarkiverse.flow.oidc.it;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.configurers.AuthenticationConfigurer;

/**
 * Calls a client-credentials protected service twice in one instance: the token is requested once and reused.
 */
@ApplicationScoped
public class CachedClientCredentialsFlow extends Flow {

    public static final String NAME = "cached-client-credentials-it";
    public static final String TOKEN_PATH = "/cc-cache/oauth2/token";

    @ConfigProperty(name = "cc.service.url")
    String service;

    @ConfigProperty(name = "auth.base-url")
    String baseUrl;

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow(NAME, "quarkus-flow")
                .tasks(
                        FlowDSL.call(FlowDSL.http("firstCall").get()
                                .header("Accept", "application/json")
                                .uri(URI.create(service), clientCredentials())),
                        FlowDSL.call(FlowDSL.http("secondCall").get()
                                .header("Accept", "application/json")
                                .uri(URI.create(service), clientCredentials())))
                .build();
    }

    private AuthenticationConfigurer clientCredentials() {
        return FlowDSL.oauth2(baseUrl, CLIENT_CREDENTIALS, "quarkus-flow", "dummy-client-secret",
                e -> e.token(TOKEN_PATH));
    }
}
