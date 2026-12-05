package io.quarkiverse.flow.langchain4j.spec;

import dev.langchain4j.agentic.scope.AgenticScopeSerializer;
import dev.langchain4j.agentic.scope.DefaultAgenticScope;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class AgenticAwareWorkflowModelDeserializer extends ValueDeserializer<AgenticAwareWorkflowModel> {

    private final AgenticAwareModelFactory factory;

    public AgenticAwareWorkflowModelDeserializer() {
        this.factory = new AgenticAwareModelFactory();
    }

    public Class<?> handledType() {
        return AgenticAwareWorkflowModel.class;
    }

    @Override
    public AgenticAwareWorkflowModel deserialize(JsonParser parser, DeserializationContext ctxt) {
        DefaultAgenticScope scope = AgenticScopeSerializer.fromJson(parser.getValueAsString());
        return (AgenticAwareWorkflowModel) factory.fromOther(scope);
    }
}
