package io.quarkiverse.flow.oidc.it;

import static io.quarkiverse.flow.oidc.it.WireMockRequests.tokenRequests;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

/**
 * Token exchange with {@code token-exchange.refresh-token.enabled}: the exchange asks for a refresh token, and an
 * expired exchanged token is renewed with the refresh grant, without the subject token.
 */
@QuarkusTest
class RenewableExchangeTest {

    private static final String TOKEN_PATH = RenewableExchangeFlow.TOKEN_PATH;

    @Test
    @DisplayName("expired_exchanged_token_is_renewed_with_the_refresh_grant")
    void expired_exchanged_token_is_renewed_with_the_refresh_grant() {
        String subject = "renewable-" + UUID.randomUUID();
        int refreshesBefore = tokenRequests(TOKEN_PATH, "grant_type=refresh_token");

        // The exchanged token expires in 5s, inside the 30s refresh window: the second call renews it
        given().queryParam("subject", subject)
                .when().get("/tokens/renewable")
                .then().statusCode(200).body("user", is("renewed"));

        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + subject)).as("one exchange").isEqualTo(1);
        assertThat(tokenRequests(TOKEN_PATH, "grant_type=refresh_token") - refreshesBefore).as("one renewal")
                .isEqualTo(1);
    }
}
