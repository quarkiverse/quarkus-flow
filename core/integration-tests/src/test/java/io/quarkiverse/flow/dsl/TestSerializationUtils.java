package io.quarkiverse.flow.dsl;

import static cloud.openworkflow.sdk.api.WorkflowReader.validation;
import static cloud.openworkflow.sdk.api.WorkflowWriter.writeWorkflow;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.WorkflowFormat;
import cloud.openworkflow.sdk.api.types.Workflow;

class TestSerializationUtils {

    private static final Logger logger = LoggerFactory.getLogger(TestSerializationUtils.class);

    private TestSerializationUtils() {
    }

    static Workflow writeAndReadInMemory(Workflow workflow) throws IOException {
        return writeAndReadInMemory(writeAndReadInMemory(workflow, WorkflowFormat.YAML), WorkflowFormat.JSON);
    }

    private static Workflow writeAndReadInMemory(Workflow workflow, WorkflowFormat format) throws IOException {
        byte[] bytes;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            writeWorkflow(out, workflow, format);
            bytes = out.toByteArray();
        }
        if (logger.isTraceEnabled()) {
            logger.trace("Workflow string representation is {}", new String(bytes));
        }
        try (ByteArrayInputStream in = new ByteArrayInputStream(bytes)) {
            return validation().read(in, format);
        }
    }
}
