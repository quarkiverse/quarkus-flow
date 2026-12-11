package io.quarkiverse.flow.oidc.it;

import static io.quarkiverse.flow.oidc.it.WireMockRequests.serviceRequests;
import static io.quarkiverse.flow.oidc.it.WireMockRequests.tokenRequests;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The caller's token, authenticated by the bearer mechanism of the module ({@code quarkus-oidc} or {@code smallrye-jwt}),
 * is captured when the instance starts and exchanged as the subject token.
 */
abstract class IdentityTokenTestBase {

    private static final String TOKEN_PATH = IdentityExchangeFlow.TOKEN_PATH;
    private static final String SERVICE_PATH = "/echo-service/whoami";

    @Test
    @DisplayName("exchange_uses_the_callers_token_from_a_blocking_endpoint")
    void exchange_uses_the_callers_token_from_a_blocking_endpoint() {
        String token = LocalKeyBearerResource.token("alice");

        given().auth().oauth2(token)
                .when().get("/identity/exchange/blocking")
                .then().statusCode(200).body("authorization", is("Bearer identity-exchanged-token"));

        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + token)).isEqualTo(1);
    }

    @Test
    @DisplayName("exchange_uses_the_callers_token_from_a_reactive_endpoint")
    void exchange_uses_the_callers_token_from_a_reactive_endpoint() {
        String token = LocalKeyBearerResource.token("bob");

        given().auth().oauth2(token)
                .when().get("/identity/exchange/reactive")
                .then().statusCode(200).body("authorization", is("Bearer identity-exchanged-token"));

        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + token)).isEqualTo(1);
    }

    @Test
    @DisplayName("anonymous_request_fails_exchange_with_the_reason_before_any_request")
    void anonymous_request_fails_exchange_with_the_reason_before_any_request() {
        int tokensBefore = tokenRequests(TOKEN_PATH, null);
        int callsBefore = serviceRequests(SERVICE_PATH);

        given().when().get("/identity/exchange/blocking")
                .then().statusCode(502)
                .body("status", is(401))
                .body("title", is("No subject token for token exchange"))
                .body("details", containsString("; caller: anonymous."));

        assertThat(tokenRequests(TOKEN_PATH, null)).isEqualTo(tokensBefore);
        assertThat(serviceRequests(SERVICE_PATH)).isEqualTo(callsBefore);
    }

    @Test
    @DisplayName("instance_started_on_another_thread_fails_with_the_reason")
    void instance_started_on_another_thread_fails_with_the_reason() {
        int tokensBefore = tokenRequests(TOKEN_PATH, null);

        given().auth().oauth2(LocalKeyBearerResource.token("dave"))
                .when().get("/identity/exchange/offloaded")
                .then().statusCode(502)
                .body("status", is(401))
                .body("details", containsString("; caller: not started from a request."));

        assertThat(tokenRequests(TOKEN_PATH, null)).isEqualTo(tokensBefore);
    }

    @Test
    @DisplayName("invalid_token_is_rejected_by_the_application_before_any_workflow_runs")
    void invalid_token_is_rejected_by_the_application_before_any_workflow_runs() {
        int before = tokenRequests(TOKEN_PATH, null);

        given().auth().oauth2("not-a-valid-token")
                .when().get("/identity/exchange/blocking")
                .then().statusCode(401);

        assertThat(tokenRequests(TOKEN_PATH, null)).isEqualTo(before);
    }
}
