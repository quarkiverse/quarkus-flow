package io.quarkiverse.flow.oidc.it;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import cloud.openworkflow.sdk.api.types.Workflow;

/**
 * {@link TokenPropagationFlow} as an OpenAPI call: the document points the {@code whoAmI} operation to the same
 * propagation service.
 */
@ApplicationScoped
public class OpenApiTokenPropagationFlow extends Flow {

    public static final String NAME = "openapi-token-propagation-it";
    public static final String TOKEN_PATH = "/openapi-propagation/oauth2/token";

    @ConfigProperty(name = "openapi-propagation.document.url")
    String document;

    @ConfigProperty(name = "auth.base-url")
    String baseUrl;

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow(NAME, "quarkus-flow")
                .tasks(FlowDSL.call(FlowDSL.openapi()
                        .document(document)
                        .operation("whoAmI")
                        .authentication(FlowDSL.oauth2(baseUrl, CLIENT_CREDENTIALS, "quarkus-flow",
                                "dummy-client-secret", e -> e.token(TOKEN_PATH)))))
                .build();
    }
}
