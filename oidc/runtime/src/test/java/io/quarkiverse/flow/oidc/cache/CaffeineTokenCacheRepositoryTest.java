package io.quarkiverse.flow.oidc.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.cache.Cache;
import io.quarkus.cache.runtime.caffeine.CaffeineCacheImpl;
import io.quarkus.cache.runtime.caffeine.CaffeineCacheInfo;
import io.quarkus.cache.runtime.noop.NoOpCache;

class CaffeineTokenCacheRepositoryTest {

    private static final Duration WINDOW = Duration.ofSeconds(30);
    private static final TokenCacheKey KEY = TokenCacheKey.builder("client").subject("subject-a").audience("aud").build();
    private static final TokenCacheKey OTHER_KEY = TokenCacheKey.builder("client").subject("subject-b").audience("aud")
            .build();

    private MutableClock clock;
    private Cache cache;
    private CaffeineTokenCacheRepository repository;
    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-02T10:00:00Z"));
        cache = TestTokenCaches.caffeine();
        repository = new CaffeineTokenCacheRepository(WINDOW, clock, cache);
        executor = Executors.newFixedThreadPool(8);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    @DisplayName("cached_token_is_reused_without_a_new_acquisition")
    void cached_token_is_reused_without_a_new_acquisition() {
        CountingAcquirer acquirer = new CountingAcquirer(() -> token("t1", 300));

        CachedToken first = repository.getOrAcquire(KEY, "i1", acquirer).join();
        CachedToken second = repository.getOrAcquire(KEY, "i2", acquirer).join();

        assertThat(second).isSameAs(first);
        assertThat(acquirer.calls()).isEqualTo(1);
        assertThat(repository.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("concurrent_callers_for_the_same_key_share_one_acquisition")
    void concurrent_callers_for_the_same_key_share_one_acquisition() throws Exception {
        CompletableFuture<CachedToken> pending = new CompletableFuture<>();
        CountingAcquirer acquirer = new CountingAcquirer(() -> pending);
        CountDownLatch start = new CountDownLatch(1);

        List<Future<CompletableFuture<CachedToken>>> calls = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            String instanceId = "i" + i;
            calls.add(executor.submit(() -> {
                start.await();
                return repository.getOrAcquire(KEY, instanceId, acquirer);
            }));
        }
        start.countDown();
        List<CompletableFuture<CachedToken>> results = new ArrayList<>();
        for (Future<CompletableFuture<CachedToken>> call : calls) {
            results.add(call.get(5, TimeUnit.SECONDS));
        }
        CachedToken token = token("t1", 300).join();
        pending.complete(token);

        assertThat(acquirer.calls()).isEqualTo(1);
        assertThat(results).allSatisfy(result -> assertThat(result.join()).isSameAs(token));
    }

    @Test
    @DisplayName("different_keys_get_their_own_tokens")
    void different_keys_get_their_own_tokens() {
        CachedToken a = repository.getOrAcquire(KEY, "i1", () -> token("a", 300)).join();
        CachedToken b = repository.getOrAcquire(OTHER_KEY, "i1", () -> token("b", 300)).join();

        assertThat(a.accessToken()).isEqualTo("a");
        assertThat(b.accessToken()).isEqualTo("b");
        assertThat(repository.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("token_in_the_refresh_window_is_acquired_again")
    void token_in_the_refresh_window_is_acquired_again() {
        AtomicInteger counter = new AtomicInteger();
        CountingAcquirer acquirer = new CountingAcquirer(() -> token("t" + counter.incrementAndGet(), 60));

        repository.getOrAcquire(KEY, "i1", acquirer).join();
        clock.advance(Duration.ofSeconds(29)); // 31s left, outside the 30s window
        CachedToken stillCached = repository.getOrAcquire(KEY, "i1", acquirer).join();
        clock.advance(Duration.ofSeconds(2)); // 29s left, inside the window
        CachedToken renewed = repository.getOrAcquire(KEY, "i1", acquirer).join();

        assertThat(stillCached.accessToken()).isEqualTo("t1");
        assertThat(renewed.accessToken()).isEqualTo("t2");
        assertThat(acquirer.calls()).isEqualTo(2);
    }

    @Test
    @DisplayName("token_without_expiry_is_returned_but_not_cached")
    void token_without_expiry_is_returned_but_not_cached() {
        CountingAcquirer acquirer = new CountingAcquirer(
                () -> CompletableFuture.completedFuture(new CachedToken("no-expiry", null, clock.instant())));

        CachedToken first = repository.getOrAcquire(KEY, "i1", acquirer).join();
        repository.getOrAcquire(KEY, "i1", acquirer).join();

        assertThat(first.accessToken()).isEqualTo("no-expiry");
        assertThat(acquirer.calls()).isEqualTo(2);
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("failed_acquisition_reaches_every_waiter_and_the_next_call_retries")
    void failed_acquisition_reaches_every_waiter_and_the_next_call_retries() {
        CompletableFuture<CachedToken> pending = new CompletableFuture<>();
        CountingAcquirer failing = new CountingAcquirer(() -> pending);

        CompletableFuture<CachedToken> first = repository.getOrAcquire(KEY, "i1", failing);
        CompletableFuture<CachedToken> second = repository.getOrAcquire(KEY, "i2", failing);
        pending.completeExceptionally(new IllegalStateException("token endpoint down"));

        assertThatThrownBy(first::join).hasRootCauseMessage("token endpoint down");
        assertThatThrownBy(second::join).hasRootCauseMessage("token endpoint down");
        assertThat(failing.calls()).isEqualTo(1);
        assertThat(repository.size()).isZero();

        CachedToken retried = repository.getOrAcquire(KEY, "i1", () -> token("t2", 300)).join();
        assertThat(retried.accessToken()).isEqualTo("t2");
    }

    @Test
    @DisplayName("acquirer_that_throws_is_a_failed_acquisition")
    void acquirer_that_throws_is_a_failed_acquisition() {
        CompletableFuture<CachedToken> result = repository.getOrAcquire(KEY, "i1", () -> {
            throw new IllegalArgumentException("bad client config");
        });

        assertThatThrownBy(result::join)
                .isInstanceOf(CompletionException.class)
                .hasRootCauseMessage("bad client config");
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("token_is_evicted_when_its_last_linked_instance_is_unlinked")
    void token_is_evicted_when_its_last_linked_instance_is_unlinked() {
        repository.getOrAcquire(KEY, "i1", () -> token("t1", 300)).join();
        repository.getOrAcquire(KEY, "i2", () -> token("unused", 300)).join();

        assertThat(repository.unlinkInstance("i1")).isZero();
        assertThat(repository.size()).isEqualTo(1);

        assertThat(repository.unlinkInstance("i2")).isEqualTo(1);
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("unlinking_again_releases_a_token_linked_while_the_instance_was_being_unlinked")
    void unlinking_again_releases_a_token_linked_while_the_instance_was_being_unlinked() throws Exception {
        // A cancelled instance can still acquire from a running task; the provider unlinks it again afterwards. That
        // second unlink must find every link, however the acquisition and the first unlink interleaved. The token is
        // already stored by another instance, so no acquisition is pending
        for (int i = 0; i < 5_000; i++) {
            String instance = "i" + i;
            String other = "other" + i;
            TokenCacheKey first = TokenCacheKey.builder("client").subject("first-" + i).build();
            TokenCacheKey second = TokenCacheKey.builder("client").subject("second-" + i).build();
            repository.getOrAcquire(first, instance, () -> token("a", 300)).join();
            repository.getOrAcquire(second, other, () -> token("b", 300)).join();
            CountDownLatch start = new CountDownLatch(1);
            Future<?> acquisition = executor.submit(() -> {
                start.await();
                return repository.getOrAcquire(second, instance, () -> token("unused", 300)).join();
            });
            Future<?> unlink = executor.submit(() -> {
                start.await();
                return repository.unlinkInstance(instance);
            });
            start.countDown();
            acquisition.get(5, TimeUnit.SECONDS);
            unlink.get(5, TimeUnit.SECONDS);

            repository.unlinkInstance(instance);
            repository.unlinkInstance(other);

            assertThat(repository.size()).as("tokens left after round %d", i).isZero();
        }
    }

    @Test
    @DisplayName("unlinking_an_instance_keeps_tokens_of_other_instances")
    void unlinking_an_instance_keeps_tokens_of_other_instances() {
        repository.getOrAcquire(KEY, "i1", () -> token("a", 300)).join();
        repository.getOrAcquire(OTHER_KEY, "i2", () -> token("b", 300)).join();

        repository.unlinkInstance("i1");

        assertThat(repository.size()).isEqualTo(1);
        CountingAcquirer acquirer = new CountingAcquirer(() -> token("unused", 300));
        assertThat(repository.getOrAcquire(OTHER_KEY, "i2", acquirer).join().accessToken()).isEqualTo("b");
        assertThat(acquirer.calls()).isZero();
    }

    @Test
    @DisplayName("unlinking_an_unknown_instance_does_nothing")
    void unlinking_an_unknown_instance_does_nothing() {
        repository.getOrAcquire(KEY, "i1", () -> token("t1", 300)).join();

        assertThat(repository.unlinkInstance("unknown")).isZero();

        assertThat(repository.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("renewed_token_keeps_the_links_of_the_token_it_replaces")
    void renewed_token_keeps_the_links_of_the_token_it_replaces() {
        repository.getOrAcquire(KEY, "i1", () -> token("t1", 60)).join();
        clock.advance(Duration.ofSeconds(40)); // inside the window
        repository.getOrAcquire(KEY, "i2", () -> token("t2", 300)).join();

        repository.unlinkInstance("i2");
        assertThat(repository.size()).as("i1 still uses the renewed token").isEqualTo(1);

        repository.unlinkInstance("i1");
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("token_expired_by_the_cache_keeps_its_links_for_the_renewed_token")
    void token_expired_by_the_cache_keeps_its_links_for_the_renewed_token() {
        repository.getOrAcquire(KEY, "i1", () -> token("t1", 300)).join();
        cache.invalidate(KEY).await().indefinitely(); // as Caffeine does when the token expires
        repository.getOrAcquire(KEY, "i2", () -> token("t2", 300)).join();

        repository.unlinkInstance("i2");
        assertThat(repository.size()).as("i1 still uses the renewed token").isEqualTo(1);

        repository.unlinkInstance("i1");
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("token_evicted_by_the_monitor_keeps_its_links_for_the_renewed_token")
    void token_evicted_by_the_monitor_keeps_its_links_for_the_renewed_token() {
        repository.getOrAcquire(KEY, "i1", () -> token("t1", 60)).join();
        clock.advance(Duration.ofSeconds(40)); // inside the window
        assertThat(repository.evictNearingExpiry(WINDOW)).isEqualTo(1);
        repository.getOrAcquire(KEY, "i2", () -> token("t2", 300)).join();

        repository.unlinkInstance("i2");
        assertThat(repository.size()).as("i1 still uses the renewed token").isEqualTo(1);

        repository.unlinkInstance("i1");
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("token_already_expired_when_acquired_is_returned_but_not_cached")
    void token_already_expired_when_acquired_is_returned_but_not_cached() {
        CountingAcquirer acquirer = new CountingAcquirer(() -> token("expired", -1));

        CachedToken first = repository.getOrAcquire(KEY, "i1", acquirer).join();
        repository.getOrAcquire(KEY, "i1", acquirer).join();

        assertThat(first.accessToken()).isEqualTo("expired");
        assertThat(acquirer.calls()).isEqualTo(2);
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("without_the_caffeine_backend_tokens_are_not_stored_but_acquisitions_are_shared")
    void without_the_caffeine_backend_tokens_are_not_stored_but_acquisitions_are_shared() {
        CaffeineTokenCacheRepository uncached = new CaffeineTokenCacheRepository(WINDOW, clock, new NoOpCache());
        CompletableFuture<CachedToken> pending = new CompletableFuture<>();
        CountingAcquirer acquirer = new CountingAcquirer(() -> pending);

        CompletableFuture<CachedToken> first = uncached.getOrAcquire(KEY, "i1", acquirer);
        CompletableFuture<CachedToken> second = uncached.getOrAcquire(KEY, "i2", acquirer);
        pending.complete(token("t1", 300).join());

        assertThat(second.join()).isSameAs(first.join());
        assertThat(acquirer.calls()).isEqualTo(1);
        assertThat(uncached.size()).isZero();
        assertThat(uncached.unlinkInstance("i1")).isZero();
        assertThat(uncached.evictNearingExpiry(WINDOW)).isZero();
    }

    @Test
    @DisplayName("without_per_item_expiration_tokens_are_still_cached")
    void without_per_item_expiration_tokens_are_still_cached() {
        CaffeineCacheInfo info = new CaffeineCacheInfo();
        info.name = CaffeineTokenCacheRepository.CACHE_NAME;
        CaffeineTokenCacheRepository fixedExpiry = new CaffeineTokenCacheRepository(WINDOW, clock,
                new CaffeineCacheImpl(info, false));
        CountingAcquirer acquirer = new CountingAcquirer(() -> token("t1", 300));

        CachedToken first = fixedExpiry.getOrAcquire(KEY, "i1", acquirer).join();
        CachedToken second = fixedExpiry.getOrAcquire(KEY, "i2", acquirer).join();

        assertThat(second).isSameAs(first);
        assertThat(acquirer.calls()).isEqualTo(1);
        assertThat(fixedExpiry.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("renewable_token_is_handed_to_the_acquirer_once_it_enters_the_refresh_window")
    void renewable_token_is_handed_to_the_acquirer_once_it_enters_the_refresh_window() {
        CachedToken renewable = renewable("t1", 60, 1800);
        repository.getOrAcquire(KEY, "i1", previous -> CompletableFuture.completedFuture(renewable)).join();
        clock.advance(Duration.ofSeconds(90)); // the access token expired, the refresh token didn't

        List<CachedToken> handed = new ArrayList<>();
        CachedToken renewed = repository.getOrAcquire(KEY, "i1", previous -> {
            handed.add(previous);
            return CompletableFuture.completedFuture(renewable("t2", 60, 1800));
        }).join();

        assertThat(handed).containsExactly(renewable);
        assertThat(renewed.accessToken()).isEqualTo("t2");
    }

    @Test
    @DisplayName("renewable_token_survives_a_failed_renewal")
    void renewable_token_survives_a_failed_renewal() {
        CachedToken renewable = renewable("t1", 60, 1800);
        repository.getOrAcquire(KEY, "i1", previous -> CompletableFuture.completedFuture(renewable)).join();
        clock.advance(Duration.ofSeconds(90));

        CompletableFuture<CachedToken> failed = repository.getOrAcquire(KEY, "i1",
                previous -> CompletableFuture.failedFuture(new IllegalStateException("IdP down")));
        assertThatThrownBy(failed::join).hasRootCauseMessage("IdP down");

        List<CachedToken> handed = new ArrayList<>();
        repository.getOrAcquire(KEY, "i1", previous -> {
            handed.add(previous);
            return CompletableFuture.completedFuture(renewable("t2", 60, 1800));
        }).join();
        assertThat(handed).as("the next call can still renew it").containsExactly(renewable);
    }

    @Test
    @DisplayName("monitor_keeps_a_renewable_token_until_its_refresh_token_nears_expiry")
    void monitor_keeps_a_renewable_token_until_its_refresh_token_nears_expiry() {
        repository.getOrAcquire(KEY, "i1", previous -> CompletableFuture.completedFuture(renewable("t1", 60, 300)))
                .join();
        repository.getOrAcquire(OTHER_KEY, "i1",
                previous -> CompletableFuture.completedFuture(new CachedToken("no-refresh", null, clock.instant(),
                        "rt", null)))
                .join();
        clock.advance(Duration.ofSeconds(90));

        assertThat(repository.evictNearingExpiry(WINDOW)).as("access token expired, refresh token valid").isZero();
        assertThat(repository.size()).isEqualTo(1);

        clock.advance(Duration.ofSeconds(200)); // 10s left on the refresh token, inside the window
        assertThat(repository.evictNearingExpiry(WINDOW)).isEqualTo(1);
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("renewable_token_without_a_known_refresh_expiry_stays_until_its_instances_end")
    void renewable_token_without_a_known_refresh_expiry_stays_until_its_instances_end() {
        Instant now = clock.instant();
        repository.getOrAcquire(KEY, "i1", previous -> CompletableFuture.completedFuture(
                new CachedToken("t1", now.plusSeconds(60), now, "rt", null))).join();
        clock.advance(Duration.ofHours(2));

        assertThat(repository.evictNearingExpiry(WINDOW)).isZero();
        assertThat(repository.unlinkInstance("i1")).isEqualTo(1);
    }

    @Test
    @DisplayName("token_acquired_after_its_last_instance_ended_is_handed_over_but_not_kept")
    void token_acquired_after_its_last_instance_ended_is_handed_over_but_not_kept() {
        CompletableFuture<CachedToken> pending = new CompletableFuture<>();
        CompletableFuture<CachedToken> result = repository.getOrAcquire(KEY, "i1", () -> pending);

        repository.unlinkInstance("i1");
        pending.complete(token("t1", 300).join());

        assertThat(result.join().accessToken()).isEqualTo("t1");
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("token_acquired_while_another_instance_joined_is_kept_for_it")
    void token_acquired_while_another_instance_joined_is_kept_for_it() {
        CompletableFuture<CachedToken> pending = new CompletableFuture<>();
        CompletableFuture<CachedToken> first = repository.getOrAcquire(KEY, "i1", () -> pending);
        CompletableFuture<CachedToken> second = repository.getOrAcquire(KEY, "i2", () -> token("unused", 300));

        repository.unlinkInstance("i1");
        pending.complete(token("t1", 300).join());

        assertThat(first.join().accessToken()).isEqualTo("t1");
        assertThat(second.join().accessToken()).isEqualTo("t1");
        assertThat(repository.size()).isEqualTo(1);
        assertThat(repository.unlinkInstance("i2")).isEqualTo(1);
    }

    @Test
    @DisplayName("renewed_token_is_dropped_with_the_token_it_replaces_when_its_last_instance_ended")
    void renewed_token_is_dropped_with_the_token_it_replaces_when_its_last_instance_ended() {
        repository.getOrAcquire(KEY, "i1", () -> CompletableFuture.completedFuture(renewable("t1", 20, 600))).join();
        CompletableFuture<CachedToken> pending = new CompletableFuture<>();
        CompletableFuture<CachedToken> renewal = repository.getOrAcquire(KEY, "i1", previous -> pending);

        repository.unlinkInstance("i1");
        pending.complete(renewable("t2", 300, 600));

        assertThat(renewal.join().accessToken()).isEqualTo("t2");
        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("unlinking_during_an_acquisition_leaves_no_token")
    void unlinking_during_an_acquisition_leaves_no_token() throws Exception {
        // The instance's own acquisition may still be pending when its last link goes
        for (int i = 0; i < 5_000; i++) {
            String instance = "i" + i;
            TokenCacheKey key = TokenCacheKey.builder("client").subject("subject-" + i).build();
            CountDownLatch start = new CountDownLatch(1);
            Future<?> acquisition = executor.submit(() -> {
                start.await();
                return repository.getOrAcquire(key, instance, () -> token("t", 300)).join();
            });
            Future<?> unlink = executor.submit(() -> {
                start.await();
                return repository.unlinkInstance(instance);
            });
            start.countDown();
            acquisition.get(5, TimeUnit.SECONDS);
            unlink.get(5, TimeUnit.SECONDS);

            // The provider unlinks an instance that ended again after its call, which covers a link made too late
            repository.unlinkInstance(instance);

            assertThat(repository.size()).as("tokens left after round %d", i).isZero();
        }
    }

    @Test
    @DisplayName("evict_nearing_expiry_removes_only_tokens_inside_the_window")
    void evict_nearing_expiry_removes_only_tokens_inside_the_window() {
        repository.getOrAcquire(KEY, "i1", () -> token("short", 20)).join();
        repository.getOrAcquire(OTHER_KEY, "i1", () -> token("long", 300)).join();

        int evicted = repository.evictNearingExpiry(WINDOW);

        assertThat(evicted).isEqualTo(1);
        assertThat(repository.size()).isEqualTo(1);
        CountingAcquirer acquirer = new CountingAcquirer(() -> token("unused", 300));
        assertThat(repository.getOrAcquire(OTHER_KEY, "i1", acquirer).join().accessToken()).isEqualTo("long");
        assertThat(acquirer.calls()).isZero();
    }

    @Test
    @DisplayName("evict_removes_the_token_for_the_key")
    void evict_removes_the_token_for_the_key() {
        repository.getOrAcquire(KEY, "i1", () -> token("t1", 300)).join();

        repository.evict(KEY);

        assertThat(repository.size()).isZero();
    }

    @Test
    @DisplayName("token_acquired_without_instance_is_cached_without_links")
    void token_acquired_without_instance_is_cached_without_links() {
        CountingAcquirer acquirer = new CountingAcquirer(() -> token("t1", 300));

        repository.getOrAcquire(KEY, null, acquirer).join();
        repository.getOrAcquire(KEY, null, acquirer).join();

        assertThat(acquirer.calls()).isEqualTo(1);
        assertThat(repository.size()).isEqualTo(1);
    }

    private CachedToken renewable(String value, long expiresInSeconds, long refreshExpiresInSeconds) {
        Instant now = clock.instant();
        return new CachedToken(value, now.plusSeconds(expiresInSeconds), now, "rt-" + value,
                now.plusSeconds(refreshExpiresInSeconds));
    }

    private CompletableFuture<CachedToken> token(String value, long expiresInSeconds) {
        Instant now = clock.instant();
        return CompletableFuture.completedFuture(new CachedToken(value, now.plusSeconds(expiresInSeconds), now));
    }

    private static final class CountingAcquirer implements Supplier<CompletableFuture<CachedToken>> {

        private final Supplier<CompletableFuture<CachedToken>> delegate;
        private final AtomicInteger calls = new AtomicInteger();

        CountingAcquirer(Supplier<CompletableFuture<CachedToken>> delegate) {
            this.delegate = delegate;
        }

        @Override
        public CompletableFuture<CachedToken> get() {
            calls.incrementAndGet();
            return delegate.get();
        }

        int calls() {
            return calls.get();
        }
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
