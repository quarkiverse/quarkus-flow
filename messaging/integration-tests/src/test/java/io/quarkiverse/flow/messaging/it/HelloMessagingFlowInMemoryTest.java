package io.quarkiverse.flow.messaging.it;

import static cloud.openworkflow.sdk.impl.LifecycleEvents.APPLICATION_ID_EXTENSION;
import static java.time.Duration.ofSeconds;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.smallrye.reactive.messaging.ce.CloudEventMetadata;
import io.smallrye.reactive.messaging.ce.OutgoingCloudEventMetadata;
import io.smallrye.reactive.messaging.memory.TestIncoming;
import io.smallrye.reactive.messaging.memory.TestOutgoing;
import io.smallrye.reactive.messaging.memory.TestingConnector;

/**
 * Tests CloudEvent emission using the in-memory connector, resembling
 * the pattern used in end-user tests (e.g. TripPlannerFlowTest from issue #810).
 * <p>
 * Validates that:
 * <ul>
 * <li>{@code InMemorySink<String>} receives String payloads (not byte[])</li>
 * <li>CloudEvent metadata is accessible via {@link CloudEventMetadata}</li>
 * <li>The payload can be deserialized as a structured CloudEvent JSON</li>
 * </ul>
 *
 * @see <a href="https://github.com/quarkiverse/quarkus-flow/issues/810">Issue #810</a>
 */
@DisabledOnOs(OS.WINDOWS)
@QuarkusTest
@TestProfile(HelloMessagingFlowInMemoryTest.InMemoryProfile.class)
public class HelloMessagingFlowInMemoryTest {

    @Inject
    @Connector("smallrye-testing")
    TestingConnector connector;

    @Inject
    HelloMessagingFlow workflow;

    @Inject
    WorkflowApplication application;

    @BeforeEach
    void setUp() {
        connector.outgoing("flow-out").clear();
        connector.outgoing("flow-lifecycle-out").clear();
        workflow.instance(Map.of()).start();
    }

    @Test
    @DisplayName("greet_roundtrip_with_in_memory_connector_produces_string_payload")
    void greet_roundtrip_in_memory() {
        TestOutgoing<String> sink = connector.outgoing("flow-out");
        TestIncoming<Object> source = connector.incoming("flow-in");

        OutgoingCloudEventMetadata<?> ceMeta = OutgoingCloudEventMetadata.builder()
                .withId(UUID.randomUUID().toString())
                .withSource(URI.create("test:/in-memory"))
                .withType("io.quarkiverse.flow.messaging.hello.request")
                .withDataContentType("application/json")
                .build();

        source.deliver(Message.of("{\"name\":\"InMemory\"}".getBytes()).addMetadata(ceMeta));

        await().atMost(ofSeconds(10)).untilAsserted(() -> {
            List<? extends Message<String>> messages = sink.sent();
            assertThat(messages)
                    .as("Should receive at least one event on flow-out")
                    .isNotEmpty();

            Message<String> msg = messages.stream()
                    .filter(m -> {
                        CloudEventMetadata<?> ce = m.getMetadata(CloudEventMetadata.class).orElse(null);
                        return ce != null && "io.quarkiverse.flow.messaging.hello.response".equals(ce.getType());
                    })
                    .findFirst()
                    .orElse(null);

            assertThat(msg).as("Should find a response CloudEvent").isNotNull();

            CloudEventMetadata<?> responseMeta = msg.getMetadata(CloudEventMetadata.class).orElseThrow();
            assertThat(responseMeta.getType()).isEqualTo("io.quarkiverse.flow.messaging.hello.response");

            String payload = msg.getPayload();
            assertThat(payload)
                    .as("Payload should be a String (not byte[]) containing the greeting")
                    .isInstanceOf(String.class)
                    .contains("\"Hello InMemory!\"");
        });
    }

    @Test
    @DisplayName("in_memory_payload_is_valid_json")
    void in_memory_payload_is_valid_json() {
        TestOutgoing<String> sink = connector.outgoing("flow-out");
        TestIncoming<Message<?>> source = connector.incoming("flow-in");

        OutgoingCloudEventMetadata<?> ceMeta = OutgoingCloudEventMetadata.builder()
                .withId(UUID.randomUUID().toString())
                .withSource(URI.create("test:/in-memory"))
                .withType("io.quarkiverse.flow.messaging.hello.request")
                .withDataContentType("application/json")
                .build();

        source.deliver(Message.of("{\"name\":\"JsonCheck\"}".getBytes()).addMetadata(ceMeta));

        await().atMost(ofSeconds(10)).untilAsserted(() -> {
            List<? extends Message<String>> messages = sink.sent();
            assertThat(messages).isNotEmpty();

            Message<String> msg = messages.stream()
                    .filter(m -> {
                        CloudEventMetadata<?> ce = m.getMetadata(CloudEventMetadata.class).orElse(null);
                        return ce != null && "io.quarkiverse.flow.messaging.hello.response".equals(ce.getType());
                    })
                    .findFirst()
                    .orElse(null);

            assertThat(msg).isNotNull();

            String payload = msg.getPayload();
            assertThat(payload).startsWith("{").endsWith("}");
            assertThat(payload).contains("\"Hello JsonCheck!\"");
        });
    }

    @Test
    @DisplayName("lifecycle_events_carry_application_id_extension")
    void lifecycle_events_carry_application_id_extension() {
        TestOutgoing<String> lifecycleSink = connector.outgoing("flow-lifecycle-out");

        await().atMost(ofSeconds(10)).untilAsserted(() -> {
            List<? extends Message<String>> messages = lifecycleSink.sent();
            assertThat(messages)
                    .as("Should receive lifecycle events on flow-lifecycle-out")
                    .isNotEmpty();

            assertThat(messages)
                    .allSatisfy(m -> {
                        CloudEventMetadata<?> ce = m.getMetadata(CloudEventMetadata.class).orElseThrow();
                        assertThat(ce.getExtension(APPLICATION_ID_EXTENSION))
                                .as("Lifecycle event %s should carry the application id extension", ce.getType())
                                .hasValue(application.id());
                    });
        });
    }

    public static class InMemoryProfile implements QuarkusTestProfile {

        public InMemoryProfile() {
        }

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "mp.messaging.incoming.flow-in.connector", "smallrye-testing",
                    "mp.messaging.outgoing.flow-out.connector", "smallrye-testing",
                    "mp.messaging.outgoing.flow-lifecycle-out.connector", "smallrye-testing",
                    "quarkus.kafka.devservices.enabled", "false");
        }
    }
}
