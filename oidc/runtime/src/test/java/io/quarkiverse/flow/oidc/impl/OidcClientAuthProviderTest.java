package io.quarkiverse.flow.oidc.impl;

import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationDataClient.ClientAuthentication.CLIENT_SECRET_BASIC;
import static cloud.openworkflow.sdk.api.types.OAuth2AuthenticationDataClient.ClientAuthentication.CLIENT_SECRET_POST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationDataClient.ClientAuthentication;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowInstanceData;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.types.Errors;
import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkiverse.flow.oidc.cache.CaffeineTokenCacheRepository;
import io.quarkiverse.flow.oidc.cache.TestTokenCaches;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics;
import io.quarkiverse.flow.oidc.registry.EndpointKey;
import io.quarkiverse.flow.oidc.registry.OidcClientRegistry;
import io.quarkiverse.flow.oidc.registry.OidcClientWorkflowRegistrar;
import io.quarkiverse.flow.oidc.registry.OidcConfigResolver;
import io.quarkiverse.flow.oidc.subject.SubjectTokenResolver;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.Tokens;

class OidcClientAuthProviderTest {

    private static final URI DOWNSTREAM = URI.create("http://downstream/api");
    private static final OAuth2AuthenticationDataGrant EXCHANGE = OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE;
    private static final String EXPLANATION = "no source had one";

    private OidcConfigResolver configResolver;
    private SubjectTokenResolver subjectTokenResolver;
    private CaffeineTokenCacheRepository tokenCache;
    private OidcClient client;
    private OidcClientRegistry registry;
    private FlowOidcMetrics metrics;
    private TaskContext task;

    @BeforeEach
    void setUp() {
        metrics = mock(FlowOidcMetrics.class);
        configResolver = mock(OidcConfigResolver.class);
        when(configResolver.resolveOidcClientName(any(), any(), any())).thenReturn(Optional.of("named"));
        when(configResolver.resolveConnectionTimeout(any(), any(), any())).thenReturn(Duration.ofSeconds(5));

        subjectTokenResolver = mock(SubjectTokenResolver.class);
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.empty());
        when(subjectTokenResolver.explainMissing(any(), any(), any(), any())).thenReturn(EXPLANATION);

        FlowOidcConfig config = mock(FlowOidcConfig.class, RETURNS_DEEP_STUBS);
        when(config.tokenCache().refreshWindow()).thenReturn(Duration.ofSeconds(30));
        tokenCache = new CaffeineTokenCacheRepository(config, TestTokenCaches.manager());

        Tokens tokens = mock(Tokens.class);
        when(tokens.getAccessToken()).thenReturn("negotiated");
        when(tokens.getAccessTokenExpiresAt()).thenReturn(Instant.now().plusSeconds(300).getEpochSecond());
        client = mock(OidcClient.class);
        when(client.getTokens()).thenReturn(io.smallrye.mutiny.Uni.createFrom().item(tokens));
        when(client.getTokens(anyMap())).thenReturn(io.smallrye.mutiny.Uni.createFrom().item(tokens));
        registry = mock(OidcClientRegistry.class);
        when(registry.get("named")).thenReturn(client);

