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
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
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
import io.quarkiverse.flow.oidc.subject.SubjectTokenExpiry;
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
 * ({@link SubjectTokenResolver}). The exchanged token is cached per subject. With
 * {@code token-exchange.refresh-token.enabled}, the exchange also asks for a refresh token, and an expired exchanged
 * token is renewed with it instead of exchanging the subject token again, which may have expired too (for example after
 * a {@code listen}). If the renewal fails, the subject token is exchanged again.</li>
 * <li><b>Client credentials</b>: the token is cached per client, audience and scopes.</li>
 * <li>Other grants (password, refresh token) are negotiated on every call and never cached.</li>
 * </ol>
 * The returned {@code access_token} is attached by the SDK as {@code Authorization: Bearer <token>}.
 * <p>
 * Without a subject token, propagation and exchange fail with the spec's authentication error (401) and the call is not
 * sent: the SDK attaches the header whatever the content, so returning nothing would send {@code Bearer null}. The same
 * happens when the subject token is a JWT that has expired, instead of a rejection by the downstream service or the
 * authorization server.
 */
public final class OidcClientAuthProvider implements WorkflowAuthProvider {

    private static final Logger LOG = LoggerFactory.getLogger(OidcClientAuthProvider.class);

    static final String SUBJECT_TOKEN = "subject_token";
    static final String SUBJECT_TOKEN_TYPE = "subject_token_type";
    static final String ACTOR_TOKEN = "actor_token";
    static final String ACTOR_TOKEN_TYPE = "actor_token_type";
    static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";
    static final String REQUESTED_TOKEN_TYPE = "requested_token_type";
    static final String REFRESH_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:refresh_token";
    static final String REFRESH_EXPIRES_IN = "refresh_expires_in";
    static final String REFRESH_GRANT = "refresh_token";

    private final OidcClientRegistry clientRegistry;
    private final OidcConfigResolver configResolver;
    private final OidcClientWorkflowRegistrar clientWorkflowRegistrar;
    private final SubjectTokenResolver subjectTokenResolver;
    private final TokenCacheRepository tokenCache;
    private final boolean tokenCacheEnabled;
    private final FlowOidcMetrics metrics;
    private final String authPolicyName;

