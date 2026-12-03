package io.quarkiverse.flow.oidc.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TokenCacheKeyTest {

    private static final String SUBJECT = "eyJhbGciOiJSUzI1NiJ9.subject.signature";

    @Test
    @DisplayName("subject_token_is_stored_only_as_its_sha256_hash")
    void subject_token_is_stored_only_as_its_sha256_hash() {
        TokenCacheKey key = TokenCacheKey.of("client", SUBJECT, "aud", List.of());

        assertThat(key.subjectTokenHash())
                .hasSize(64)
                .isEqualTo(TokenCacheKey.sha256(SUBJECT))
                .doesNotContain(SUBJECT);
        assertThat(key.hasSubject()).isTrue();
    }

    @Test
    @DisplayName("same_subject_client_audience_and_scopes_give_equal_keys")
    void same_subject_client_audience_and_scopes_give_equal_keys() {
        assertThat(TokenCacheKey.of("client", SUBJECT, "aud", List.of("read", "write")))
                .isEqualTo(TokenCacheKey.of("client", SUBJECT, "aud", List.of("write", "read")));
    }

    @Test
    @DisplayName("different_subjects_clients_or_audiences_give_different_keys")
    void different_subjects_clients_or_audiences_give_different_keys() {
        TokenCacheKey key = TokenCacheKey.of("client", SUBJECT, "aud", List.of());

        assertThat(key)
                .isNotEqualTo(TokenCacheKey.of("client", SUBJECT + "x", "aud", List.of()))
                .isNotEqualTo(TokenCacheKey.of("other", SUBJECT, "aud", List.of()))
                .isNotEqualTo(TokenCacheKey.of("client", SUBJECT, "other", List.of()))
                .isNotEqualTo(TokenCacheKey.of("client", SUBJECT, "aud", List.of("read")));
    }

    @Test
    @DisplayName("client_credentials_key_has_no_subject")
    void client_credentials_key_has_no_subject() {
        TokenCacheKey key = TokenCacheKey.of("client", null, null, null);

        assertThat(key.hasSubject()).isFalse();
        assertThat(key.subjectTokenHash()).isEmpty();
        assertThat(key.audience()).isEmpty();
        assertThat(key.scopes()).isEmpty();
    }

    @Test
    @DisplayName("cached_token_expires_within_the_window_only_near_its_expiry")
    void cached_token_expires_within_the_window_only_near_its_expiry() {
        Instant now = Instant.parse("2026-12-02T10:00:00Z");
        CachedToken token = new CachedToken("t", now.plusSeconds(60), now);

        assertThat(token.expiresWithin(Duration.ofSeconds(30), now)).isFalse();
        assertThat(token.expiresWithin(Duration.ofSeconds(60), now)).isTrue();
        assertThat(token.expiresWithin(Duration.ofSeconds(30), now.plusSeconds(31))).isTrue();
    }

    @Test
    @DisplayName("cached_token_without_expiry_always_counts_as_expiring")
    void cached_token_without_expiry_always_counts_as_expiring() {
        CachedToken token = new CachedToken("t", null, Instant.EPOCH);

        assertThat(token.hasExpiry()).isFalse();
        assertThat(token.expiresWithin(Duration.ZERO, Instant.EPOCH)).isTrue();
    }
}
