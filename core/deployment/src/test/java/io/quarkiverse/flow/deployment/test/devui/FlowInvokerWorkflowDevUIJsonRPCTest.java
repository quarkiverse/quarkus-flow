package io.quarkiverse.flow.deployment.test.devui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import jakarta.ws.rs.core.MediaType;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;
import tools.jackson.databind.JsonNode;

public class FlowInvokerWorkflowDevUIJsonRPCTest extends DevUIJsonRPCTest {

    @RegisterExtension
    static final QuarkusDevModeTest devMode = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addAsResource(new StringAsset("""
                            quarkus.http.port=0
                            """),
                            "application.properties")
                    .addClasses(
                            AgenticDevUIWorkflow.class,
                            DevUIAgenticServiceBean.class));

    public FlowInvokerWorkflowDevUIJsonRPCTest() {
        super("quarkus-flow");
    }

    @Test
    public void shouldExecuteAgenticWorkflowViaBeanInvoker() throws Exception {
        JsonNode node = super.executeJsonRPCMethod("executeWorkflow", Map.of(
                "id", WorkflowDefinitionId.of(new AgenticDevUIWorkflow().descriptor()),
                "input", """
                        {
                          "var1": "topic-value",
                          "var2": 42,
                          "var3": true
                        }
                        """));

        assertEquals(MediaType.TEXT_PLAIN, node.get("mimetype").asString());

        // Payload returned by DevUIAgenticServiceBean.complex(...)
        assertEquals("v1=topic-value,v2=42,v3=true", node.get("data").asString());
    }

}
