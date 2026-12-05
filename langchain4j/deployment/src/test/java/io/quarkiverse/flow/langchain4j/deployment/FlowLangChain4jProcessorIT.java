package io.quarkiverse.flow.langchain4j.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkiverse.flow.internal.WorkflowNameUtils;
import io.quarkiverse.flow.langchain4j.Agents;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.test.QuarkusExtensionTest;

public class FlowLangChain4jProcessorIT {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(Agents.class)
                    .addAsResource(new StringAsset("quarkus.http.test-port=0"), "application.properties"));

    @Test
    void shouldCreateCompleteDefinition() {
        InstanceHandle<Agents.StoryCreatorWithConfigurableStyleEditor> creatorInstance = Arc.container()
                .instance(Agents.StoryCreatorWithConfigurableStyleEditor.class);
        assertThat(creatorInstance.isAvailable()).isTrue();

        Agents.StoryCreatorWithConfigurableStyleEditor writer = creatorInstance.get();
        String story = writer.write("dragons", "drama", "girls");
        assertThat(story).isNotEmpty();

        WorkflowDefinitionId expectedId = WorkflowNameUtils.newId(Agents.StoryCreatorWithConfigurableStyleEditor.class);
        WorkflowApplication app = Arc.container().instance(WorkflowApplication.class).get();
        WorkflowDefinition definition = app.workflowDefinitions().get(expectedId);
        assertThat(definition).isNotNull();
        assertThat(definition.workflow().getDo()).isNotEmpty();
    }

}
