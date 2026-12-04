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
 * RFC 8693 token exchange with the subject token taken from the workflow input. Each test uses its own subject, so the
 * token endpoint requests can be counted per test.
 */
@QuarkusTest
class TokenExchangeTest {

    private static final String TOKEN_PATH = TokenExchangeFlow.TOKEN_PATH;
    private static final String SERVICE_PATH = "/exchange-service/whoami";

    @Test
    @DisplayName("exchange_uses_the_input_subject_and_reuses_the_token_within_an_instance")
    void exchange_uses_the_input_subject_and_reuses_the_token_within_an_instance() {
        String subject = subject("alice");

        given().queryParam("subject", subject)
                .when().get("/tokens/exchange")
                .then().statusCode(200);

        // Two protected calls in the instance, one exchange
        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + subject)).isEqualTo(1);
    }

    @Test
    @DisplayName("concurrent_instances_with_the_same_subject_share_one_exchange")
    void concurrent_instances_with_the_same_subject_share_one_exchange() {
        String subject = subject("bob");

        given().queryParam("subject", subject, subject)
                .when().get("/tokens/exchange/concurrent")
                .then().statusCode(200).body("instances", is(2));

        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + subject)).isEqualTo(1);
    }

    @Test
    @DisplayName("different_subjects_get_their_own_exchange")
    void different_subjects_get_their_own_exchange() {
        String carol = subject("carol");
        String dave = subject("dave");

        given().queryParam("subject", carol, dave)
                .when().get("/tokens/exchange/concurrent")
                .then().statusCode(200);

        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + carol)).isEqualTo(1);
        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + dave)).isEqualTo(1);
    }

    @Test
    @DisplayName("token_is_evicted_when_its_last_instance_ends")
    void token_is_evicted_when_its_last_instance_ends() {
        String subject = subject("erin");

        given().queryParam("subject", subject).when().get("/tokens/exchange").then().statusCode(200);
        given().queryParam("subject", subject).when().get("/tokens/exchange").then().statusCode(200);

        // The first instance ended, its token was orphaned and evicted, so the second instance exchanges again
        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + subject)).isEqualTo(2);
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
    @DisplayName("rejected_exchange_fails_the_task_and_is_not_cached")
    void rejected_exchange_fails_the_task_and_is_not_cached() {
        String subject = subject("rejected");

        given().queryParam("subject", subject).when().get("/tokens/exchange").then().statusCode(502);
        given().queryParam("subject", subject).when().get("/tokens/exchange").then().statusCode(502);

        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + subject)).isEqualTo(2);
    }

    @Test
    @DisplayName("token_without_expiry_is_not_cached")
    void token_without_expiry_is_not_cached() {
        String subject = subject("noexpiry");

        given().queryParam("subject", subject).when().get("/tokens/exchange").then().statusCode(200);

        // Two protected calls in the instance, two exchanges
        assertThat(tokenRequests(TOKEN_PATH, "subject_token=" + subject)).isEqualTo(2);
    }

    private static String subject(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}
