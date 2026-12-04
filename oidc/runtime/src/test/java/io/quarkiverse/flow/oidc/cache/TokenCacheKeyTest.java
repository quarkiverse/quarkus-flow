package io.quarkiverse.flow.oidc.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TokenCacheKeyTest {

    private static final String SUBJECT = "eyJhbGciOiJSUzI1NiJ9.subject.signature";
    private static final String ACTOR = "eyJhbGciOiJSUzI1NiJ9.actor.signature";

    @Test
    @DisplayName("subject_token_is_stored_only_as_its_sha256_hash")
    void subject_token_is_stored_only_as_its_sha256_hash() {
        TokenCacheKey key = TokenCacheKey.builder("client").subject(SUBJECT).audience("aud").build();

        assertThat(key.subjectTokenHash())
                .hasSize(64)
                .isEqualTo(TokenCacheKey.sha256(SUBJECT))
                .doesNotContain(SUBJECT);
        assertThat(key.hasSubject()).isTrue();
        assertThat(key.hasActor()).isFalse();
    }

    @Test
    @DisplayName("actor_token_is_stored_only_as_its_sha256_hash")
    void actor_token_is_stored_only_as_its_sha256_hash() {
        TokenCacheKey key = TokenCacheKey.builder("client")
                .subject(SUBJECT, "urn:sub:type")
                .actor(ACTOR, "urn:act:type")
                .audience("aud")
                .build();

        assertThat(key.actorTokenHash())
                .hasSize(64)
                .isEqualTo(TokenCacheKey.sha256(ACTOR))
                .doesNotContain(ACTOR);
        assertThat(key.hasActor()).isTrue();
        assertThat(key.subjectTokenType()).isEqualTo("urn:sub:type");
        assertThat(key.actorTokenType()).isEqualTo("urn:act:type");
    }

    @Test
    @DisplayName("same_subject_client_audience_and_scopes_give_equal_keys")
    void same_subject_client_audience_and_scopes_give_equal_keys() {
        assertThat(TokenCacheKey.builder("client").subject(SUBJECT).audience("aud").scopes(List.of("read", "write")).build())
                .isEqualTo(TokenCacheKey.builder("client").subject(SUBJECT).audience("aud").scopes(List.of("write", "read"))
                        .build());
    }

    @Test
    @DisplayName("different_subjects_clients_or_audiences_give_different_keys")
    void different_subjects_clients_or_audiences_give_different_keys() {
        TokenCacheKey key = TokenCacheKey.builder("client").subject(SUBJECT).audience("aud").build();

        assertThat(key)
                .isNotEqualTo(TokenCacheKey.builder("client").subject(SUBJECT + "x").audience("aud").build())
                .isNotEqualTo(TokenCacheKey.builder("other").subject(SUBJECT).audience("aud").build())
                .isNotEqualTo(TokenCacheKey.builder("client").subject(SUBJECT).audience("other").build())
                .isNotEqualTo(TokenCacheKey.builder("client").subject(SUBJECT).audience("aud").scopes(List.of("read")).build());
    }

    @Test
    @DisplayName("different_token_types_or_actors_give_different_keys")
    void different_token_types_or_actors_give_different_keys() {
        TokenCacheKey key = TokenCacheKey.builder("client")
                .subject(SUBJECT, "urn:type:a")
                .actor(ACTOR, "urn:actor:a")
                .audience("aud")
                .build();

        assertThat(key)
                .isNotEqualTo(TokenCacheKey.builder("client")
                        .subject(SUBJECT, "urn:type:b")
                        .actor(ACTOR, "urn:actor:a")
                        .audience("aud")
                        .build())
                .isNotEqualTo(TokenCacheKey.builder("client")
                        .subject(SUBJECT, "urn:type:a")
                        .actor(ACTOR + "x", "urn:actor:a")
                        .audience("aud")
                        .build())
                .isNotEqualTo(TokenCacheKey.builder("client")
                        .subject(SUBJECT, "urn:type:a")
                        .actor(ACTOR, "urn:actor:b")
                        .audience("aud")
                        .build())
                .isNotEqualTo(TokenCacheKey.builder("client")
                        .subject(SUBJECT, "urn:type:a")
                        .audience("aud")
                        .build());
    }

    @Test
    @DisplayName("client_credentials_key_has_no_subject")
    void client_credentials_key_has_no_subject() {
        TokenCacheKey key = TokenCacheKey.builder("client").build();

        assertThat(key.hasSubject()).isFalse();
        assertThat(key.hasActor()).isFalse();
        assertThat(key.subjectTokenHash()).isEmpty();
        assertThat(key.subjectTokenType()).isEmpty();
        assertThat(key.actorTokenHash()).isEmpty();
        assertThat(key.actorTokenType()).isEmpty();
        assertThat(key.audience()).isEmpty();
        assertThat(key.scopes()).isEmpty();
        assertThat(key.clientCredentialsHash()).isEmpty();
    }

    @Test
    @DisplayName("client_credentials_are_stored_only_as_their_sha256_hash_and_never_printed")
    void client_credentials_are_stored_only_as_their_sha256_hash_and_never_printed() {
        TokenCacheKey key = TokenCacheKey.builder("client").clientCredentials("s3cret").audience("aud").build();

        assertThat(key.clientCredentialsHash())
                .hasSize(64)
                .isEqualTo(TokenCacheKey.sha256("s3cret"));
        assertThat(key.toString())
                .doesNotContain("s3cret")
                .doesNotContain(key.clientCredentialsHash());
    }

    @Test
    @DisplayName("different_client_credentials_give_different_keys")
    void different_client_credentials_give_different_keys() {
        TokenCacheKey key = TokenCacheKey.builder("client").clientCredentials("secret-a").audience("aud").build();

        assertThat(key)
                .isEqualTo(TokenCacheKey.builder("client").clientCredentials("secret-a").audience("aud").build())
                .isNotEqualTo(TokenCacheKey.builder("client").clientCredentials("secret-b").audience("aud").build())
                .isNotEqualTo(TokenCacheKey.builder("client").audience("aud").build());
    }

    @Test
    @DisplayName("audiences_collection_is_sorted_and_joined")
    void audiences_collection_is_sorted_and_joined() {
        TokenCacheKey key1 = TokenCacheKey.builder("client")
                .audiences(List.of("aud-b", "aud-a"))
                .build();
        TokenCacheKey key2 = TokenCacheKey.builder("client")
                .audiences(List.of("aud-a", "aud-b"))
                .build();

        assertThat(key1.audience()).isEqualTo("aud-a,aud-b");
        assertThat(key1).isEqualTo(key2);
    }

    @Test
    @DisplayName("null_client_throws_null_pointer_exception")
    void null_client_throws_null_pointer_exception() {
        assertThatNullPointerException()
                .isThrownBy(() -> TokenCacheKey.builder(null))
                .withMessage("'client' must not be null");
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
