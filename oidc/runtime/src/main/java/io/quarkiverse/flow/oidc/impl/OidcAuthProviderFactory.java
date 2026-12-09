package io.quarkiverse.flow.oidc.impl;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData;
import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.api.types.OAuth2TokenDefinition;
import cloud.openworkflow.sdk.api.types.ReferenceableAuthenticationPolicy;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowUtils;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.auth.AuthProviderFactory;
import cloud.openworkflow.sdk.impl.auth.DefaultAuthProviderFactory;
import cloud.openworkflow.sdk.impl.auth.OAuthPolicyData;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import io.quarkiverse.flow.oidc.cache.TokenCacheRepository;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics;
import io.quarkiverse.flow.oidc.registry.EndpointKey;
import io.quarkiverse.flow.oidc.registry.OidcClientRegistry;
import io.quarkiverse.flow.oidc.registry.OidcClientWorkflowRegistrar;
import io.quarkiverse.flow.oidc.registry.OidcConfigResolver;
import io.quarkiverse.flow.oidc.subject.SubjectTokenResolver;

/**
 * An {@link AuthProviderFactory} that routes OAuth2/OIDC token negotiation through Quarkus OIDC clients.
 * <p>
 * <b>Lifecycle & Timing:</b>
 * <p>
 * This factory is called by the Open Workflow SDK <b>once at application startup</b> per workflow,
 * not per HTTP request. When {@link #authFromPolicy} is called:
 * <ol>
 * <li>Static OIDC clients (policies without runtime expressions) are registered eagerly via
 * {@link io.quarkiverse.flow.oidc.registry.OidcClientWorkflowRegistrar#registerStaticOidcClientsFor}</li>
 * <li>An {@link OidcClientAuthProvider} is created and returned to the SDK</li>
 * <li>The SDK caches this provider and uses it for all subsequent workflow executions</li>
 * </ol>
 * <p>
 * Dynamic OIDC clients (policies with runtime expressions like {@code ${ $secret.xxx }}) are registered
 * lazily by {@link OidcClientAuthProvider} when the workflow executes and runtime context is available.
 * <p>
 * <b>Delegation:</b>
 * <p>
 * For authentication types this extension doesn't handle (basic, bearer, digest), requests are
 * delegated to the SDK's {@link DefaultAuthProviderFactory} to preserve existing behavior.
 *
 * @see OidcClientAuthProvider for runtime token negotiation
 * @see io.quarkiverse.flow.oidc.registry.OidcClientWorkflowRegistrar for client registration logic
 */
public class OidcAuthProviderFactory extends DefaultAuthProviderFactory {

    private final OidcClientRegistry clientRegistry;
    private final OidcConfigResolver configResolver;
    private final OidcClientWorkflowRegistrar workflowRegistrar;
    private final SubjectTokenResolver subjectTokenResolver;
    private final TokenCacheRepository tokenCache;
    private final boolean tokenCacheEnabled;
    private final FlowOidcMetrics metrics;

    private String authName;

    public OidcAuthProviderFactory(OidcClientRegistry clientRegistry,
            OidcClientWorkflowRegistrar workflowRegistrar,
            OidcConfigResolver configResolver,
            SubjectTokenResolver subjectTokenResolver,
            TokenCacheRepository tokenCache,
            boolean tokenCacheEnabled,
            FlowOidcMetrics metrics) {
        this.clientRegistry = clientRegistry;
        this.workflowRegistrar = workflowRegistrar;
        this.configResolver = configResolver;
        this.subjectTokenResolver = subjectTokenResolver;
        this.tokenCache = tokenCache;
        this.tokenCacheEnabled = tokenCacheEnabled;
        this.metrics = metrics;
    }

    @Override
    public Optional<WorkflowAuthProvider> authFromPolicy(WorkflowDefinition definition,
            ReferenceableAuthenticationPolicy auth) {
        this.authName = authPolicyName(auth);
        return super.authFromPolicy(definition, auth);
    }

    /**
     * The policy's endpoint and credentials, with their expressions evaluated; only needed for a client built from the
     * policy.
     */
    private WorkflowValueResolver<EndpointKey> resolveEndpointKey(WorkflowApplication app, EndpointKey endpointKey) {
        WorkflowValueResolver<String> authResolver = WorkflowUtils.buildStringFilter(app, endpointKey.authority());
        WorkflowValueResolver<String> clientIdFilter = WorkflowUtils.buildStringFilter(app, endpointKey.clientId());
        WorkflowValueResolver<String> clientSecretFilter = WorkflowUtils.buildStringFilter(app, endpointKey.clientSecret());
        return (w, t, m) -> EndpointKey.fromNonResolved(authResolver.apply(w, t, m), clientIdFilter.apply(w, t, m),
                clientSecretFilter.apply(w, t, m), endpointKey);
    }

