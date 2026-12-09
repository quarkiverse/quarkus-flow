package io.quarkiverse.flow.oidc.impl;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import cloud.openworkflow.sdk.types.Errors;
import io.quarkiverse.flow.oidc.cache.CachedToken;
import io.quarkiverse.flow.oidc.cache.TokenCacheKey;
import io.quarkiverse.flow.oidc.cache.TokenCacheRepository;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics;
import io.quarkiverse.flow.oidc.registry.EndpointKey;
import io.quarkiverse.flow.oidc.registry.OidcClientRegistry;
import io.quarkiverse.flow.oidc.registry.OidcClientWorkflowRegistrar;
import io.quarkiverse.flow.oidc.registry.OidcConfigResolver;
import io.quarkiverse.flow.oidc.subject.SubjectTokenResolver;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.Tokens;
import io.smallrye.mutiny.Uni;

/**
 * A {@link WorkflowAuthProvider} that negotiates an OAuth2/OIDC access token using a Quarkus {@link OidcClient}.
 *
 * <p>
 * OIDC clients are created eagerly when workflows are registered and stored in {@link OidcClientRegistry}.
 * At runtime, this provider resolves the client name using the same routing logic as registration,
 * retrieves the client from the registry, and negotiates an access token.
 *
 * <p>
 * Per call, in this order:
 * <ol>
 * <li><b>Token propagation</b> ({@code quarkus.flow.oidc.client.<key>.token-propagation.enabled}): the subject token is
 * returned unchanged and no OIDC client is used.</li>
 * <li><b>Token exchange</b>: the subject token comes from the policy, the workflow input or the caller's identity
 * ({@link SubjectTokenResolver}). The exchanged token is cached per subject.</li>
 * <li><b>Client credentials</b>: the token is cached per client, audience and scopes.</li>
 * <li>Other grants (password, refresh token) are negotiated on every call and never cached.</li>
 * </ol>
 * The returned {@code access_token} is attached by the SDK as {@code Authorization: Bearer <token>}.
 * <p>
 * Without a subject token, propagation and exchange fail with the spec's authentication error (401) and the call is not
 * sent: the SDK attaches the header whatever the content, so returning nothing would send {@code Bearer null}.
 */
public final class OidcClientAuthProvider implements WorkflowAuthProvider {

    private static final Logger LOG = LoggerFactory.getLogger(OidcClientAuthProvider.class);

    static final String SUBJECT_TOKEN = "subject_token";
    static final String SUBJECT_TOKEN_TYPE = "subject_token_type";
    static final String ACTOR_TOKEN = "actor_token";
    static final String ACTOR_TOKEN_TYPE = "actor_token_type";
    static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";

    private final OidcClientRegistry clientRegistry;
    private final OidcConfigResolver configResolver;
    private final OidcClientWorkflowRegistrar clientWorkflowRegistrar;
    private final SubjectTokenResolver subjectTokenResolver;
    private final TokenCacheRepository tokenCache;
    private final boolean tokenCacheEnabled;
    private final FlowOidcMetrics metrics;
    private final String authPolicyName;

    private final WorkflowValueResolver<EndpointKey> endPointKeyResolver;
    private final WorkflowValueResolver<Map<String, String>> paramsResolver;

    public OidcClientAuthProvider(
            String authPolicyName,
            OidcClientRegistry clientRegistry,
            OidcConfigResolver configResolver,
            OidcClientWorkflowRegistrar clientWorkflowRegistrar,
            SubjectTokenResolver subjectTokenResolver,
            TokenCacheRepository tokenCache,
            boolean tokenCacheEnabled,
            FlowOidcMetrics metrics,
            WorkflowValueResolver<EndpointKey> endPointKeyResolver,
            WorkflowValueResolver<Map<String, String>> paramsResolver) {
        this.clientRegistry = clientRegistry;
        this.configResolver = configResolver;
        this.clientWorkflowRegistrar = clientWorkflowRegistrar;
        this.subjectTokenResolver = subjectTokenResolver;
        this.tokenCache = tokenCache;
        this.tokenCacheEnabled = tokenCacheEnabled;
        this.metrics = metrics;
        this.authPolicyName = authPolicyName;
        this.endPointKeyResolver = endPointKeyResolver;
        this.paramsResolver = paramsResolver;
    }

