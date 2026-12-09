package io.quarkiverse.flow.oidc.metrics;

import jakarta.enterprise.inject.Instance;

/**
 * Token metrics recorded by the Flow OIDC integration. Every method does nothing by default.
 */
public interface FlowOidcMetrics {

    /**
     * The metrics bean to record with, or {@link NoopFlowOidcMetrics} when none can be looked up: Micrometer is absent,
     * or {@code quarkus.flow.metrics.enabled=false} hides {@link MicrometerFlowOidcMetrics}. Look the bean up through
     * {@link Instance}, as that condition doesn't apply to a plain injection point.
     *
     * @param candidates the metrics beans
     * @return the metrics to record with
     */
    static FlowOidcMetrics select(Instance<FlowOidcMetrics> candidates) {
        return candidates.isResolvable() ? candidates.get() : NoopFlowOidcMetrics.INSTANCE;
    }

    /**
     * A token was requested from an OIDC client.
     *
     * @param grant the grant type, as declared on the policy
     * @param success whether the request succeeded
     */
    default void tokenRequested(String grant, boolean success) {
    }

    /**
     * The token cache was consulted.
     *
     * @param hit whether a cached token (or an acquisition already in progress) was used
     */
    default void cacheLookup(boolean hit) {
    }

    /**
     * Cached tokens were evicted.
     *
     * @param reason why the tokens were evicted
     * @param count how many tokens were evicted
     */
    default void tokensEvicted(EvictionReason reason, int count) {
    }

    /**
     * A subject token was forwarded unchanged, or was missing.
     *
     * @param forwarded whether a subject token was found and forwarded
     */
    default void tokenPropagated(boolean forwarded) {
    }

    enum EvictionReason {
        /** The last instance linked to the token ended. */
        ORPHAN("orphan"),
        /** The token entered the refresh window. */
        NEAR_EXPIRY("near-expiry");

        private final String tag;

        EvictionReason(String tag) {
            this.tag = tag;
        }

        public String tag() {
            return tag;
        }
    }
}