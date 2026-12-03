package io.quarkiverse.flow.oidc.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * With {@code quarkus.flow.oidc.subject-token.security-identity.attribute} set, the token comes from that identity
 * attribute (filled by an application augmentor) instead of the {@code TokenCredential}.
 */
abstract class IdentityTokenAttributeTestBase {

    public static class FromAttribute implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.flow.oidc.subject-token.security-identity.attribute",
                    TokenAttributeAugmentor.ATTRIBUTE);
        }
    }

    @Test
    @DisplayName("propagation_forwards_the_token_from_the_configured_attribute")
    void propagation_forwards_the_token_from_the_configured_attribute() {
        given().auth().oauth2(LocalKeyBearerResource.token("frank"))
                .when().get("/identity/propagation/blocking")
                .then().statusCode(200).body("authorization", is("Bearer from-attribute-frank"));
    }
}
