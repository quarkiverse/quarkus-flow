package io.quarkiverse.flow.oidc.subject;

import java.util.Objects;

import cloud.openworkflow.sdk.impl.persistence.metadata.MetaTransient;

/**
 * The caller's token captured when a workflow instance starts, kept in the instance metadata under {@link #METADATA_KEY}.
 * <p>
 * {@link MetaTransient} keeps it out of the persisted metadata (JPA, Redis, MVStore), so it lives only as long as the
 * instance is in memory.
 *
 * @param token the raw token
 */
@MetaTransient
public record CapturedSubjectToken(String token) {

    public static final String METADATA_KEY = "io.quarkiverse.flow.oidc.subject-token";

    public CapturedSubjectToken {
        Objects.requireNonNull(token, "'token' must not be null");
    }

    /**
     * Doesn't print the token: instance metadata can end up in logs.
     */
    @Override
    public String toString() {
        return "CapturedSubjectToken[token=***]";
    }
}
