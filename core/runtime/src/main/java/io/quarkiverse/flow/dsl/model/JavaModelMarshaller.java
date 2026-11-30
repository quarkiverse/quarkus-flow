package io.quarkiverse.flow.dsl.model;

import cloud.openworkflow.sdk.impl.marshaller.CustomObjectMarshaller;
import cloud.openworkflow.sdk.impl.marshaller.WorkflowInputBuffer;
import cloud.openworkflow.sdk.impl.marshaller.WorkflowOutputBuffer;

public class JavaModelMarshaller implements CustomObjectMarshaller<JavaModel> {

    @Override
    public void write(WorkflowOutputBuffer buffer, JavaModel object) {
        buffer.writeObject(object.asJavaObject());
    }

    @Override
    public JavaModel read(WorkflowInputBuffer buffer, Class<? extends JavaModel> clazz) {
        return new JavaModel(buffer.readObject());
    }

    @Override
    public Class<JavaModel> getObjectClass() {
        return JavaModel.class;
    }

    @Override
    public int priority() {
        return Integer.MAX_VALUE;
    }
}
