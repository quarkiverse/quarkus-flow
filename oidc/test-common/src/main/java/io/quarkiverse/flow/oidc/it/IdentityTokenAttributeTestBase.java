package io.quarkiverse.flow.oidc.it;

import static io.quarkiverse.flow.oidc.it.WireMockRequests.tokenRequests;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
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
    @DisplayName("exchange_uses_the_token_from_the_configured_attribute")
    void exchange_uses_the_token_from_the_configured_attribute() {
        given().auth().oauth2(LocalKeyBearerResource.token("frank"))
                .when().get("/identity/exchange/blocking")
                .then().statusCode(200).body("authorization", is("Bearer identity-exchanged-token"));

        assertThat(tokenRequests(IdentityExchangeFlow.TOKEN_PATH, "subject_token=from-attribute-frank")).isEqualTo(1);
    }
}
