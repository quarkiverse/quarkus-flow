package io.quarkiverse.flow.deployment.test.http.providers;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import java.util.List;
import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import io.quarkiverse.flow.Flow;
import io.quarkus.arc.Arc;
import io.smallrye.common.annotation.Identifier;

/**
 * Shared helpers for the HTTP client providers tests.
 * <p>
 * {@code QuarkusExtensionTest} initializes the test class twice (JUnit classloader and Quarkus classloader), so a
 * static {@link WireMockServer} field would start two servers. A single server per JVM is started instead; its port is
 * published as a system property and assertions go through the WireMock admin client.
 */
final class ProvidersTestSupport {

    private static final String PORT_PROPERTY = "quarkus-flow.test.providers.wiremock.port";

    private ProvidersTestSupport() {
    }

    static synchronized int wireMockPort() {
        String existing = System.getProperty(PORT_PROPERTY);
        if (existing != null) {
            return Integer.parseInt(existing);
        }
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        for (String path : List.of("/signed", "/echo")) {
            server.stubFor(post(urlEqualTo(path))
                    .willReturn(aResponse()
                            .withStatus(200)
                            .withHeader("Content-Type", "application/json")
                            .withBody("{ \"message\": \"ok\" }")));
        }
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        System.setProperty(PORT_PROPERTY, String.valueOf(server.port()));
        return server.port();
    }

    static String baseUrl() {
        return "http://localhost:" + wireMockPort();
    }

    static void resetRequests() {
        client().resetRequests();
    }

    static void run(Class<? extends Flow> flow) {
        Arc.container()
                .instance(WorkflowDefinition.class, Identifier.Literal.of(flow.getName()))
                .get()
                .instance(Map.of())
                .start()
                .join();
    }

    static LoggedRequest lastRequest(String path) {
        List<LoggedRequest> requests = client().find(postRequestedFor(urlEqualTo(path)));
        if (requests.isEmpty()) {
            throw new AssertionError("No request recorded for " + path);
        }
        return requests.getLast();
    }

    private static WireMock client() {
        return new WireMock("localhost", wireMockPort());
    }
}