    private final EndpointKey policyEndpointKey;
    private final WorkflowValueResolver<EndpointKey> endPointKeyResolver;
    private final WorkflowValueResolver<String> declaredSubjectResolver;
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
            EndpointKey policyEndpointKey,
            WorkflowValueResolver<EndpointKey> endPointKeyResolver,
            WorkflowValueResolver<String> declaredSubjectResolver,
            WorkflowValueResolver<Map<String, String>> paramsResolver) {
        this.clientRegistry = clientRegistry;
        this.configResolver = configResolver;
        this.clientWorkflowRegistrar = clientWorkflowRegistrar;
        this.subjectTokenResolver = subjectTokenResolver;
        this.tokenCache = tokenCache;
        this.tokenCacheEnabled = tokenCacheEnabled;
        this.metrics = metrics;
        this.authPolicyName = authPolicyName;
        this.policyEndpointKey = policyEndpointKey;
        this.endPointKeyResolver = endPointKeyResolver;
        this.declaredSubjectResolver = declaredSubjectResolver;
        this.paramsResolver = paramsResolver;
    }

    @Override
    public String scheme() {
        return "Bearer";
    }

    @Override
    public CompletableFuture<String> content(WorkflowContext workflow, TaskContext task, URI uri, String method) {
        final WorkflowDefinitionId workflowId = workflow.definition().id();
        // The subject token declared on the policy, whatever its grant: propagation forwards it before other sources
        final String declaredSubject = declaredSubjectResolver.apply(workflow, task);

        if (configResolver.resolveTokenPropagation(workflowId, task.taskName(), authPolicyName)) {
            Optional<String> subject = subjectTokenResolver.resolve(workflow, task.taskName(), authPolicyName,
                    declaredSubject);
            Optional<WorkflowException> expired = subject
                    .flatMap(token -> expiredSubjectToken(workflow, task, token, "token propagation"));
            metrics.tokenPropagated(subject.isPresent() && expired.isEmpty());
            if (expired.isPresent()) {
                return CompletableFuture.failedFuture(expired.get());
            }
            return subject.map(CompletableFuture::completedFuture)
                    .orElseGet(() -> missingSubjectToken(workflow, task, declaredSubject, "token propagation"));
        }

        final Optional<String> clientName = configResolver.resolveOidcClientName(workflowId, task.taskName(),
                authPolicyName);
        // A named client brings its own endpoint and credentials: only the policy's static grant, scopes and audiences
        // are used, so its expressions are evaluated only for a client built from the policy
        final EndpointKey endpointKey = clientName.isPresent() ? policyEndpointKey
                : endPointKeyResolver.apply(workflow, task);
        // Grant parameters sent to the token endpoint: subject token type, actor token, username/password
        final Map<String, String> params = new HashMap<>(paramsResolver.apply(workflow, task));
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
            // A refresh token is only kept, and so only worth asking for, in the cache
            if (tokenCacheEnabled
                    && configResolver.resolveExchangeRefreshToken(workflowId, task.taskName(), authPolicyName)) {
                params.put(REQUESTED_TOKEN_TYPE, REFRESH_TOKEN_TYPE);
            }
        } else if (endpointKey.grant() == OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS) {
            subjectToken = null;
            subjectTokenType = null;
            actorToken = null;
            actorTokenType = null;
        } else {
            return negotiate(workflow, task, uri, endpointKey, clientName, params).thenApply(Tokens::getAccessToken);
        }

        if (!tokenCacheEnabled) {
            Optional<WorkflowException> expired = expiredSubjectToken(workflow, task, subjectToken, "token exchange");
            if (expired.isPresent()) {
                return CompletableFuture.failedFuture(expired.get());
            }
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
        CompletableFuture<CachedToken> token = tokenCache.getOrAcquire(key, workflow.instanceData().id(), previous -> {
            acquired.set(true);
            Supplier<CompletableFuture<CachedToken>> obtain = () -> expiredSubjectToken(workflow, task, subjectToken,
                    "token exchange")
                    .<CompletableFuture<CachedToken>> map(CompletableFuture::failedFuture)
                    .orElseGet(() -> negotiate(workflow, task, uri, endpointKey, clientName, params)
                            .thenApply(tokens -> toCachedToken(tokens, null)));
            if (previous == null || !previous.renewable()) {
                return obtain.get();
            }
            // Renew first: the subject token may have expired since the exchange
            return refresh(workflow, task, uri, endpointKey, clientName, previous)
                    .exceptionallyCompose(error -> {
                        LOG.debug("Flow OIDC: renewing the token of task '{}' failed ({}), exchanging again",
                                task.taskName(), error.getClass().getSimpleName());
                        return obtain.get();
                    });
        });

        token.whenComplete((t, e) -> {
            metrics.cacheLookup(!acquired.get());
            unlinkIfEnded(workflow);
        });
        return token.thenApply(CachedToken::accessToken);
    }

    /**
     * Cancelling, or a failing branch, doesn't wait for running tasks, so this call may have linked the instance after
     * {@link io.quarkiverse.flow.oidc.cache.TokenCacheLifecycleListener} unlinked it. The SDK sets the final status
     * before it notifies listeners, so a call that links too late sees that status here, and unlinks again.
     */
    private void unlinkIfEnded(WorkflowContext workflow) {
        WorkflowStatus status = workflow.instanceData().status();
        if (status == WorkflowStatus.COMPLETED || status == WorkflowStatus.FAULTED
                || status == WorkflowStatus.CANCELLED) {
            metrics.tokensEvicted(FlowOidcMetrics.EvictionReason.ORPHAN,
                    tokenCache.unlinkInstance(workflow.instanceData().id()));
        }
    }

    /**
     * The spec's authentication error for a subject token that is a JWT past its {@code exp}, or empty when it isn't (an
     * opaque token, or no subject token at all). Sending it would only get it rejected downstream or by the token
     * endpoint, with a less helpful error.
     */
    private Optional<WorkflowException> expiredSubjectToken(WorkflowContext workflow, TaskContext task,
            String subjectToken, String purpose) {
        return SubjectTokenExpiry.expiredAt(subjectToken, Instant.now()).map(expiredAt -> {
            String policy = authPolicyName == null ? "" : " (policy '" + authPolicyName + "')";
            String details = "Task '" + task.taskName() + "' of " + workflow.definition().id() + policy
                    + " has a subject token that expired at " + expiredAt + ". Start the instance with a fresh token"
                    + ("token exchange".equals(purpose)
                            ? ", or set token-exchange.refresh-token.enabled so the exchanged token is renewed."
                            : ".");
            LOG.debug("Flow OIDC: expired subject token for {}. {}", purpose, details);
            return new WorkflowException(WorkflowError
                    .error(Errors.AUTHENTICATION.toString(), Errors.AUTHENTICATION.status())
                    .instance(task.position().jsonPointer())
                    .title("Subject token expired for " + purpose)
                    .details(details)
                    .build());
        });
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

    /**
     * Renews {@code previous} with its refresh token, using the client that obtained it.
     */
    private CompletableFuture<CachedToken> refresh(WorkflowContext workflow, TaskContext task, URI uri,
            EndpointKey endpointKey, Optional<String> clientName, CachedToken previous) {
        Duration connectionTimeout = configResolver.resolveConnectionTimeout(
                workflow.definition().id(), task.taskName(), authPolicyName);
        return oidcClient(workflow, task, uri, endpointKey, clientName, connectionTimeout)
                .onItem().transformToUni(client -> client.refreshTokens(previous.refreshToken())
                        .ifNoItem().after(connectionTimeout).fail())
                .subscribeAsCompletionStage()
                .whenComplete((tokens, error) -> metrics.tokenRequested(REFRESH_GRANT, error == null))
                .thenApply(tokens -> toCachedToken(tokens, previous));
    }

    /**
     * First the static OidcClients built at build time or configured by users; if none is found, the OidcClient
     * configured or found at runtime (might require runtime expression evaluation).
     */
    private Uni<OidcClient> oidcClient(WorkflowContext workflow, TaskContext task, URI uri, EndpointKey endpointKey,
            Optional<String> clientName, Duration connectionTimeout) {
        return clientName
                .map(clientRegistry::get)
                .map(Uni.createFrom()::item)
                .orElseGet(() -> configureOidcClientInRuntime(workflow, task, endpointKey, uri, connectionTimeout));
    }

    private CompletableFuture<Tokens> negotiate(WorkflowContext workflow, TaskContext task, URI uri,
            EndpointKey endpointKey, Optional<String> clientName, Map<String, String> params) {
        Duration connectionTimeout = configResolver.resolveConnectionTimeout(
                workflow.definition().id(), task.taskName(), authPolicyName);
        final Uni<OidcClient> clientUni = oidcClient(workflow, task, uri, endpointKey, clientName, connectionTimeout);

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

    /**
     * @param renewed the token these tokens renew, whose refresh token is kept when the server doesn't rotate it; or
     *        {@code null}
     */
    private static CachedToken toCachedToken(Tokens tokens, CachedToken renewed) {
        Long expiresAt = tokens.getAccessTokenExpiresAt();
        Instant now = Instant.now();
        String refreshToken = tokens.getRefreshToken();
        Instant refreshExpiresAt = refreshToken == null ? null : refreshExpiresAt(tokens, refreshToken, now);
        if (refreshToken == null && renewed != null) {
            refreshToken = renewed.refreshToken();
            refreshExpiresAt = renewed.refreshExpiresAt();
        }
        return new CachedToken(tokens.getAccessToken(), expiresAt == null ? null : Instant.ofEpochSecond(expiresAt),
                now, refreshToken, refreshExpiresAt);
    }

    /**
     * {@code refresh_expires_in} when the server sends a positive one (a Keycloak extension), otherwise the refresh
     * token's own {@code exp} when it is a JWT; {@code null} when neither says.
     */
    private static Instant refreshExpiresAt(Tokens tokens, String refreshToken, Instant now) {
        try {
            String expiresIn = tokens.get(REFRESH_EXPIRES_IN);
            long seconds = expiresIn == null ? 0 : Long.parseLong(expiresIn);
            if (seconds > 0) {
                return now.plusSeconds(seconds);
            }
        } catch (RuntimeException e) {
            // Not a number: fall back to the token itself
        }
        return SubjectTokenExpiry.expiresAt(refreshToken).orElse(null);
    }
}
