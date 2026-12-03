package io.quarkiverse.flow.oidc.it;

import static io.quarkiverse.flow.oidc.it.WireMockRequests.tokenRequests;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;

/**
 * The token endpoint answers {@code expires_in=31} for {@code shortlived-} subjects, so with a 30s refresh window the
 * token enters the window one second after it is issued.
 */
@QuarkusTest
@TestProfile(TokenCacheMonitorTest.FastMonitor.class)
class TokenCacheMonitorTest {

    public static class FastMonitor implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.flow.oidc.token-cache.refresh-window", "30s",
                    "quarkus.flow.oidc.token-cache.monitor-interval", "200ms");
        }
    }

    @Test
    @DisplayName("monitor_evicts_a_token_nearing_expiry_and_the_next_call_obtains_a_new_one")
    void monitor_evicts_a_token_nearing_expiry_and_the_next_call_obtains_a_new_one() throws Exception {
        String subject = "shortlived-" + UUID.randomUUID();

        // Exchange, wait 2s, exchange again
        CompletableFuture<Response> run = CompletableFuture.supplyAsync(() -> given()
                .queryParam("subject", subject)
                .when().get("/tokens/short-lived")
                .then().extract().response());

        await().atMost(Duration.ofSeconds(5)).until(() -> cacheSize() == 1);
        await().atMost(Duration.ofSeconds(5)).until(() -> cacheSize() == 0);
        // Evicted by the monitor while the instance still runs, not by its completion
        assertThat(run).isNotDone();

        assertThat(run.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(tokenRequests(TokenExchangeFlow.TOKEN_PATH, "subject_token=" + subject)).isEqualTo(2);
    }

    private static int cacheSize() {
        return given().when().get("/tokens/cache/size").then().statusCode(200).extract().path("size");
    }
}
