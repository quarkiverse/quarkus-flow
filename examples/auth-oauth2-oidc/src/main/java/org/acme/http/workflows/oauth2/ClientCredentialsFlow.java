package org.acme.http.workflows.oauth2;

import io.quarkiverse.flow.Flow;
import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkiverse.flow.dsl.FlowDSL;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.net.URI;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS;

@ApplicationScoped
public class ClientCredentialsFlow extends Flow {

    @ConfigProperty(name = "image.service.url")
    String imageService;

    @ConfigProperty(name = "clientCredentials.baseUrl")
    String baseUrl;

    @Override
    public Workflow descriptor() {

        return FlowWorkflowBuilder.workflow(
                "client-credentials", "quarkus-flow")
                .use(u -> u.secrets("clientCredentials"))
                .tasks(
                        FlowDSL.call(
                                FlowDSL.http("listImages")
                                        .get()
                                        .header("Accept", "application/json")
                                        .uri(URI.create(imageService),
                                                FlowDSL.oauth2(baseUrl,
                                                        CLIENT_CREDENTIALS,
                                                        "${ $secret.clientCredentials.clientId }",
                                                        "${ $secret.clientCredentials.clientSecret }",
                                                        e -> e.token("/protocol/openid-connect/token")))

                        ))
                .build();
    }
}
