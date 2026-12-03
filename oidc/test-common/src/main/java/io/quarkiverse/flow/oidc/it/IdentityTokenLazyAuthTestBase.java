package io.quarkiverse.flow.oidc.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * With proactive authentication off, the identity isn't resolved when a reactive endpoint starts the instance; the
 * capture listener resolves it without blocking the event loop.
 */
abstract class IdentityTokenLazyAuthTestBase {

    public static class LazyAuth implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.http.auth.proactive", "false");
        }
    }

    @Test
    @DisplayName("propagation_forwards_the_callers_token_from_a_reactive_endpoint_with_lazy_auth")
    void propagation_forwards_the_callers_token_from_a_reactive_endpoint_with_lazy_auth() {
        String token = LocalKeyBearerResource.token("erin");

        given().auth().oauth2(token)
                .when().get("/identity/propagation/reactive")
                .then().statusCode(200).body("authorization", is("Bearer " + token));
    }
}
