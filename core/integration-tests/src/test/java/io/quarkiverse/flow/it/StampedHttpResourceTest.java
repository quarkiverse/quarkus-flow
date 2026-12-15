package io.quarkiverse.flow.it;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

@QuarkusTest
@QuarkusTestResource(value = StampedHttpResourceTest.WireMockTestResource.class, restrictToAnnotatedClass = true)
public class StampedHttpResourceTest {

    @Test
    @DisplayName("Providers configured on a named Flow HTTP client are applied to its requests")
    void stamped_provider_is_applied_to_named_client() {
        RestAssured.given()
                .post("/stamped")
                .then()
                .statusCode(200);

        WireMockTestResource.server.verify(1, postRequestedFor(urlEqualTo("/stamped"))
                .withHeader(StampFilter.HEADER, equalTo("native")));
    }

    public static class WireMockTestResource implements QuarkusTestResourceLifecycleManager {

        static WireMockServer server;

        @Override
        public Map<String, String> start() {
            server = new WireMockServer(options().dynamicPort());
            server.start();
            server.stubFor(post(urlEqualTo("/stamped"))
                    .willReturn(aResponse()
                            .withStatus(200)
                            .withHeader("Content-Type", "application/json")
                            .withBody("{ \"message\": \"ok\" }")));
            // The providers/routing config lives in application.properties: providers is a build-time property.
            return Map.of("org.acme.stamped.endpoint", server.baseUrl() + "/stamped");
        }

        @Override
        public void stop() {
            if (server != null) {
                server.stop();
            }
        }
    }
}