    @Override
    public String scheme() {
        return "Bearer";
    }

    @Override
    public CompletableFuture<String> content(WorkflowContext workflow, TaskContext task, URI uri, String method) {
        final WorkflowDefinitionId workflowId = workflow.definition().id();
        // Resolve dynamic grant parameters (subject/actor tokens declared on the policy, username/password)
        final Map<String, String> dynamicParams = paramsResolver.apply(workflow, task);

        final String declaredSubject = dynamicParams.get(SUBJECT_TOKEN);

        if (configResolver.resolveTokenPropagation(workflowId, task.taskName(), authPolicyName)) {
            Optional<String> subject = subjectTokenResolver.resolve(workflow, task.taskName(), authPolicyName, declaredSubject);
            metrics.tokenPropagated(subject.isPresent());
            return subject.map(CompletableFuture::completedFuture)
                    .orElseGet(() -> missingSubjectToken(workflow, task, declaredSubject, "token propagation"));
        }

        final EndpointKey endpointKey = endPointKeyResolver.apply(workflow, task);
        final Optional<String> clientName = configResolver.resolveOidcClientName(workflowId, task.taskName(),
                authPolicyName);
        final Map<String, String> params = new HashMap<>(dynamicParams);
        final String subjectToken;
        final String subjectTokenType;
        final String actorToken;
        final String actorTokenType;
        if (endpointKey.grant() == OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE) {
            Optional<String> subject = subjectTokenResolver.resolve(workflow, task.taskName(), authPolicyName, declaredSubject);
            if (subject.isEmpty()) {
                return missingSubjectToken(workflow, task, declaredSubject, "token exchange");
            }
            subjectToken = subject.get();
            params.put(SUBJECT_TOKEN, subjectToken);
            // RFC 8693 requires the type; the policy may not declare it when the token comes from input or identity
            params.putIfAbsent(SUBJECT_TOKEN_TYPE, ACCESS_TOKEN_TYPE);
            subjectTokenType = params.get(SUBJECT_TOKEN_TYPE);
            actorToken = params.get(ACTOR_TOKEN);
            actorTokenType = params.get(ACTOR_TOKEN_TYPE);
        } else if (endpointKey.grant() == OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS) {
            subjectToken = null;
            subjectTokenType = null;
            actorToken = null;
            actorTokenType = null;
        } else {
            return negotiate(workflow, task, uri, endpointKey, clientName, params).thenApply(Tokens::getAccessToken);
        }

        if (!tokenCacheEnabled) {
            return negotiate(workflow, task, uri, endpointKey, clientName, params).thenApply(Tokens::getAccessToken);
        }
        TokenCacheKey key = TokenCacheKey.builder(clientIdentity(endpointKey, clientName))
                .clientCredentials(clientCredentials(endpointKey, clientName))
                .subject(subjectToken, subjectTokenType)
                .actor(actorToken, actorTokenType)
                .audiences(endpointKey.audiences())
                .scopes(endpointKey.scopes())
                .build();
        AtomicBoolean acquired = new AtomicBoolean();
        CompletableFuture<CachedToken> token = tokenCache.getOrAcquire(key, workflow.instanceData().id(), () -> {
            acquired.set(true);
            return negotiate(workflow, task, uri, endpointKey, clientName, params)
                    .thenApply(OidcClientAuthProvider::toCachedToken);
        });

        token.whenComplete((t, e) -> metrics.cacheLookup(!acquired.get()));
        return token.thenApply(CachedToken::accessToken);
    }

