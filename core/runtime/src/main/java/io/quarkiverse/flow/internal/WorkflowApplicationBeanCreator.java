package io.quarkiverse.flow.internal;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import io.quarkiverse.flow.recorders.WorkflowApplicationCreator;
import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.BeanDestroyer;
import io.quarkus.arc.SyntheticCreationalContext;

public class WorkflowApplicationBeanCreator implements BeanCreator<WorkflowApplication>, BeanDestroyer<WorkflowApplication> {

    @Override
    public WorkflowApplication create(SyntheticCreationalContext<WorkflowApplication> context) {
        return context.getInjectedReference(WorkflowApplicationCreator.class).create();
    }

    @Override
    public void destroy(WorkflowApplication application, SyntheticCreationalContext<WorkflowApplication> context) {
        application.close();
    }
}
