package io.quarkiverse.flow.devui;

import io.quarkiverse.flow.devui.FlowInstance.LifecycleEventSummary;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

public class FlowInstanceSerializer extends ValueSerializer<FlowInstance> {

    @Override
    public void serialize(FlowInstance value, JsonGenerator gen, SerializationContext provider) {
        gen.writeStartObject();

        gen.writeStringProperty("instanceId", value.getInstanceId());
        gen.writeStringProperty("workflowNamespace", value.getWorkflowNamespace());
        gen.writeStringProperty("workflowName", value.getWorkflowName());
        gen.writeStringProperty("workflowVersion", value.getWorkflowVersion());
        gen.writeStringProperty("status", value.getStatus().name());
        gen.writeNumberProperty("startTime", value.getStartTime().toEpochMilli());
        gen.writeNumberProperty("lastUpdateTime", value.getLastUpdateTime().toEpochMilli());

        if (value.getEndTime() != null) {
            gen.writeNumberProperty("endTime", value.getEndTime().toEpochMilli());
        } else {
            gen.writeNullProperty("endTime");
        }

        if (value.getErrorCode() != null) {
            gen.writeStringProperty("errorCode", value.getErrorCode());
        } else {
            gen.writeNullProperty("errorCode");
        }

        if (value.getErrorMessage() != null) {
            gen.writeStringProperty("errorMessage", value.getErrorMessage());
        } else {
            gen.writeNullProperty("errorMessage");
        }

        if (value.getInput() != null) {
            gen.writePOJOProperty("input", value.getInput());
        } else {
            gen.writeNullProperty("input");
        }

        if (value.getOutput() != null) {
            gen.writePOJOProperty("output", value.getOutput());
        } else {
            gen.writeNullProperty("output");
        }

        // Serialize history
        gen.writeArrayPropertyStart("history");
        for (LifecycleEventSummary event : value.getHistory()) {
            gen.writeStartObject();
            gen.writeStringProperty("type", event.type());
            if (event.taskName() != null) {
                gen.writeStringProperty("taskName", event.taskName());
            } else {
                gen.writeNullProperty("taskName");
            }
            gen.writeNumberProperty("timestamp", event.timestamp().toEpochMilli());
            if (event.details() != null) {
                gen.writeStringProperty("details", event.details());
            } else {
                gen.writeNullProperty("details");
            }
            gen.writeEndObject();
        }
        gen.writeEndArray();

        gen.writeEndObject();
    }

}
