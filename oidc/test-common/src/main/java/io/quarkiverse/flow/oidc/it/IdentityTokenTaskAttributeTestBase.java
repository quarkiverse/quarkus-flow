package io.quarkiverse.flow.oidc.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * With {@code subject-token.security-identity.attribute} set only on a task key, the attribute is captured when the
 * instance starts, before the task runs, and that task forwards it instead of the {@code TokenCredential}.
 */
abstract class IdentityTokenTaskAttributeTestBase {

    public static class FromTaskAttribute implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.flow.oidc.client.\"quarkus-flow:" + IdentityPropagationFlow.NAME
                    + ".task.whoAmI\".subject-token.security-identity.attribute", TokenAttributeAugmentor.ATTRIBUTE);
        }
    }

    @Test
    @DisplayName("task_forwards_the_token_from_the_attribute_its_key_names")
    void task_forwards_the_token_from_the_attribute_its_key_names() {
        given().auth().oauth2(LocalKeyBearerResource.token("grace"))
                .when().get("/identity/propagation/blocking")
                .then().statusCode(200).body("authorization", is("Bearer from-attribute-grace"));
    }
}