    /**
     * Fails the call with the spec's authentication error, which a workflow can catch by type.
     */
    private CompletableFuture<String> missingSubjectToken(WorkflowContext workflow, TaskContext task,
            String declaredSubject, String purpose) {
        String policy = authPolicyName == null ? "" : " (policy '" + authPolicyName + "')";
        String details = "Task '" + task.taskName() + "' of " + workflow.definition().id() + policy
                + " has no token to send. "
                + subjectTokenResolver.explainMissing(workflow, task.taskName(), authPolicyName, declaredSubject);
        LOG.debug("Flow OIDC: no subject token for {}. {}", purpose, details);
        return CompletableFuture.failedFuture(new WorkflowException(WorkflowError
                .error(Errors.AUTHENTICATION.toString(), Errors.AUTHENTICATION.status())
                .instance(task.position().jsonPointer())
                .title("No subject token for " + purpose)
                .details(details)
                .build()));
    }

    private CompletableFuture<Tokens> negotiate(WorkflowContext workflow, TaskContext task, URI uri,
            EndpointKey endpointKey, Optional<String> clientName, Map<String, String> params) {
        Duration connectionTimeout = configResolver.resolveConnectionTimeout(
                workflow.definition().id(), task.taskName(), authPolicyName);

        // First try the configured static OidcClients built in build-time or configured by users;
        // if none is found, try to configure/find the OidcClient in runtime (might require runtime expression evaluation)
        final Uni<OidcClient> clientUni = clientName
                .map(clientRegistry::get)
                .map(Uni.createFrom()::item)
                .orElseGet(() -> configureOidcClientInRuntime(workflow, task, endpointKey, uri, connectionTimeout));

        String grant = endpointKey.grant() == null ? null : endpointKey.grant().value();
        return clientUni
                .onItem().transformToUni(client -> {
                    final Uni<Tokens> tokens = params.isEmpty()
                            ? client.getTokens()
                            : client.getTokens(params);
                    return tokens.ifNoItem().after(connectionTimeout).fail();
                })
                .subscribeAsCompletionStage()
                .whenComplete((tokens, error) -> metrics.tokenRequested(grant, error == null));
    }

    private Uni<OidcClient> configureOidcClientInRuntime(WorkflowContext workflow, TaskContext task,
            EndpointKey endpointKey, URI uri, Duration connectionTimeout) {
        final Uni<OidcClient> clientUni;
        OidcClient cachedClient = clientRegistry.getByEndpoint(endpointKey);
        clientUni = cachedClient != null
                ? Uni.createFrom().item(cachedClient)
                : clientWorkflowRegistrar.registerDynamicOidcClientFor(endpointKey,
                        configResolver.resolveCreationTimeout(
                                workflow.definition().id(), task.taskName(), authPolicyName),
                        connectionTimeout)
                        .onItem().ifNull().failWith(() -> new IllegalStateException(
                                "Unable to create OIDC client for " + workflow.definition().id() + ", task: "
                                        + task.taskName() + " to access URI " + uri));
        return clientUni;
    }

    /**
     * The named client, or the endpoint and client id of a client built from the policy. Never the client secret.
     */
    private static String clientIdentity(EndpointKey endpointKey, Optional<String> clientName) {
        return clientName.map(name -> "named:" + name)
                .orElseGet(() -> "endpoint:" + endpointKey.authority() + endpointKey.tokenPath() + "#"
                        + endpointKey.clientId());
    }

    /**
     * What else tells apart clients built from the policy with the same identity; the cache key keeps only its hash.
     * A named client is configured by Quarkus, so its name is enough.
     */
    private static String clientCredentials(EndpointKey endpointKey, Optional<String> clientName) {
        if (clientName.isPresent()) {
            return null;
        }
        // The secret goes last: the other fields can't contain the separator, so no two configurations collide
        return endpointKey.openIdConnect() + "|" + endpointKey.clientAuthMethod() + "|"
                + Objects.requireNonNullElse(endpointKey.clientSecret(), "");
    }

    private static CachedToken toCachedToken(Tokens tokens) {
        Long expiresAt = tokens.getAccessTokenExpiresAt();
        return new CachedToken(tokens.getAccessToken(), expiresAt == null ? null : Instant.ofEpochSecond(expiresAt),
                Instant.now());
    }
}
