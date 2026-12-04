package io.quarkiverse.flow.langchain4j.spec;

import cloud.openworkflow.sdk.impl.jackson.JsonUtils;
import cloud.openworkflow.sdk.impl.marshaller.CustomObjectMarshaller;
import cloud.openworkflow.sdk.impl.marshaller.WorkflowInputBuffer;
import cloud.openworkflow.sdk.impl.marshaller.WorkflowOutputBuffer;

public class AgenticAwareWorkflowModelMarshaller implements CustomObjectMarshaller<AgenticAwareWorkflowModel> {

    @Override
    public void write(WorkflowOutputBuffer buffer, AgenticAwareWorkflowModel value) {
        buffer.writeBytes(JsonUtils.mapper().writeValueAsBytes(value));
    }

    @Override
    public AgenticAwareWorkflowModel read(WorkflowInputBuffer buffer, Class<? extends AgenticAwareWorkflowModel> clazz) {
        return JsonUtils.mapper().readValue(buffer.readBytes(), clazz);
    }

    @Override
    public Class<AgenticAwareWorkflowModel> getObjectClass() {
        return AgenticAwareWorkflowModel.class;
    }
}
