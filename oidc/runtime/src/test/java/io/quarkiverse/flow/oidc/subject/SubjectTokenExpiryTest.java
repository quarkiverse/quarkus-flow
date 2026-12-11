package io.quarkiverse.flow.oidc.subject;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SubjectTokenExpiryTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    @Test
    @DisplayName("jwt_past_its_exp_is_expired")
    void jwt_past_its_exp_is_expired() {
        assertThat(SubjectTokenExpiry.expiredAt(jwt("{\"exp\":" + NOW.minusSeconds(1).getEpochSecond() + "}"), NOW))
                .contains(NOW.minusSeconds(1));
        assertThat(SubjectTokenExpiry.expiredAt(jwt("{\"exp\":" + NOW.getEpochSecond() + "}"), NOW)).contains(NOW);
    }

    @Test
    @DisplayName("jwt_before_its_exp_is_not_expired")
    void jwt_before_its_exp_is_not_expired() {
        assertThat(SubjectTokenExpiry.expiredAt(jwt("{\"exp\":" + NOW.plusSeconds(1).getEpochSecond() + "}"), NOW))
                .isEmpty();
    }

    @Test
    @DisplayName("tokens_without_a_readable_exp_have_no_known_expiry")
    void tokens_without_a_readable_exp_have_no_known_expiry() {
        assertThat(SubjectTokenExpiry.expiresAt(null)).isEmpty();
        assertThat(SubjectTokenExpiry.expiresAt("opaque-token")).isEmpty();
        assertThat(SubjectTokenExpiry.expiresAt("a.b")).isEmpty();
        assertThat(SubjectTokenExpiry.expiresAt("a.!!not-base64!!.c")).isEmpty();
        assertThat(SubjectTokenExpiry.expiresAt(jwt("not json"))).isEmpty();
        assertThat(SubjectTokenExpiry.expiresAt(jwt("{\"sub\":\"alice\"}"))).isEmpty();
        assertThat(SubjectTokenExpiry.expiresAt(jwt("{\"exp\":\"soon\"}"))).isEmpty();
    }

    private static String jwt(String payload) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8)) + "."
                + encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + ".signature";
    }
}
