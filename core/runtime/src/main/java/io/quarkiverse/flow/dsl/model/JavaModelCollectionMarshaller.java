package io.quarkiverse.flow.dsl.model;

import java.util.Collection;

import cloud.openworkflow.sdk.impl.marshaller.CustomObjectMarshaller;
import cloud.openworkflow.sdk.impl.marshaller.WorkflowInputBuffer;
import cloud.openworkflow.sdk.impl.marshaller.WorkflowOutputBuffer;

public class JavaModelCollectionMarshaller implements CustomObjectMarshaller<JavaModelCollection> {

    @Override
    public void write(WorkflowOutputBuffer buffer, JavaModelCollection object) {
        buffer.writeObject(object.asJavaObject());
    }

    @Override
    public JavaModelCollection read(
            WorkflowInputBuffer buffer, Class<? extends JavaModelCollection> clazz) {
        return new JavaModelCollection((Collection<?>) buffer.readObject());
    }

    @Override
    public Class<JavaModelCollection> getObjectClass() {
        return JavaModelCollection.class;
    }

    @Override
    public int priority() {
        return Integer.MAX_VALUE;
    }
}
