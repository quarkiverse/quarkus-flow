package io.quarkiverse.flow.oidc.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.api.types.ReferenceableAuthenticationPolicy;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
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
 * The subject declared on a policy, built by the factory from a real workflow.
 */
class OidcAuthProviderFactorySubjectTest {

    private static final URI DOWNSTREAM = URI.create("https://api.example.com");

    private WorkflowApplication app;
    private OidcConfigResolver configResolver;
    private SubjectTokenResolver subjectTokenResolver;
    private OidcClientRegistry registry;
    private OidcClient client;

    @BeforeEach
    void setUp() {
        app = WorkflowApplication.builder().build();
        configResolver = mock(OidcConfigResolver.class);
        when(configResolver.resolveOidcClientName(any(), any(), any())).thenReturn(Optional.of("named"));
        when(configResolver.resolveConnectionTimeout(any(), any(), any())).thenReturn(Duration.ofSeconds(5));
        subjectTokenResolver = mock(SubjectTokenResolver.class);
        // Same precedence as the real resolver: the declared subject, otherwise the caller's token
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenAnswer(invocation -> Optional.of(
                invocation.getArgument(3) != null ? invocation.<String> getArgument(3) : "caller-token"));

        Tokens tokens = mock(Tokens.class);
        when(tokens.getAccessToken()).thenReturn("negotiated");
        when(tokens.getAccessTokenExpiresAt()).thenReturn(Instant.now().plusSeconds(300).getEpochSecond());
        client = mock(OidcClient.class);
        when(client.getTokens()).thenReturn(Uni.createFrom().item(tokens));
        when(client.getTokens(anyMap())).thenReturn(Uni.createFrom().item(tokens));
        registry = mock(OidcClientRegistry.class);
        when(registry.get("named")).thenReturn(client);
    }

    @AfterEach
    void tearDown() {
        app.close();
    }

    @ParameterizedTest
    @EnumSource(value = OAuth2AuthenticationDataGrant.class, names = { "CLIENT_CREDENTIALS", "PASSWORD",
            "URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE" })
    @DisplayName("propagation_forwards_the_subject_declared_on_the_policy_whatever_its_grant")
    void propagation_forwards_the_subject_declared_on_the_policy_whatever_its_grant(
            OAuth2AuthenticationDataGrant grant) {
        when(configResolver.resolveTokenPropagation(any(), any(), any())).thenReturn(true);

        String content = provider(grant).content(workflow(), task(), DOWNSTREAM, "GET").join();

        assertThat(content).isEqualTo("declared-token");
    }

    @Test
    @DisplayName("subject_declared_on_a_client_credentials_policy_is_not_sent_to_the_token_endpoint")
    void subject_declared_on_a_client_credentials_policy_is_not_sent_to_the_token_endpoint() {
        String content = provider(OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS)
                .content(workflow(), task(), DOWNSTREAM, "GET").join();

        assertThat(content).isEqualTo("negotiated");
        verify(client).getTokens();
        verify(client, never()).getTokens(anyMap());
    }

    @Test
    @DisplayName("exchange_sends_the_subject_declared_on_the_policy_with_its_type")
    void exchange_sends_the_subject_declared_on_the_policy_with_its_type() {
        provider(OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE)
                .content(workflow(), task(), DOWNSTREAM, "GET").join();

        verify(client).getTokens(eq(java.util.Map.of(OidcClientAuthProvider.SUBJECT_TOKEN, "declared-token",
                OidcClientAuthProvider.SUBJECT_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:jwt")));
    }

    private WorkflowAuthProvider provider(OAuth2AuthenticationDataGrant grant) {
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .use(use -> use.authentications(auth -> auth.authentication("keycloak", a -> a.oauth2(
                        oauth2 -> oauth2.authority("https://auth.example.com").grant(grant)
                                .subject(s -> s.token("declared-token").type("urn:ietf:params:oauth:token-type:jwt"))))))
                .tasks(FlowDSL.call(FlowDSL.http("callIt").uri(DOWNSTREAM, FlowDSL.use("keycloak"))))
                .build();
        ReferenceableAuthenticationPolicy authRef = workflow.getDo().get(0).getTask().getCallTask().getCallHTTP()
                .getWith().getEndpoint().getEndpointConfiguration().getAuthentication();
        WorkflowDefinition definition = mock(WorkflowDefinition.class);
        when(definition.id()).thenReturn(new WorkflowDefinitionId("acme", "orders", "1.0.0"));
        when(definition.application()).thenReturn(app);
        when(definition.workflow()).thenReturn(workflow);
        OidcAuthProviderFactory factory = new OidcAuthProviderFactory(registry, mock(OidcClientWorkflowRegistrar.class),
                configResolver, subjectTokenResolver, mock(TokenCacheRepository.class), false,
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
