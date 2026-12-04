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
 * The client credentials, subject and actor tokens are kept only as SHA-256 hashes, never in plaintext.
 * Client-credentials tokens have no subject or actor, so their hashes are empty and one token is shared by every caller
 * of the same client, audience and scopes.
 * <p>
 * The recommended way to create instances is via {@link #builder(String)}, which accepts plaintext credentials and
 * tokens and automatically hashes them. The record's canonical constructor is intended for cases where values are
 * already hashed.
 *
 * @param client the OIDC client identity: the resolved Quarkus OIDC client name, or the endpoint key of a client
 *        registered at runtime
 * @param clientCredentialsHash SHA-256 hex of the credentials of a client registered at runtime, or empty for a named
 *        client, so two policies sharing a client id but not its secret don't share tokens
 * @param subjectTokenHash SHA-256 hex of the subject token, or empty when there is no subject
 * @param subjectTokenType the subject token type, or empty
 * @param actorTokenHash SHA-256 hex of the actor token, or empty when there is no actor
 * @param actorTokenType the actor token type, or empty
 * @param audience the requested audience (sorted and comma-separated if multiple), or empty
 * @param scopes the requested scopes, sorted
 */
public record TokenCacheKey(
        String client,
        String clientCredentialsHash,
        String subjectTokenHash,
        String subjectTokenType,
        String actorTokenHash,
        String actorTokenType,
        String audience,
        List<String> scopes) {

    public TokenCacheKey {
        Objects.requireNonNull(client, "'client' must not be null");
        clientCredentialsHash = clientCredentialsHash == null ? "" : clientCredentialsHash;
        subjectTokenHash = subjectTokenHash == null ? "" : subjectTokenHash;
        subjectTokenType = subjectTokenType == null ? "" : subjectTokenType;
        actorTokenHash = actorTokenHash == null ? "" : actorTokenHash;
        actorTokenType = actorTokenType == null ? "" : actorTokenType;
        audience = audience == null ? "" : audience;
        scopes = scopes == null ? List.of() : scopes.stream().sorted().toList();
    }

    /**
     * Creates a new builder for constructing a {@link TokenCacheKey} with plaintext inputs.
     *
     * @param client the required OIDC client identity
     * @return a new builder
     */
    public static Builder builder(String client) {
        return new Builder(client);
    }

    /**
     * Whether the key belongs to a user's token rather than a client-credentials one.
     */
    public boolean hasSubject() {
        return !subjectTokenHash.isEmpty();
    }

    /**
     * Whether the key has an actor token.
     */
    public boolean hasActor() {
        return !actorTokenHash.isEmpty();
    }

    /**
     * Doesn't print the client credentials, subject or actor hash, so log lines can't be used to correlate a user's
     * requests or to guess a client secret.
     */
    @Override
    public String toString() {
        return "TokenCacheKey[client=" + client + ", subject=" + (hasSubject() ? "***" : "none")
                + (subjectTokenType.isEmpty() ? "" : "(" + subjectTokenType + ")")
                + ", actor=" + (hasActor() ? "***" : "none")
                + (actorTokenType.isEmpty() ? "" : "(" + actorTokenType + ")")
                + ", audience=" + audience + ", scopes=" + scopes + "]";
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

    /**
     * Builder for {@link TokenCacheKey} instances.
     * Automatically computes SHA-256 hashes for credentials and tokens, and normalizes audiences and scopes.
     */
    public static final class Builder {

        private final String client;
        private String clientCredentials;
        private String subjectToken;
        private String subjectTokenType;
        private String actorToken;
        private String actorTokenType;
        private String audience;
        private Collection<String> audiences;
        private Collection<String> scopes;

        private Builder(String client) {
            this.client = Objects.requireNonNull(client, "'client' must not be null");
        }

        /**
         * Sets the plaintext client credentials (secret / auth config), which will be hashed on build.
         *
         * @param clientCredentials the client credentials, or {@code null}
         * @return this builder
         */
        public Builder clientCredentials(String clientCredentials) {
            this.clientCredentials = clientCredentials;
            return this;
        }

        /**
         * Sets the subject token and its token type. If {@code token} is null or empty, both token and type are ignored.
         *
         * @param token the subject token plaintext, or {@code null}
         * @param type the subject token type (e.g. {@code urn:ietf:params:oauth:token-type:access_token}), or {@code null}
         * @return this builder
         */
        public Builder subject(String token, String type) {
            if (token != null && !token.isEmpty()) {
                this.subjectToken = token;
                this.subjectTokenType = type;
            } else {
                this.subjectToken = null;
                this.subjectTokenType = null;
            }
            return this;
        }

        /**
         * Sets the subject token without an explicit type.
         *
         * @param token the subject token plaintext, or {@code null}
         * @return this builder
         */
        public Builder subject(String token) {
            return subject(token, null);
        }

        /**
         * Sets the actor token and its token type. If {@code token} is null or empty, both token and type are ignored.
         *
         * @param token the actor token plaintext, or {@code null}
         * @param type the actor token type (e.g. {@code urn:ietf:params:oauth:token-type:jwt}), or {@code null}
         * @return this builder
         */
        public Builder actor(String token, String type) {
            if (token != null && !token.isEmpty()) {
                this.actorToken = token;
                this.actorTokenType = type;
            } else {
                this.actorToken = null;
                this.actorTokenType = null;
            }
            return this;
        }

        /**
         * Sets a single audience string.
         *
         * @param audience the audience, or {@code null}
         * @return this builder
         */
        public Builder audience(String audience) {
            this.audience = audience;
            this.audiences = null;
            return this;
        }

        /**
         * Sets a collection of audiences, which will be sorted and joined with commas.
         *
         * @param audiences the audiences collection, or {@code null}
         * @return this builder
         */
        public Builder audiences(Collection<String> audiences) {
            this.audiences = audiences;
            this.audience = null;
            return this;
        }

        /**
         * Sets the requested scopes.
         *
         * @param scopes the scopes collection, or {@code null}
         * @return this builder
         */
        public Builder scopes(Collection<String> scopes) {
            this.scopes = scopes;
            return this;
        }

        /**
         * Builds the {@link TokenCacheKey}.
         *
         * @return the constructed cache key
         */
        public TokenCacheKey build() {
            String resolvedAudience = this.audience;
            if (this.audiences != null && !this.audiences.isEmpty()) {
                resolvedAudience = String.join(",", this.audiences.stream()
                        .filter(Objects::nonNull)
                        .filter(s -> !s.isEmpty())
                        .sorted()
                        .toList());
            }
            return new TokenCacheKey(
                    client,
                    clientCredentials == null || clientCredentials.isEmpty() ? "" : sha256(clientCredentials),
                    subjectToken == null || subjectToken.isEmpty() ? "" : sha256(subjectToken),
                    subjectTokenType == null ? "" : subjectTokenType,
                    actorToken == null || actorToken.isEmpty() ? "" : sha256(actorToken),
                    actorTokenType == null ? "" : actorTokenType,
                    resolvedAudience == null ? "" : resolvedAudience,
                    scopes == null ? List.of() : List.copyOf(scopes));
        }
    }
}
