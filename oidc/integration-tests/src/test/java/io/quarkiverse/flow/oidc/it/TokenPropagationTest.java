package io.quarkiverse.flow.oidc.it;

import static io.quarkiverse.flow.oidc.it.WireMockRequests.serviceRequests;
import static io.quarkiverse.flow.oidc.it.WireMockRequests.tokenRequests;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.is;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

/**
 * Token propagation routed by {@code quarkus.flow.oidc.client."quarkus-flow:token-propagation-it".token-propagation.enabled}.
 */
@QuarkusTest
class TokenPropagationTest {

    // The HTTP call and the OpenAPI document's whoAmI operation both target this service
    private static final String SERVICE_PATH = "/propagation-service/whoami";

    @Test
    @DisplayName("propagation_forwards_the_input_token_unchanged_without_calling_the_token_endpoint")
    void propagation_forwards_the_input_token_unchanged_without_calling_the_token_endpoint() {
        String subject = "user-" + UUID.randomUUID();

        given().queryParam("subject", subject)
                .when().get("/tokens/propagation")
                .then().statusCode(200).body("authorization", is("Bearer " + subject));

        assertThat(tokenRequests(TokenPropagationFlow.TOKEN_PATH, null)).isZero();
    }

    @Test
    @DisplayName("propagation_without_subject_token_fails_with_an_authentication_error_before_the_call")
    void propagation_without_subject_token_fails_with_an_authentication_error_before_the_call() {
        assertFailsBeforeTheCall("/tokens/propagation");

        assertThat(tokenRequests(TokenPropagationFlow.TOKEN_PATH, null)).isZero();
    }

    @Test
    @DisplayName("openapi_call_propagation_forwards_the_input_token_unchanged_without_calling_the_token_endpoint")
    void openapi_call_propagation_forwards_the_input_token_unchanged_without_calling_the_token_endpoint() {
        String subject = "user-" + UUID.randomUUID();

        given().queryParam("subject", subject)
                .when().get("/tokens/propagation/openapi")
                .then().statusCode(200).body("authorization", is("Bearer " + subject));

        assertThat(tokenRequests(OpenApiTokenPropagationFlow.TOKEN_PATH, null)).isZero();
    }

    @Test
    @DisplayName("openapi_call_propagation_without_subject_token_fails_with_an_authentication_error_before_the_call")
    void openapi_call_propagation_without_subject_token_fails_with_an_authentication_error_before_the_call() {
        assertFailsBeforeTheCall("/tokens/propagation/openapi");

        assertThat(tokenRequests(OpenApiTokenPropagationFlow.TOKEN_PATH, null)).isZero();
    }

    private static void assertFailsBeforeTheCall(String endpoint) {
        int callsBefore = serviceRequests(SERVICE_PATH);

        given().when().get(endpoint)
                .then().statusCode(502)
                .body("status", is(401))
                .body("title", is("No subject token for token propagation"))
                .body("details", endsWith("has no token to send. Checked: policy subject: none;"
                        + " input 'subjectToken': missing; caller: no Quarkus Security extension."));

        assertThat(serviceRequests(SERVICE_PATH)).isEqualTo(callsBefore);
    }
}
