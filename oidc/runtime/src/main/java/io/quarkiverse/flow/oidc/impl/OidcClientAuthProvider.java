package io.quarkiverse.flow.oidc.impl;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import cloud.openworkflow.sdk.types.Errors;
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
 * For the token-exchange grant, the subject token comes from the policy, the workflow input or the caller's identity
 * ({@link SubjectTokenResolver}); the actor token and the token types come from the policy. The negotiated
 * {@code access_token} is returned and the SDK attaches it as {@code Authorization: Bearer <token>} to the downstream
 * call.
 * <p>
 * Without a subject token, token exchange fails with the spec's authentication error (401) and no token is requested:
 * the authorization server would only reject the request with a less helpful error. The same happens when the subject
 * token is a JWT that has expired.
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
    private final String authPolicyName;

    private final EndpointKey policyEndpointKey;
    private final WorkflowValueResolver<EndpointKey> endPointKeyResolver;
    private final WorkflowValueResolver<String> declaredSubjectResolver;
    private final WorkflowValueResolver<Map<String, String>> paramsResolver;

    /**
     * @param policyEndpointKey the policy's endpoint key with its expressions unevaluated; only its static grant is read
     * @param endPointKeyResolver the policy's endpoint key with its expressions evaluated
     * @param declaredSubjectResolver the subject token declared on the policy, {@code null} when it declares none
     * @param paramsResolver the grant parameters other than the subject token
     */
    public OidcClientAuthProvider(
            String authPolicyName,
            OidcClientRegistry clientRegistry,
            OidcConfigResolver configResolver,
            OidcClientWorkflowRegistrar clientWorkflowRegistrar,
            SubjectTokenResolver subjectTokenResolver,
            EndpointKey policyEndpointKey,
            WorkflowValueResolver<EndpointKey> endPointKeyResolver,
            WorkflowValueResolver<String> declaredSubjectResolver,
            WorkflowValueResolver<Map<String, String>> paramsResolver) {
        this.clientRegistry = clientRegistry;
        this.configResolver = configResolver;
        this.clientWorkflowRegistrar = clientWorkflowRegistrar;
        this.subjectTokenResolver = subjectTokenResolver;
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
        // Grant parameters sent to the token endpoint: subject token type, actor token, username/password
        final Map<String, String> params = new HashMap<>(paramsResolver.apply(workflow, task));
        if (policyEndpointKey.grant() == OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE) {
            final String declaredSubject = declaredSubjectResolver.apply(workflow, task);
            Optional<String> subject = subjectTokenResolver.resolve(workflow, task.taskName(), authPolicyName,
                    declaredSubject);
            if (subject.isEmpty()) {
                return CompletableFuture.failedFuture(missingSubjectToken(workflow, task, declaredSubject));
            }
            Optional<WorkflowException> expired = expiredSubjectToken(workflow, task, subject.get());
            if (expired.isPresent()) {
                return CompletableFuture.failedFuture(expired.get());
            }
            params.put(SUBJECT_TOKEN, subject.get());
            // RFC 8693 requires the type; the policy may not declare it when the token comes from input or identity
            params.putIfAbsent(SUBJECT_TOKEN_TYPE, ACCESS_TOKEN_TYPE);
        }
        return negotiate(workflow, task, uri, params);
    }

    private CompletableFuture<String> negotiate(WorkflowContext workflow, TaskContext task, URI uri,
            Map<String, String> params) {
        Duration connectionTimeout = configResolver.resolveConnectionTimeout(
                workflow.definition().id(), task.taskName(), authPolicyName);

        // First try the configured static OidcClients built in build-time or configured by users;
        // if none is found, try to configure/find the OidcClient in runtime (might require runtime expression evaluation)
        final Uni<OidcClient> clientUni = configResolver.resolveOidcClientName(
                workflow.definition().id(), task.taskName(), authPolicyName)
                .map(clientRegistry::get)
                .map(Uni.createFrom()::item)
                .orElseGet(() -> configureOidcClientInRuntime(workflow, task, uri, connectionTimeout));

        return clientUni
                .onItem().transformToUni(client -> {
                    final Uni<Tokens> tokens = params.isEmpty()
                            ? client.getTokens()
                            : client.getTokens(params);
                    return tokens.ifNoItem().after(connectionTimeout).fail();
                })
                .subscribeAsCompletionStage()
                .thenApply(Tokens::getAccessToken);
    }

    /**
     * The spec's authentication error, which a workflow can catch by type, listing what each source had.
     */
    private WorkflowException missingSubjectToken(WorkflowContext workflow, TaskContext task, String declaredSubject) {
        String details = "Task '" + task.taskName() + "' of " + workflow.definition().id() + policy()
                + " has no token to send. "
                + subjectTokenResolver.explainMissing(workflow, task.taskName(), authPolicyName, declaredSubject);
        LOG.debug("Flow OIDC: no subject token for token exchange. {}", details);
        return authenticationError(task, "No subject token for token exchange", details);
    }

    /**
     * The spec's authentication error for a subject token that is a JWT past its {@code exp}, or empty when it isn't (an
     * opaque token, or a JWT without {@code exp}).
     */
    private Optional<WorkflowException> expiredSubjectToken(WorkflowContext workflow, TaskContext task,
            String subjectToken) {
        return SubjectTokenExpiry.expiredAt(subjectToken, Instant.now()).map(expiredAt -> {
            String details = "Task '" + task.taskName() + "' of " + workflow.definition().id() + policy()
                    + " has a subject token that expired at " + expiredAt + ". Start the instance with a fresh token.";
            LOG.debug("Flow OIDC: expired subject token for token exchange. {}", details);
            return authenticationError(task, "Subject token expired for token exchange", details);
        });
    }

    private String policy() {
        return authPolicyName == null ? "" : " (policy '" + authPolicyName + "')";
    }

    private static WorkflowException authenticationError(TaskContext task, String title, String details) {
        return new WorkflowException(WorkflowError
                .error(Errors.AUTHENTICATION.toString(), Errors.AUTHENTICATION.status())
                .instance(task.position().jsonPointer())
                .title(title)
                .details(details)
                .build());
    }

    private Uni<OidcClient> configureOidcClientInRuntime(WorkflowContext workflow, TaskContext task,
            URI uri, Duration connectionTimeout) {
        final Uni<OidcClient> clientUni;
        final EndpointKey endpointKey = endPointKeyResolver.apply(workflow, task);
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
}
