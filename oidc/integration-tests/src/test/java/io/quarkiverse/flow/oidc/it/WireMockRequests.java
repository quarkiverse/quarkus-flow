package io.quarkiverse.flow.oidc.it;

import static io.restassured.RestAssured.given;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.config.ConfigProvider;

import io.restassured.http.ContentType;

/**
 * Counts the requests WireMock received, through its admin API. Tests filter on a subject token unique to the test, so
 * they don't see each other's requests.
 */
final class WireMockRequests {

    private WireMockRequests() {
    }

    /**
     * @param path the token endpoint path
     * @param bodyContains a fragment the request body must contain, or {@code null} for every request to {@code path}
     */
    static int tokenRequests(String path, String bodyContains) {
        Map<String, Object> pattern = new HashMap<>();
        pattern.put("method", "POST");
        pattern.put("urlPath", path);
        if (bodyContains != null) {
            pattern.put("bodyPatterns", List.of(Map.of("contains", bodyContains)));
        }
        return count(pattern);
    }

    /**
     * @param path the token endpoint path
     * @param bodyContains fragments the request body must all contain, in any order
     */
    static int tokenRequestsContainingAll(String path, String... bodyContains) {
        return count(Map.of("method", "POST", "urlPath", path, "bodyPatterns",
                Arrays.stream(bodyContains).map(fragment -> Map.of("contains", fragment)).toList()));
    }

    /**
     * @param path the downstream service path
     */
    static int serviceRequests(String path) {
        return count(Map.of("method", "ANY", "urlPath", path));
    }

    private static int count(Map<String, Object> pattern) {
        String wireMockUrl = ConfigProvider.getConfig().getValue("wiremock.url", String.class);
        return given()
                .contentType(ContentType.JSON)
                .body(pattern)
                .post(wireMockUrl + "/__admin/requests/count")
                .then()
                .statusCode(200)
                .extract()
                .path("count");
    }
}
