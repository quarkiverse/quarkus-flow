package io.quarkiverse.flow.oidc.it;

import static io.quarkiverse.flow.oidc.it.WireMockRequests.tokenRequests;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class ClientCredentialsTokenCacheTest {

    @Test
    @DisplayName("client_credentials_token_is_requested_once_for_two_calls")
    void client_credentials_token_is_requested_once_for_two_calls() {
        int before = tokenRequests(CachedClientCredentialsFlow.TOKEN_PATH, null);

        given().when().get("/tokens/client-credentials").then().statusCode(200);

        assertThat(tokenRequests(CachedClientCredentialsFlow.TOKEN_PATH, null)).isEqualTo(before + 1);
    }
}
