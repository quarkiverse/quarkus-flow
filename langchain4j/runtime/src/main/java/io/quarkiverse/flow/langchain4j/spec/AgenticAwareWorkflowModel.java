package io.quarkiverse.flow.langchain4j.spec;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

import cloud.openworkflow.sdk.impl.AbstractWorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.jackson.JsonUtils;
import cloud.openworkflow.sdk.impl.model.jackson.JacksonModel;
import dev.langchain4j.agentic.scope.AgenticScope;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

@JsonSerialize(using = AgenticAwareWorkflowModelSerializer.class)
@JsonDeserialize(using = AgenticAwareWorkflowModelDeserializer.class)
public class AgenticAwareWorkflowModel extends AbstractWorkflowModel {

    private final AgenticScope agenticScope;
    private final JacksonModel delegate;

    public AgenticAwareWorkflowModel(AgenticScope agenticScope, JacksonModel delegate) {
        this.agenticScope = agenticScope;
        this.delegate = delegate;
    }

    protected <T> Optional<T> convert(Class<T> clazz) {
        if (agenticScope != null) {
            if (AgenticScope.class.isAssignableFrom(clazz)) {
                return Optional.of(clazz.cast(agenticScope));
            }

            Object state = agenticScope.state();
            if (state != null && state.getClass().isAssignableFrom(clazz)) {
                return Optional.of(clazz.cast(state));
            }

            if (JsonNode.class.isAssignableFrom(clazz)) {
                return Optional.of(clazz.cast(JsonUtils.fromValue(agenticScope.state())));
            }
        }
        return delegate.as(clazz);
    }

    @Override
    public Optional<Boolean> asBoolean() {
        return delegate.asBoolean();
    }

    @Override
    public Collection<WorkflowModel> asCollection() {
        return delegate.asCollection();
    }

    @Override
    public Optional<String> asText() {
        return delegate.asText();
    }

    @Override
    public Optional<OffsetDateTime> asDate() {
        return delegate.asDate();
    }

    @Override
    public Optional<Number> asNumber() {
        return delegate.asNumber();
    }

    @Override
    public Optional<Map<String, Object>> asMap() {
        return agenticScope != null ? Optional.of(agenticScope.state()) : delegate.asMap();
    }

    @Override
    public Object asJavaObject() {
        return agenticScope != null ? agenticScope : delegate.asJavaObject();
    }

    @Override
    public Class<?> objectClass() {
        return agenticScope != null ? AgenticScope.class : delegate.objectClass();
    }
}
