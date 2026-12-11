package io.quarkiverse.flow.oidc.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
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
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowInstanceData;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.types.Errors;
import io.quarkiverse.flow.oidc.registry.EndpointKey;
import io.quarkiverse.flow.oidc.registry.OidcClientRegistry;
import io.quarkiverse.flow.oidc.registry.OidcClientWorkflowRegistrar;
import io.quarkiverse.flow.oidc.registry.OidcConfigResolver;
import io.quarkiverse.flow.oidc.subject.SubjectTokenResolver;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.Tokens;
import io.smallrye.mutiny.Uni;

class OidcClientAuthProviderTest {

    private static final URI DOWNSTREAM = URI.create("http://downstream/api");
    private static final OAuth2AuthenticationDataGrant EXCHANGE = OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE;
    private static final String EXPLANATION = "no source had one";

    private OidcConfigResolver configResolver;
    private SubjectTokenResolver subjectTokenResolver;
    private OidcClient client;
    private OidcClientRegistry registry;
    private TaskContext task;

    @BeforeEach
    void setUp() {
        configResolver = mock(OidcConfigResolver.class);
        when(configResolver.resolveOidcClientName(any(), any(), any())).thenReturn(Optional.of("named"));
        when(configResolver.resolveConnectionTimeout(any(), any(), any())).thenReturn(Duration.ofSeconds(5));

        subjectTokenResolver = mock(SubjectTokenResolver.class);
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.empty());
        when(subjectTokenResolver.explainMissing(any(), any(), any(), any())).thenReturn(EXPLANATION);

        Tokens tokens = mock(Tokens.class);
        when(tokens.getAccessToken()).thenReturn("negotiated");
        client = mock(OidcClient.class);
        when(client.getTokens()).thenReturn(Uni.createFrom().item(tokens));
        when(client.getTokens(anyMap())).thenReturn(Uni.createFrom().item(tokens));
        registry = mock(OidcClientRegistry.class);
        when(registry.get("named")).thenReturn(client);

