package io.quarkiverse.flow.oidc.subject;

import java.util.Map;
import java.util.Optional;

import cloud.openworkflow.sdk.impl.persistence.metadata.MetaTransient;

/**
 * The caller's tokens captured when a workflow instance starts, kept in the instance metadata under {@link #METADATA_KEY}.
 * <p>
 * One identity can hold the token in several places: its {@code TokenCredential} and the attributes named by
 * {@code subject-token.security-identity.attribute} (globally or for any key). All of them are captured at start, since
 * the identity is gone when the tasks run, and each task picks the one its configuration names.
 * <p>
 * {@link MetaTransient} keeps it out of the persisted metadata (JPA, Redis, MVStore), so it lives only as long as the
 * instance is in memory.
 *
 * @param credentialToken the token of the identity's {@code TokenCredential}, or {@code null} when it has none or it
 *        wasn't read (an attribute is configured globally)
 * @param attributeTokens the tokens found in identity attributes, by attribute name; attributes without a text value
 *        are absent
 */
@MetaTransient
public record CapturedSubjectToken(String credentialToken, Map<String, String> attributeTokens) {

    public static final String METADATA_KEY = "io.quarkiverse.flow.oidc.subject-token";

    public CapturedSubjectToken {
        attributeTokens = attributeTokens == null ? Map.of() : Map.copyOf(attributeTokens);
    }

    /**
     * A capture holding only the {@code TokenCredential} token.
     */
    public CapturedSubjectToken(String credentialToken) {
        this(credentialToken, Map.of());
    }

    /**
     * @param attribute the identity attribute to read, or empty for the {@code TokenCredential}
     * @return the token captured from that source, if any
     */
    public Optional<String> token(Optional<String> attribute) {
        return attribute.isPresent()
                ? Optional.ofNullable(attributeTokens.get(attribute.get()))
                : Optional.ofNullable(credentialToken);
    }

    /**
     * Doesn't print the tokens: instance metadata can end up in logs.
     */
    @Override
    public String toString() {
        return "CapturedSubjectToken[credentialToken=" + (credentialToken == null ? "none" : "***")
                + ", attributes=" + attributeTokens.keySet() + "]";
    }
}
