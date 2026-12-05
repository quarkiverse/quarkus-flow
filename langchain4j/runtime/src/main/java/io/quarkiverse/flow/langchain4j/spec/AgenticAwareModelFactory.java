package io.quarkiverse.flow.langchain4j.spec;

import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.model.jackson.JacksonModel;
import cloud.openworkflow.sdk.impl.model.jackson.JacksonModelFactory;
import dev.langchain4j.agentic.scope.AgenticScope;

/**
 * WorkflowModelFactory that is AgenticScope-aware.
 * <p>
 * It wraps the default Jackson-based WorkflowModelFactory and only
 * intercepts LangChain4j AgenticScope inputs. Everything else is
 * delegated untouched.
 */
public class AgenticAwareModelFactory extends JacksonModelFactory {

    @Override
    public WorkflowModel fromOther(Object obj) {
        // Only intercept AgenticScope; everything else uses the parent's behavior
        // Delegate model is built from the *state* (Map) of the scope
        return obj instanceof AgenticScope scope ? new AgenticAwareWorkflowModel(scope, (JacksonModel) from(scope.state()))
                : super.fromOther(obj);
    }

    @Override
    public int priority() {
        return DEFAULT_PRIORITY - 1;
    }
}
