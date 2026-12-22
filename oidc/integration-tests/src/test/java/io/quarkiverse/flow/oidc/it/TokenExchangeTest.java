package io.quarkiverse.flow.oidc.it;

import static io.quarkiverse.flow.oidc.it.WireMockRequests.serviceRequests;
import static io.quarkiverse.flow.oidc.it.WireMockRequests.tokenRequests;
import static io.quarkiverse.flow.oidc.it.WireMockRequests.tokenRequestsContainingAll;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.is;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

/**
 * RFC 8693 token exchange with the subject token taken from the workflow input. Each test uses its own subject, so the
 * token endpoint requests can be counted per test.
 */
@QuarkusTest
class TokenExchangeTest {

    private static final String TOKEN_PATH = TokenExchangeFlow.TOKEN_PATH;
    private static final String SERVICE_PATH = "/exchange-service/whoami";

    @Test
    @DisplayName("exchange_sends_the_input_subject_as_an_access_token")
    void exchange_sends_the_input_subject_as_an_access_token() {
        String subject = subject("alice");

        given().queryParam("subject", subject)
                .when().get("/tokens/exchange")
                .then().statusCode(200);

        // Two protected calls in the instance, one exchange each
        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + subject)).isEqualTo(2);
        assertThat(tokenRequestsContainingAll(TOKEN_PATH, "subject_token=" + subject,
                "subject_token_type=urn%3Aietf%3Aparams%3Aoauth%3Atoken-type%3Aaccess_token")).isEqualTo(2);
    }

    @Test
    @DisplayName("missing_subject_fails_with_an_authentication_error_before_any_request")
    void missing_subject_fails_with_an_authentication_error_before_any_request() {
        int tokensBefore = tokenRequests(TOKEN_PATH, null);
        int callsBefore = serviceRequests(SERVICE_PATH);

        given().when().get("/tokens/exchange")
                .then().statusCode(502)
                .body("status", is(401))
                .body("title", is("No subject token for token exchange"))
                .body("details", endsWith("has no token to send. Checked: policy subject: none;"
                        + " input 'subjectToken': missing; caller: no Quarkus Security extension."));

        assertThat(tokenRequests(TOKEN_PATH, null)).isEqualTo(tokensBefore);
        assertThat(serviceRequests(SERVICE_PATH)).isEqualTo(callsBefore);
    }

    @Test
    @DisplayName("expired_subject_fails_with_an_authentication_error_before_any_request")
    void expired_subject_fails_with_an_authentication_error_before_any_request() {
        String expired = jwt(1_767_225_600L); // 2026-01-01T00:00:00Z

        given().queryParam("subject", expired)
                .when().get("/tokens/exchange")
                .then().statusCode(502)
                .body("status", is(401))
                .body("title", is("Subject token expired for token exchange"))
                .body("details", containsString("expired at 2026-01-01T00:00:00Z"));

        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + expired)).isZero();
    }

    @Test
    @DisplayName("rejected_exchange_fails_the_task")
    void rejected_exchange_fails_the_task() {
        String subject = subject("rejected");

        given().queryParam("subject", subject).when().get("/tokens/exchange").then().statusCode(502);

        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + subject)).isEqualTo(1);
    }

    private static String subject(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    private static String jwt(long exp) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header = encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String payload = encoder.encodeToString(("{\"sub\":\"" + UUID.randomUUID() + "\",\"exp\":" + exp + "}")
                .getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".sig";
    }
}
