package io.quarkiverse.flow.langchain4j;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.impl.WorkflowApplication.Builder;
import io.quarkiverse.flow.langchain4j.spec.AgenticAwareModelFactory;
import io.quarkiverse.flow.recorders.WorkflowApplicationBuilderCustomizer;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class FlowLangChain4jApplicationBuilderCustomizer implements WorkflowApplicationBuilderCustomizer {

    @Override
    public void customize(Builder builder) {
        builder.withModelFactory(new AgenticAwareModelFactory());
    }
}
