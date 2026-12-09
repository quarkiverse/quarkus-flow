package io.quarkiverse.flow.oidc.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.api.types.ReferenceableAuthenticationPolicy;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkiverse.flow.oidc.cache.TokenCacheRepository;
import io.quarkiverse.flow.oidc.metrics.NoopFlowOidcMetrics;
import io.quarkiverse.flow.oidc.registry.OidcClientRegistry;
import io.quarkiverse.flow.oidc.registry.OidcClientWorkflowRegistrar;
import io.quarkiverse.flow.oidc.registry.OidcConfigResolver;
import io.quarkiverse.flow.oidc.subject.SubjectTokenResolver;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.Tokens;
import io.smallrye.mutiny.Uni;

/**
 * Calls routed to a named client, built by the factory from a real workflow.
 */
class OidcAuthProviderFactoryNamedClientTest {

    private static final URI DOWNSTREAM = URI.create("https://api.example.com");
    // No secret manager holds it, so evaluating it fails
    private static final String MISSING_SECRET = "${ $secret.idp.value }";

    private WorkflowApplication app;
    private OidcConfigResolver configResolver;
    private OidcClientRegistry registry;

    @BeforeEach
    void setUp() {
        app = WorkflowApplication.builder().build();
        configResolver = mock(OidcConfigResolver.class);
        when(configResolver.resolveConnectionTimeout(any(), any(), any())).thenReturn(Duration.ofSeconds(5));
        when(configResolver.resolveCreationTimeout(any(), any(), any())).thenReturn(Duration.ofSeconds(5));

        Tokens tokens = mock(Tokens.class);
        when(tokens.getAccessToken()).thenReturn("from-named-client");
        when(tokens.getAccessTokenExpiresAt()).thenReturn(Instant.now().plusSeconds(300).getEpochSecond());
        OidcClient client = mock(OidcClient.class);
        when(client.getTokens()).thenReturn(Uni.createFrom().item(tokens));
        registry = mock(OidcClientRegistry.class);
        when(registry.get("named")).thenReturn(client);
    }

    @AfterEach
    void tearDown() {
        app.close();
    }

    @Test
    @DisplayName("named_client_does_not_evaluate_the_client_id_of_the_policy")
    void named_client_does_not_evaluate_the_client_id_of_the_policy() {
        when(configResolver.resolveOidcClientName(any(), any(), any())).thenReturn(Optional.of("named"));

        String content = provider(MISSING_SECRET, "secret").content(workflow(), task(), DOWNSTREAM, "GET").join();

        assertThat(content).isEqualTo("from-named-client");
    }

    @Test
    @DisplayName("named_client_does_not_evaluate_the_client_secret_of_the_policy")
    void named_client_does_not_evaluate_the_client_secret_of_the_policy() {
        when(configResolver.resolveOidcClientName(any(), any(), any())).thenReturn(Optional.of("named"));

        String content = provider("client", MISSING_SECRET).content(workflow(), task(), DOWNSTREAM, "GET").join();

        assertThat(content).isEqualTo("from-named-client");
    }

    @Test
    @DisplayName("client_built_from_the_policy_still_evaluates_its_credentials")
    void client_built_from_the_policy_still_evaluates_its_credentials() {
        when(configResolver.resolveOidcClientName(any(), any(), any())).thenReturn(Optional.empty());

        Throwable error = catchThrowable(() -> provider(MISSING_SECRET, "secret")
                .content(workflow(), task(), DOWNSTREAM, "GET").join());

        assertThat(error).isInstanceOf(WorkflowException.class);
    }

    private WorkflowAuthProvider provider(String clientId, String clientSecret) {
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .use(use -> use.authentications(auth -> auth.authentication("keycloak", a -> a.oauth2(
                        oauth2 -> oauth2.authority("https://auth.example.com")
                                .grant(OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS)
                                .client(c -> c.id(clientId).secret(clientSecret))))))
                .tasks(FlowDSL.call(FlowDSL.http("callIt").uri(DOWNSTREAM, FlowDSL.use("keycloak"))))
                .build();
        ReferenceableAuthenticationPolicy authRef = workflow.getDo().get(0).getTask().getCallTask().getCallHTTP()
                .getWith().getEndpoint().getEndpointConfiguration().getAuthentication();
        WorkflowDefinition definition = mock(WorkflowDefinition.class);
        when(definition.id()).thenReturn(new WorkflowDefinitionId("acme", "orders", "1.0.0"));
        when(definition.application()).thenReturn(app);
        when(definition.workflow()).thenReturn(workflow);
        OidcAuthProviderFactory factory = new OidcAuthProviderFactory(registry, mock(OidcClientWorkflowRegistrar.class),
                configResolver, mock(SubjectTokenResolver.class), mock(TokenCacheRepository.class), false,
                new NoopFlowOidcMetrics());
        return factory.authFromPolicy(definition, authRef).orElseThrow();
    }

    private static WorkflowContext workflow() {
        WorkflowDefinition definition = mock(WorkflowDefinition.class);
        when(definition.id()).thenReturn(new WorkflowDefinitionId("acme", "orders", "1.0.0"));
        WorkflowContext workflow = mock(WorkflowContext.class, RETURNS_DEEP_STUBS);
        when(workflow.definition()).thenReturn(definition);
        return workflow;
    }

    private static TaskContext task() {
        TaskContext task = mock(TaskContext.class, RETURNS_DEEP_STUBS);
        when(task.taskName()).thenReturn("callIt");
        return task;
    }
}
