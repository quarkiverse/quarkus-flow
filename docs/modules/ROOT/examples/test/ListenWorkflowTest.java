package test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;

import org.acme.ExampleWorkflowsWireMockResource;
import org.acme.ListenWorkflow;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.impl.WorkflowModel;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.reactive.messaging.memory.TestIncoming;
import io.smallrye.reactive.messaging.memory.TestingConnector;

@QuarkusTest
@QuarkusTestResource(ExampleWorkflowsWireMockResource.class)
public class ListenWorkflowTest {

    @Inject
    ListenWorkflow listenWorkflow;

    // Inject the SmallRye In-Memory bridge
    @Inject
    @Connector("smallrye-testing")
    TestingConnector connector;

    @Test
    void testListenForEvent() throws Exception {
        var workflowInstance = listenWorkflow.instance(Map.of());
        String instanceId = workflowInstance.id();

        CompletableFuture<WorkflowModel> futureResult = workflowInstance.start();

        // 2. Grab the simulated 'flow-in' channel
        TestIncoming<Object> source = connector.incoming("flow-in");

        // 3. Construct a standard CloudEvent JSON payload
        String cloudEventJson = """
                {
                    "specversion": "1.0",
                    "id": "%s",
                    "source": "test-framework",
                    "type": "race.started.v1",
                    "flowinstanceid": "%s",
                    "datacontenttype": "application/json",
                    "data": {
                        "track": "Monaco"
                    }
                }
                """.formatted(UUID.randomUUID().toString(), instanceId);

        // 4. Fire the event into the channel!
        source.deliver(cloudEventJson.getBytes(StandardCharsets.UTF_8));

        // 3. Block and wait for the workflow to wake up, call WireMock, and finish
        WorkflowModel result = futureResult.get(1, TimeUnit.SECONDS);

        assertNotNull(result, "Workflow should successfully complete after being awakened by the event");
    }
}