    private WorkflowValueResolver<Map<String, String>> resolveDynamicGrantParams(WorkflowApplication app,
            OAuth2AuthenticationData authData) {
        if (authData.getGrant() == OAuth2AuthenticationDataGrant.PASSWORD) {
            WorkflowValueResolver<String> userFilter = WorkflowUtils.buildStringFilter(app, authData.getUsername());
            WorkflowValueResolver<String> passwordFilter = WorkflowUtils.buildStringFilter(app, authData.getPassword());
            return (workflow, task, model) -> {
                Map<String, String> params = new HashMap<>();
                String username = userFilter.apply(workflow, task, model);
                if (username != null) {
                    params.put("username", username);
                }
                String password = passwordFilter.apply(workflow, task, model);
                if (password != null) {
                    params.put("password", password);
                }
                return params;
            };
        } else if (authData.getGrant() == OAuth2AuthenticationDataGrant.URN_IETF_PARAMS_OAUTH_GRANT_TYPE_TOKEN_EXCHANGE) {
            // TOKEN_EXCHANGE grant requires subject and actor tokens; the subject token itself comes from
            // resolveDeclaredSubject, as it is also the token propagation forwards
            Optional<WorkflowValueResolver<Map<String, String>>> subjectResolver = resolveTokenParam(app, authData.getSubject(),
                    null, OidcClientAuthProvider.SUBJECT_TOKEN_TYPE);
            Optional<WorkflowValueResolver<Map<String, String>>> actorResolver = resolveTokenParam(app, authData.getActor(),
                    OidcClientAuthProvider.ACTOR_TOKEN, OidcClientAuthProvider.ACTOR_TOKEN_TYPE);
            return (workflow, task, model) -> {
                Map<String, String> params = new HashMap<>();
                subjectResolver.ifPresent(resolver -> params.putAll(resolver.apply(workflow, task, model)));
                actorResolver.ifPresent(resolver -> params.putAll(resolver.apply(workflow, task, model)));
                return params;
            };
        }
        return (workflow, task, model) -> Map.of();

    }

    /**
     * The subject token declared on the policy, whatever its grant: token exchange sends it, and token propagation
     * forwards it before any other source. {@code null} when the policy declares none.
     */
    private static WorkflowValueResolver<String> resolveDeclaredSubject(WorkflowApplication app,
            OAuth2AuthenticationData authData) {
        OAuth2TokenDefinition subject = authData.getSubject();
        if (subject == null || subject.getToken() == null) {
            return (workflow, task, model) -> null;
        }
        return WorkflowUtils.buildStringFilter(app, subject.getToken());
    }

    /**
     * @param tokenKey the parameter for the token, or {@code null} to leave the token out
     */
    private Optional<WorkflowValueResolver<Map<String, String>>> resolveTokenParam(
            WorkflowApplication app, OAuth2TokenDefinition definition, String tokenKey, String typeKey) {
        if (definition == null) {
            return Optional.empty();
        }
        WorkflowValueResolver<String> tokenFilter = tokenKey == null ? null
                : WorkflowUtils.buildStringFilter(app, definition.getToken());
        WorkflowValueResolver<String> typeFilter = WorkflowUtils.buildStringFilter(app, definition.getType());
        return Optional.of((workflow, task, model) -> {
            Map<String, String> params = new HashMap<>();
            final String token = tokenFilter == null ? null : tokenFilter.apply(workflow, task, model);
            if (token != null) {
                params.put(tokenKey, token);
            }
            final String type = typeFilter.apply(workflow, task, model);
            if (type != null) {
                params.put(typeKey, type);
            }
            return params;
        });
    }

    @Override
    protected WorkflowAuthProvider oAuth2AuthProvider(
            WorkflowApplication app, Workflow workflow, OAuthPolicyData policyData) {
        return build(app, workflow, policyData);
    }

    @Override
    protected WorkflowAuthProvider openIdAuthProvider(
            WorkflowApplication app, Workflow workflow, OAuthPolicyData policyData) {
        return build(app, workflow, policyData);
    }

    private WorkflowAuthProvider build(WorkflowApplication app, Workflow workflow, OAuthPolicyData policyData) {
        OAuth2AuthenticationData authData = policyData.data();
        // Register static OIDC clients (policies without runtime expressions).
        // This is called once at application startup by the SDK, not per HTTP request.
        // The processedWorkflows Set in the registrar ensures each workflow is processed only once.
        // Dynamic clients (with expressions) are skipped here and registered lazily by the provider.
        workflowRegistrar.registerStaticOidcClientsFor(workflow);
        // Grant, scopes and audiences are static; the endpoint and credentials may hold expressions
        EndpointKey policyEndpointKey = EndpointKey.from(authData);
        return new OidcClientAuthProvider(
                authName,
                clientRegistry,
                configResolver,
                workflowRegistrar,
                subjectTokenResolver,
                tokenCache,
                tokenCacheEnabled,
                metrics,
                policyEndpointKey,
                resolveEndpointKey(app, policyEndpointKey),
                resolveDeclaredSubject(app, authData),
                resolveDynamicGrantParams(app, authData));
    }

    private static String authPolicyName(ReferenceableAuthenticationPolicy auth) {
        return auth != null && auth.getAuthenticationPolicyReference() != null
                ? auth.getAuthenticationPolicyReference().getUse()
                : null;
    }
}
