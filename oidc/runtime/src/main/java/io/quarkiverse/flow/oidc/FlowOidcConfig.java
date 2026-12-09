package io.quarkiverse.flow.oidc;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Runtime configuration for the Quarkus Flow OIDC integration.
 */
@ConfigMapping(prefix = "quarkus.flow.oidc")
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
public interface FlowOidcConfig {

    /**
     * Whether OAuth2/OIDC token negotiation should be delegated to {@code quarkus-oidc-client}. When disabled, the
     * Open Workflow SDK falls back to its own token negotiation.
     */
    @WithDefault("true")
    boolean enabled();

    /**
     * The number of seconds after which the current OIDC client creation times out.
     */
    @WithDefault("10s")
    Duration creationTimeout();

    /**
     * The number of seconds after which the current OIDC connection request times out.
     */
    @WithDefault("10s")
    Duration connectionTimeout();

    /**
     * Per-workflow/task OIDC client routing overrides, keyed by composite identifier.
     * <p>
     * Keys can be:
     * <ul>
     * <li>{@code <namespace>:<name>:<version>:<taskName>} — task-level override</li>
     * <li>{@code <namespace>:<name>:<version>} — workflow-level override</li>
     * <li>{@code <namespace>:<name>} — versionless override, applied to all versions of the workflow</li>
     * <li>{@code <authPolicyName>} — named authentication policy override</li>
     * </ul>
     */
    Map<String, ClientOverrideConfig> client();

    /**
     * Where the subject token used for token propagation and token exchange comes from.
     */
    SubjectTokenConfig subjectToken();

    /**
     * Caching of exchanged and client-credentials tokens.
     */
    TokenCacheConfig tokenCache();

    /**
     * Routes a workflow, task or named authentication policy to a pre-configured Quarkus OIDC client.
     */
    interface ClientOverrideConfig {

        /**
         * Forwarding of the subject token to the downstream service.
         */
        TokenPropagationConfig tokenPropagation();

        /**
         * Where the subject token comes from, overriding {@code quarkus.flow.oidc.subject-token.*} for this key.
         */
        SubjectTokenOverrideConfig subjectToken();

        /**
         * Token exchange options for this key.
         */
        TokenExchangeConfig tokenExchange();

        /**
         * The Quarkus OIDC client name to use, configured under {@code quarkus.oidc-client.<name>}. That client's own
         * configuration governs the token endpoint and its request timeouts.
         */
        Optional<String> name();

        /**
         * The number of seconds after which the current OIDC client creation times out.
         */
        @WithDefault("10s")
        Duration creationTimeout();

        /**
         * The number of seconds after which the current OIDC connection request times out.
         * <p>
         * This timeout is used for:
         * <ul>
         * <li>The internal HTTP client timeout when creating the OIDC client</li>
         * <li>The await timeout when negotiating access tokens</li>
         * </ul>
         * <p>
         * For named clients (via {@link #name()}), this setting is ignored and the named client's own
         * {@code connection-timeout} is used instead.
         */
        @WithDefault("10s")
        Duration connectionTimeout();
    }

    /**
     * Forwarding of the subject token to the downstream service.
     */
    interface TokenPropagationConfig {

        /**
         * Whether to forward the subject token unchanged as {@code Authorization: Bearer <token>} instead of
         * negotiating a token with the OIDC client. Takes precedence over token exchange.
         * <p>
         * Unset entries don't override a less specific key, so a task-level entry that only sets
         * {@link ClientOverrideConfig#name()} keeps the workflow-level value. When no key sets it, propagation is off.
         */
        Optional<Boolean> enabled();
    }

    /**
     * Token exchange options for one workflow, task or named authentication policy.
     */
    interface TokenExchangeConfig {

        /**
         * Renewal of the exchanged token with a refresh token.
         */
        ExchangeRefreshTokenConfig refreshToken();
    }

    /**
     * Renewal of the exchanged token with a refresh token, so a task that runs after the caller's token expired (for
     * example after a {@code listen}) still acts for the caller.
     */
    interface ExchangeRefreshTokenConfig {

