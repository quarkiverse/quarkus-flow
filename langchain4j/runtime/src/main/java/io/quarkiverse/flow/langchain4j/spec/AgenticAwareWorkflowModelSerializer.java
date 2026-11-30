package io.quarkiverse.flow.langchain4j.spec;

import dev.langchain4j.agentic.scope.AgenticScopeSerializer;
import dev.langchain4j.agentic.scope.DefaultAgenticScope;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

public class AgenticAwareWorkflowModelSerializer extends ValueSerializer<AgenticAwareWorkflowModel> {

    @Override
    public void serialize(AgenticAwareWorkflowModel value, JsonGenerator gen, SerializationContext provider) {
        gen.writeString(AgenticScopeSerializer.toJson(value.as(DefaultAgenticScope.class)
                .orElseThrow(() -> new UnsupportedOperationException("Model cannot be converted to DefaultAgenticScope"))));
    }
}
