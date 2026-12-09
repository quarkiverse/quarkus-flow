package io.quarkiverse.flow.oidc.subject;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import io.vertx.core.json.JsonObject;

/**
 * Reads the {@code exp} claim of a token, to tell an expired subject token apart before sending it, or to learn when a
 * refresh token expires when the server didn't say.
 * <p>
 * Only for diagnosis: the signature is not checked, and opaque tokens, or JWTs without {@code exp}, have no known expiry.
 * Never logs: the token, or parts of it, must not end up in logs.
 */
public final class SubjectTokenExpiry {

    private SubjectTokenExpiry() {
    }

    /**
     * @param token the subject token
     * @param now the current time
     * @return when the token expired, if it is a JWT whose {@code exp} is not after {@code now}
     */
    public static Optional<Instant> expiredAt(String token, Instant now) {
        return expiresAt(token).filter(exp -> !exp.isAfter(now));
    }

    /**
     * @param token a token
     * @return the {@code exp} claim of a JWT, or empty for anything else
     */
    public static Optional<Instant> expiresAt(String token) {
        if (token == null) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3 || parts[1].isEmpty()) {
            return Optional.empty();
        }
        try {
            JsonObject claims = new JsonObject(new String(Base64.getUrlDecoder().decode(parts[1]),
                    StandardCharsets.UTF_8));
            return claims.getValue("exp") instanceof Number exp
                    ? Optional.of(Instant.ofEpochSecond(exp.longValue()))
                    : Optional.empty();
        } catch (RuntimeException e) {
            // Not a JWT (bad Base64 or JSON): no known expiry
            return Optional.empty();
        }
    }
}