        /**
         * Whether to ask for a refresh token in the exchange ({@code requested_token_type} set to
         * {@code urn:ietf:params:oauth:token-type:refresh_token}) and renew the exchanged token with it once it expires,
         * instead of exchanging the subject token again. Needs the token cache.
         * <p>
         * The authorization server must allow it, or the exchange fails: in Keycloak, set the requesting client's
         * {@code standard.token.exchange.enableRefreshRequestedTokenType} to {@code SAME_SESSION}. The refresh token then
         * lives as long as the caller's session.
         * <p>
         * Unset entries don't override a less specific key. When no key sets it, it is off.
         */
        Optional<Boolean> enabled();
    }

    /**
     * Subject token sources for one workflow, task or named authentication policy. Unset entries don't override a less
     * specific key; when no key sets a value, {@code quarkus.flow.oidc.subject-token.*} applies.
     */
    interface SubjectTokenOverrideConfig {

        /**
         * The workflow input field holding the subject token.
         */
        Optional<String> inputKey();

        /**
         * Use of the caller's token captured from the {@code SecurityIdentity}.
         */
        SecurityIdentityOverrideConfig securityIdentity();
    }

    /**
     * Use of the caller's token captured from the {@code SecurityIdentity}, for one workflow, task or named
     * authentication policy.
     * <p>
     * The token is captured once, when the instance starts. Every attribute named by any key is captured then, so each
     * task can use its own.
     */
    interface SecurityIdentityOverrideConfig {

        /**
         * Whether to use the caller's token captured when the instance started.
         */
        Optional<Boolean> enabled();

        /**
         * The identity attribute holding the raw token. An entry can't go back to the {@code TokenCredential} once a less
         * specific key, or {@code quarkus.flow.oidc.subject-token.security-identity.attribute}, names an attribute.
         */
        Optional<String> attribute();
    }

    /**
     * Subject token sources, used in this order: the {@code subject} declared on the authentication policy, the
     * workflow input, then the caller's {@code SecurityIdentity} captured when the instance starts.
     * <p>
     * These are the defaults; {@code quarkus.flow.oidc.client.<key>.subject-token.*} overrides them per workflow, task
     * or named authentication policy.
     */
    interface SubjectTokenConfig {

        /**
         * The workflow input field holding the subject token.
         * <p>
         * The workflow input is persisted with the instance when a persistence module is present, so a token passed
         * this way is stored like the rest of the input.
         */
        @WithDefault("subjectToken")
        String inputKey();

        /**
         * Capture of the caller's token from the {@code SecurityIdentity}.
         */
        SecurityIdentityConfig securityIdentity();
    }

    /**
     * Capture of the caller's token from the {@code SecurityIdentity} when a workflow instance starts.
     */
    interface SecurityIdentityConfig {

        /**
         * Whether to use the caller's token, captured when a workflow instance starts. The token is captured when this
         * or any {@code client.<key>.subject-token.security-identity.enabled} is {@code true}. The instance must be started
         * inside
         * the request; an instance started from another thread sees no identity.
         */
        @WithDefault("true")
        boolean enabled();

        /**
         * The identity attribute holding the raw token, for authentication mechanisms that don't expose it as a
         * {@code TokenCredential} (for example, set by an application {@code SecurityIdentityAugmentor}). When unset,
         * the token is read from the identity's {@code TokenCredential}, which covers {@code quarkus-oidc} and
         * {@code smallrye-jwt}.
         */
        Optional<String> attribute();
    }

    /**
     * Caching of exchanged and client-credentials tokens.
     */
    interface TokenCacheConfig {

        /**
         * Whether to cache exchanged and client-credentials tokens. When disabled, every call requests a new token.
         */
        @WithDefault("true")
        boolean enabled();

        /**
         * A cached token that expires within this window is treated as expired, so the next call requests a new one.
         */
        @WithDefault("30s")
        Duration refreshWindow();

        /**
         * How often tokens that entered the refresh window are evicted in the background. {@code 0} disables the
         * background eviction; expired tokens are then dropped only when they are looked up.
         */
        @WithDefault("60s")
        Duration monitorInterval();
    }
}