        task = mock(TaskContext.class, RETURNS_DEEP_STUBS);
        when(task.taskName()).thenReturn("callIt");
        when(task.position().jsonPointer()).thenReturn("/do/0/callIt");
    }

    @Test
    @DisplayName("exchange_without_subject_token_fails_with_an_authentication_error_and_requests_nothing")
    void exchange_without_subject_token_fails_with_an_authentication_error_and_requests_nothing() {
        WorkflowError error = failure(provider(EXCHANGE, Map.of()));

        assertThat(error.type()).isEqualTo(Errors.AUTHENTICATION.toString());
        assertThat(error.status()).isEqualTo(401);
        assertThat(error.title()).isEqualTo("No subject token for token exchange");
        assertThat(error.instance()).isEqualTo("/do/0/callIt");
        assertThat(error.details())
                .startsWith("Task 'callIt' of acme:orders:1.0.0 (policy 'policy') has no token to send. ")
                .endsWith(EXPLANATION);
        verify(client, never()).getTokens();
        verify(client, never()).getTokens(anyMap());
    }

    @Test
    @DisplayName("missing_subject_token_explanation_gets_the_subject_declared_on_the_policy")
    void missing_subject_token_explanation_gets_the_subject_declared_on_the_policy() {
        failure(provider(EXCHANGE, Map.of(OidcClientAuthProvider.SUBJECT_TOKEN, " ")));

        verify(subjectTokenResolver).explainMissing(any(), eq("callIt"), eq("policy"), eq(" "));
    }

    @Test
    @DisplayName("missing_subject_token_details_leave_out_the_policy_when_it_is_inline")
    void missing_subject_token_details_leave_out_the_policy_when_it_is_inline() {
        WorkflowError error = failure(provider(null, EXCHANGE, Map.of()));

        assertThat(error.details()).startsWith("Task 'callIt' of acme:orders:1.0.0 has no token to send. ");
    }

    @Test
    @DisplayName("exchange_sends_the_resolved_subject_as_an_access_token_by_default")
    void exchange_sends_the_resolved_subject_as_an_access_token_by_default() {
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("user-token"));

        String content = provider(EXCHANGE, Map.of()).content(workflow(), task, DOWNSTREAM, "GET").join();

        assertThat(content).isEqualTo("negotiated");
        verify(client).getTokens(Map.of(OidcClientAuthProvider.SUBJECT_TOKEN, "user-token",
                OidcClientAuthProvider.SUBJECT_TOKEN_TYPE, OidcClientAuthProvider.ACCESS_TOKEN_TYPE));
    }

    @Test
    @DisplayName("exchange_keeps_the_subject_token_type_and_actor_declared_on_the_policy")
    void exchange_keeps_the_subject_token_type_and_actor_declared_on_the_policy() {
        Map<String, String> declared = Map.of(OidcClientAuthProvider.SUBJECT_TOKEN, "declared-token",
                OidcClientAuthProvider.SUBJECT_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:jwt",
                OidcClientAuthProvider.ACTOR_TOKEN, "actor-token",
                OidcClientAuthProvider.ACTOR_TOKEN_TYPE, OidcClientAuthProvider.ACCESS_TOKEN_TYPE);
        when(subjectTokenResolver.resolve(any(), any(), any(), eq("declared-token")))
                .thenReturn(Optional.of("declared-token"));

        provider(EXCHANGE, declared).content(workflow(), task, DOWNSTREAM, "GET").join();

        verify(client).getTokens(declared);
    }

    @Test
    @DisplayName("exchange_of_an_expired_subject_token_fails_with_a_clear_error_and_requests_nothing")
    void exchange_of_an_expired_subject_token_fails_with_a_clear_error_and_requests_nothing() {
        when(subjectTokenResolver.resolve(any(), any(), any(), any()))
                .thenReturn(Optional.of(jwt(Instant.parse("2026-01-01T00:00:00Z"))));

        WorkflowError error = failure(provider(EXCHANGE, Map.of()));

        assertThat(error.type()).isEqualTo(Errors.AUTHENTICATION.toString());
        assertThat(error.status()).isEqualTo(401);
        assertThat(error.title()).isEqualTo("Subject token expired for token exchange");
        assertThat(error.details()).contains("expired at 2026-01-01T00:00:00Z");
        verify(client, never()).getTokens(anyMap());
    }

    @Test
    @DisplayName("exchange_sends_an_unexpired_or_opaque_subject_token")
    void exchange_sends_an_unexpired_or_opaque_subject_token() {
        String fresh = jwt(Instant.now().plusSeconds(300));
        OidcClientAuthProvider provider = provider(EXCHANGE, Map.of());

        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of(fresh));
        assertThat(provider.content(workflow(), task, DOWNSTREAM, "GET").join()).isEqualTo("negotiated");
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("opaque.token"));
        assertThat(provider.content(workflow(), task, DOWNSTREAM, "GET").join()).isEqualTo("negotiated");
    }

    @Test
    @DisplayName("client_credentials_never_looks_for_a_subject_token")
    void client_credentials_never_looks_for_a_subject_token() {
        String content = provider(OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS, Map.of())
                .content(workflow(), task, DOWNSTREAM, "GET").join();

        assertThat(content).isEqualTo("negotiated");
        verify(client).getTokens();
        verify(subjectTokenResolver, never()).resolve(any(), any(), any(), any());
    }

    private static String jwt(Instant exp) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String payload = "{\"sub\":\"alice\",\"exp\":" + exp.getEpochSecond() + "}";
        return encoder.encodeToString("{\"alg\":\"none\"}".getBytes()) + "."
                + encoder.encodeToString(payload.getBytes()) + ".sig";
    }

    private WorkflowError failure(OidcClientAuthProvider provider) {
        CompletableFuture<String> content = provider.content(workflow(), task, DOWNSTREAM, "GET");

        Throwable thrown = catchThrowable(content::join);

        assertThat(thrown).isInstanceOf(CompletionException.class).hasCauseInstanceOf(WorkflowException.class);
        return ((WorkflowException) thrown.getCause()).getWorkflowError();
    }

    private OidcClientAuthProvider provider(OAuth2AuthenticationDataGrant grant, Map<String, String> params) {
        return provider("policy", grant, params);
    }

    /**
     * @param params the grant parameters the policy declares, including the subject token
     */
    private OidcClientAuthProvider provider(String policyName, OAuth2AuthenticationDataGrant grant,
            Map<String, String> params) {
        EndpointKey endpointKey = new EndpointKey("http://idp", "/oauth2/token", null, false, "flow", "secret", null,
                grant, List.of(), List.of());
        WorkflowValueResolver<EndpointKey> endpointKeyResolver = (w, t, m) -> endpointKey;
        // The factory resolves the declared subject on its own; the other parameters go to the token endpoint
        WorkflowValueResolver<String> declaredSubjectResolver = (w, t, m) -> params
                .get(OidcClientAuthProvider.SUBJECT_TOKEN);
        Map<String, String> grantParams = new HashMap<>(params);
        grantParams.remove(OidcClientAuthProvider.SUBJECT_TOKEN);
        WorkflowValueResolver<Map<String, String>> paramsResolver = (w, t, m) -> grantParams;
        return new OidcClientAuthProvider(policyName, registry, configResolver, mock(OidcClientWorkflowRegistrar.class),
                subjectTokenResolver, endpointKey, endpointKeyResolver, declaredSubjectResolver, paramsResolver);
    }

    private static WorkflowContext workflow() {
        WorkflowDefinition definition = mock(WorkflowDefinition.class);
        when(definition.id()).thenReturn(new WorkflowDefinitionId("acme", "orders", "1.0.0"));
        WorkflowInstanceData instance = mock(WorkflowInstanceData.class);
        when(instance.id()).thenReturn("i1");
        WorkflowContext workflow = mock(WorkflowContext.class);
        when(workflow.definition()).thenReturn(definition);
        when(workflow.instanceData()).thenReturn(instance);
        return workflow;
    }
}
