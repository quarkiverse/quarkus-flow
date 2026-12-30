package io.quarkiverse.flow.deployment.test.devui;

import static io.quarkiverse.flow.dsl.FlowDSL.set;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.MediaType;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkiverse.flow.internal.WorkflowInvocationMetadata;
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
                            SingleArgumentAgenticWorkflow.class,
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

    @Test
    @DisplayName("A bean method with one argument takes it from the field with its name, as the input form sends it")
    void single_argument_is_read_from_its_field() throws Exception {
        assertThat(executeSingle("{\"email\": \"hello\"}")).isEqualTo("email=hello");
    }

    @Test
    @DisplayName("A bean method with one argument still takes a plain text input")
    void single_argument_is_read_from_plain_text() throws Exception {
        assertThat(executeSingle("hello")).isEqualTo("email=hello");
    }

    private String executeSingle(String input) throws Exception {
        return super.executeJsonRPCMethod("executeWorkflow", Map.of(
                "id", WorkflowDefinitionId.of(new SingleArgumentAgenticWorkflow().descriptor()),
                "input", input)).get("data").asString();
    }

    @ApplicationScoped
    public static class SingleArgumentAgenticWorkflow extends Flow {

        @Override
        public Workflow descriptor() {
            Workflow workflow = FlowWorkflowBuilder.workflow("devui-agentic-single").tasks(set("${ . }")).build();
            try {
                WorkflowInvocationMetadata.setBeanInvoker(workflow, DevUIAgenticServiceBean.class,
                        DevUIAgenticServiceBean.class.getMethod("single", String.class), "lc4j-agentic");
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException(e);
            }
            return workflow;
        }
    }

}
