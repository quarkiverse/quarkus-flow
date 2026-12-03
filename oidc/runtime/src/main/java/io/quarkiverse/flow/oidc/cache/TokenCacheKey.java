package io.quarkiverse.flow.oidc.cache;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Identifies a cached token.
 * <p>
 * The subject token is kept only as a SHA-256 hash, never in plaintext. Client-credentials tokens have no subject, so
 * their hash is empty and one token is shared by every caller of the same client, audience and scopes.
 *
 * @param client the OIDC client identity: the resolved Quarkus OIDC client name, or the endpoint key of a client
 *        registered at runtime
 * @param subjectTokenHash SHA-256 hex of the subject token, or empty when there is no subject
 * @param audience the requested audience, or empty
 * @param scopes the requested scopes, sorted
 */
public record TokenCacheKey(String client, String subjectTokenHash, String audience, List<String> scopes) {

    public TokenCacheKey {
        Objects.requireNonNull(client, "'client' must not be null");
        subjectTokenHash = subjectTokenHash == null ? "" : subjectTokenHash;
        audience = audience == null ? "" : audience;
        scopes = scopes == null ? List.of() : scopes.stream().sorted().toList();
    }

    /**
     * Builds a key for a token obtained on behalf of {@code subjectToken}.
     *
     * @param subjectToken the subject token, or {@code null} for client-credentials tokens
     */
    public static TokenCacheKey of(String client, String subjectToken, String audience, Collection<String> scopes) {
        return new TokenCacheKey(client, subjectToken == null ? "" : sha256(subjectToken), audience,
                scopes == null ? List.of() : List.copyOf(scopes));
    }

    /**
     * Whether the key belongs to a user's token rather than a client-credentials one.
     */
    public boolean hasSubject() {
        return !subjectTokenHash.isEmpty();
    }

    /**
     * Doesn't print the subject hash, so log lines can't be used to correlate a user's requests.
     */
    @Override
    public String toString() {
        return "TokenCacheKey[client=" + client + ", subject=" + (hasSubject() ? "***" : "none") + ", audience="
                + audience + ", scopes=" + scopes + "]";
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // Every Java platform is required to support SHA-256
            throw new IllegalStateException(e);
        }
    }
}