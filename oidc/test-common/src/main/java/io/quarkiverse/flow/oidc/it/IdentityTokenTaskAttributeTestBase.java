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
 * With {@code subject-token.security-identity.attribute} set only on a task key, the attribute is captured when the
 * instance starts, before the task runs, and that task exchanges it instead of the {@code TokenCredential}.
 */
abstract class IdentityTokenTaskAttributeTestBase {

    public static class FromTaskAttribute implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.flow.oidc.client.\"quarkus-flow:" + IdentityExchangeFlow.NAME
                    + ".task.whoAmI\".subject-token.security-identity.attribute", TokenAttributeAugmentor.ATTRIBUTE);
        }
    }

    @Test
    @DisplayName("task_exchanges_the_token_from_the_attribute_its_key_names")
    void task_exchanges_the_token_from_the_attribute_its_key_names() {
        given().auth().oauth2(LocalKeyBearerResource.token("grace"))
                .when().get("/identity/exchange/blocking")
                .then().statusCode(200).body("authorization", is("Bearer identity-exchanged-token"));

        assertThat(tokenRequests(IdentityExchangeFlow.TOKEN_PATH, "subject_token=from-attribute-grace")).isEqualTo(1);
    }
}