        task = mock(TaskContext.class, RETURNS_DEEP_STUBS);
        when(task.taskName()).thenReturn("callIt");
        when(task.position().jsonPointer()).thenReturn("/do/0/callIt");
    }

    @Test
    @DisplayName("propagation_forwards_the_subject_token_without_negotiating")
    void propagation_forwards_the_subject_token_without_negotiating() {
        when(configResolver.resolveTokenPropagation(any(), any(), any())).thenReturn(true);
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("user-token"));

        String content = provider(EXCHANGE, Map.of(), true).content(workflow("i1"), task, DOWNSTREAM, "GET").join();

        assertThat(content).isEqualTo("user-token");
        verify(registry, never()).get(any());
        verify(client, never()).getTokens(anyMap());
        verify(metrics).tokenPropagated(true);
    }

    @Test
    @DisplayName("propagation_without_subject_token_fails_with_an_authentication_error")
    void propagation_without_subject_token_fails_with_an_authentication_error() {
        when(configResolver.resolveTokenPropagation(any(), any(), any())).thenReturn(true);

        WorkflowError error = failure(provider(EXCHANGE, Map.of(), true));

        assertThat(error.type()).isEqualTo(Errors.AUTHENTICATION.toString());
        assertThat(error.status()).isEqualTo(401);
        assertThat(error.title()).isEqualTo("No subject token for token propagation");
        assertThat(error.instance()).isEqualTo("/do/0/callIt");
        assertThat(error.details())
                .startsWith("Task 'callIt' of acme:orders:1.0.0 (policy 'policy') has no token to send. ")
                .endsWith(EXPLANATION);
        verify(registry, never()).get(any());
        verify(metrics).tokenPropagated(false);
    }

    @Test
    @DisplayName("exchange_without_subject_token_fails_with_an_authentication_error_and_requests_nothing")
    void exchange_without_subject_token_fails_with_an_authentication_error_and_requests_nothing() {
        WorkflowError error = failure(provider(EXCHANGE, Map.of(), true));

        assertThat(error.type()).isEqualTo(Errors.AUTHENTICATION.toString());
        assertThat(error.status()).isEqualTo(401);
        assertThat(error.title()).isEqualTo("No subject token for token exchange");
        assertThat(error.details()).endsWith(EXPLANATION);
        verify(client, never()).getTokens();
        verify(client, never()).getTokens(anyMap());
        verify(metrics, never()).tokenRequested(any(), anyBoolean());
    }

    @Test
    @DisplayName("missing_subject_token_explanation_gets_the_subject_declared_on_the_policy")
    void missing_subject_token_explanation_gets_the_subject_declared_on_the_policy() {
        failure(provider(EXCHANGE, Map.of(OidcClientAuthProvider.SUBJECT_TOKEN, " "), true));

        verify(subjectTokenResolver).explainMissing(any(), any(), any(), eq(" "));
    }

    @Test
    @DisplayName("missing_subject_token_details_leave_out_the_policy_when_it_is_inline")
    void missing_subject_token_details_leave_out_the_policy_when_it_is_inline() {
        WorkflowError error = failure(provider(null, EXCHANGE, Map.of(), true));

        assertThat(error.details()).startsWith("Task 'callIt' of acme:orders:1.0.0 has no token to send. ");
    }

    @Test
    @DisplayName("exchange_sends_the_subject_and_reuses_the_token_for_the_same_subject")
    void exchange_sends_the_subject_and_reuses_the_token_for_the_same_subject() {
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("user-token"));
        OidcClientAuthProvider provider = provider(EXCHANGE, Map.of(), true);

        assertThat(provider.content(workflow("i1"), task, DOWNSTREAM, "GET").join()).isEqualTo("negotiated");
        assertThat(provider.content(workflow("i2"), task, DOWNSTREAM, "GET").join()).isEqualTo("negotiated");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> params = ArgumentCaptor.forClass(Map.class);
        verify(client, times(1)).getTokens(params.capture());
        assertThat(params.getValue())
                .containsEntry(OidcClientAuthProvider.SUBJECT_TOKEN, "user-token")
                .containsEntry(OidcClientAuthProvider.SUBJECT_TOKEN_TYPE, OidcClientAuthProvider.ACCESS_TOKEN_TYPE);
        verify(metrics).cacheLookup(false);
        verify(metrics).cacheLookup(true);
        verify(metrics).tokenRequested(EXCHANGE.value(), true);
    }

    @Test
    @DisplayName("exchange_requests_one_token_per_subject")
    void exchange_requests_one_token_per_subject() {
        OidcClientAuthProvider provider = provider(EXCHANGE, Map.of(), true);

        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("alice-token"));
        provider.content(workflow("i1"), task, DOWNSTREAM, "GET").join();
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("bob-token"));
        provider.content(workflow("i2"), task, DOWNSTREAM, "GET").join();

        verify(client, times(2)).getTokens(anyMap());
    }

    @Test
    @DisplayName("exchange_keeps_the_subject_token_type_declared_on_the_policy")
    void exchange_keeps_the_subject_token_type_declared_on_the_policy() {
        Map<String, String> declared = Map.of(OidcClientAuthProvider.SUBJECT_TOKEN, "declared-token",
                OidcClientAuthProvider.SUBJECT_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:jwt");
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("declared-token"));

        provider(EXCHANGE, declared, true).content(workflow("i1"), task, DOWNSTREAM, "GET").join();

        verify(client).getTokens(Map.of(OidcClientAuthProvider.SUBJECT_TOKEN, "declared-token",
                OidcClientAuthProvider.SUBJECT_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:jwt"));
    }

    @Test
    @DisplayName("exchange_requests_new_token_when_actor_or_token_type_differs")
    void exchange_requests_new_token_when_actor_or_token_type_differs() {
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("user-token"));

        Map<String, String> paramsA = Map.of(
                OidcClientAuthProvider.ACTOR_TOKEN, "actor-1",
                OidcClientAuthProvider.ACTOR_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:jwt");
        Map<String, String> paramsB = Map.of(
                OidcClientAuthProvider.ACTOR_TOKEN, "actor-2",
                OidcClientAuthProvider.ACTOR_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:jwt");
        Map<String, String> paramsC = Map.of(
                OidcClientAuthProvider.ACTOR_TOKEN, "actor-1",
                OidcClientAuthProvider.ACTOR_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:access_token");
        Map<String, String> paramsD = Map.of(
                OidcClientAuthProvider.SUBJECT_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:jwt");

        provider(EXCHANGE, paramsA, true).content(workflow("i1"), task, DOWNSTREAM, "GET").join();
        provider(EXCHANGE, paramsB, true).content(workflow("i2"), task, DOWNSTREAM, "GET").join();
        provider(EXCHANGE, paramsC, true).content(workflow("i3"), task, DOWNSTREAM, "GET").join();
        provider(EXCHANGE, paramsD, true).content(workflow("i4"), task, DOWNSTREAM, "GET").join();
        provider(EXCHANGE, Map.of(), true).content(workflow("i5"), task, DOWNSTREAM, "GET").join();

        verify(client, times(5)).getTokens(anyMap());
    }

    @Test
    @DisplayName("exchange_reuses_token_when_actor_and_token_types_match")
    void exchange_reuses_token_when_actor_and_token_types_match() {
        when(subjectTokenResolver.resolve(any(), any(), any(), any())).thenReturn(Optional.of("user-token"));

        Map<String, String> params = Map.of(
                OidcClientAuthProvider.ACTOR_TOKEN, "actor-1",
                OidcClientAuthProvider.ACTOR_TOKEN_TYPE, "urn:ietf:params:oauth:token-type:jwt");

        OidcClientAuthProvider provider = provider(EXCHANGE, params, true);
        provider.content(workflow("i1"), task, DOWNSTREAM, "GET").join();
        provider.content(workflow("i2"), task, DOWNSTREAM, "GET").join();

        verify(client, times(1)).getTokens(anyMap());
    }

    @Test
    @DisplayName("client_credentials_token_is_reused_across_calls")
    void client_credentials_token_is_reused_across_calls() {
        OidcClientAuthProvider provider = provider(OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS, Map.of(), true);

        provider.content(workflow("i1"), task, DOWNSTREAM, "GET").join();
        provider.content(workflow("i2"), task, DOWNSTREAM, "GET").join();

        verify(client, times(1)).getTokens();
        verify(metrics, times(1)).tokenRequested("client_credentials", true);
    }

    @Test
    @DisplayName("runtime_clients_sharing_a_client_id_but_not_the_secret_do_not_share_tokens")
    void runtime_clients_sharing_a_client_id_but_not_the_secret_do_not_share_tokens() {
        when(configResolver.resolveOidcClientName(any(), any(), any())).thenReturn(Optional.empty());
        when(registry.getByEndpoint(any())).thenReturn(client);

        provider(runtimeEndpoint("secret-a", CLIENT_SECRET_POST), Map.of())
                .content(workflow("i1"), task, DOWNSTREAM, "GET").join();
        provider(runtimeEndpoint("secret-b", CLIENT_SECRET_POST), Map.of())
                .content(workflow("i2"), task, DOWNSTREAM, "GET").join();
        provider(runtimeEndpoint("secret-a", CLIENT_SECRET_BASIC), Map.of())
                .content(workflow("i3"), task, DOWNSTREAM, "GET").join();

        verify(client, times(3)).getTokens();
    }

    @Test
    @DisplayName("runtime_clients_with_the_same_configuration_share_tokens")
    void runtime_clients_with_the_same_configuration_share_tokens() {
        when(configResolver.resolveOidcClientName(any(), any(), any())).thenReturn(Optional.empty());
        when(registry.getByEndpoint(any())).thenReturn(client);

        provider(runtimeEndpoint("secret-a", CLIENT_SECRET_POST), Map.of())
                .content(workflow("i1"), task, DOWNSTREAM, "GET").join();
        provider(runtimeEndpoint("secret-a", CLIENT_SECRET_POST), Map.of())
                .content(workflow("i2"), task, DOWNSTREAM, "GET").join();

        verify(client, times(1)).getTokens();
    }

    @Test
    @DisplayName("password_grant_is_never_cached")
    void password_grant_is_never_cached() {
        Map<String, String> credentials = Map.of("username", "alice", "password", "secret");
        OidcClientAuthProvider provider = provider(OAuth2AuthenticationDataGrant.PASSWORD, credentials, true);

        provider.content(workflow("i1"), task, DOWNSTREAM, "GET").join();
        provider.content(workflow("i1"), task, DOWNSTREAM, "GET").join();

        verify(client, times(2)).getTokens(credentials);
    }

    @Test
    @DisplayName("disabled_cache_negotiates_on_every_call")
    void disabled_cache_negotiates_on_every_call() {
        OidcClientAuthProvider provider = provider(OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS, Map.of(), false);

        provider.content(workflow("i1"), task, DOWNSTREAM, "GET").join();
        provider.content(workflow("i1"), task, DOWNSTREAM, "GET").join();

        verify(client, times(2)).getTokens();
    }

    private WorkflowError failure(OidcClientAuthProvider provider) {
        CompletableFuture<String> content = provider.content(workflow("i1"), task, DOWNSTREAM, "GET");

        Throwable thrown = catchThrowable(content::join);

        assertThat(thrown).isInstanceOf(CompletionException.class).hasCauseInstanceOf(WorkflowException.class);
        return ((WorkflowException) thrown.getCause()).getWorkflowError();
    }

    private OidcClientAuthProvider provider(OAuth2AuthenticationDataGrant grant, Map<String, String> params,
            boolean cacheEnabled) {
        return provider("policy", grant, params, cacheEnabled);
    }

    private OidcClientAuthProvider provider(String policyName, OAuth2AuthenticationDataGrant grant,
            Map<String, String> params, boolean cacheEnabled) {
        EndpointKey endpointKey = new EndpointKey("http://idp", "/oauth2/token", null, false, "flow", "secret", null,
                grant, List.of(), List.of());
        return provider(policyName, endpointKey, params, cacheEnabled);
    }

    private OidcClientAuthProvider provider(EndpointKey endpointKey, Map<String, String> params) {
        return provider("policy", endpointKey, params, true);
    }

    private OidcClientAuthProvider provider(String policyName, EndpointKey endpointKey, Map<String, String> params,
            boolean cacheEnabled) {
        WorkflowValueResolver<EndpointKey> endpointKeyResolver = (w, t, m) -> endpointKey;
        WorkflowValueResolver<Map<String, String>> paramsResolver = (w, t, m) -> params;
        return new OidcClientAuthProvider(policyName, registry, configResolver, mock(OidcClientWorkflowRegistrar.class),
                subjectTokenResolver, tokenCache, cacheEnabled, metrics, endpointKeyResolver, paramsResolver);
    }

    private static EndpointKey runtimeEndpoint(String secret, ClientAuthentication authMethod) {
        return new EndpointKey("http://idp", "/oauth2/token", null, false, "flow", secret, authMethod,
                OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS, List.of(), List.of());
    }

    private static WorkflowContext workflow(String instanceId) {
        WorkflowDefinition definition = mock(WorkflowDefinition.class);
        when(definition.id()).thenReturn(new WorkflowDefinitionId("acme", "orders", "1.0.0"));
        WorkflowInstanceData instance = mock(WorkflowInstanceData.class);
        when(instance.id()).thenReturn(instanceId);
        WorkflowContext workflow = mock(WorkflowContext.class);
        when(workflow.definition()).thenReturn(definition);
        when(workflow.instanceData()).thenReturn(instance);
        return workflow;
    }
}
