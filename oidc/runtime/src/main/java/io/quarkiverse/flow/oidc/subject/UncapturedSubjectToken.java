package io.quarkiverse.flow.oidc.subject;

import java.util.Objects;

import cloud.openworkflow.sdk.impl.persistence.metadata.MetaTransient;

/**
 * Why no caller token was captured when a workflow instance started, kept under
 * {@link CapturedSubjectToken#METADATA_KEY} in place of the token, so a missing subject token can be explained.
 * <p>
 * {@link MetaTransient} like the token: an instance restored after a restart holds neither.
 *
 * @param reason why nothing was captured, never a token value
 */
@MetaTransient
record UncapturedSubjectToken(String reason) {

    UncapturedSubjectToken {
        Objects.requireNonNull(reason, "'reason' must not be null");
    }
}
