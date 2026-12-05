package io.quarkiverse.flow.dsl.types;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModelFactory;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.events.CloudEventAttrPredicate;
import cloud.openworkflow.sdk.impl.events.DefaultCloudEventPredicate;
import cloud.openworkflow.sdk.impl.expressions.ExpressionDescriptor;
import io.cloudevents.CloudEvent;

public class FuncCloudEventPredicate extends DefaultCloudEventPredicate {

    private final CloudEventAttrPredicate<CloudEvent> envelopePredicate;

    public FuncCloudEventPredicate(EventPropertiesPredicate properties, WorkflowApplication app) {
        super(properties, app);
        Object envelopePredObj = properties.getFilterPredicate();
        this.envelopePredicate = envelopePredObj == null
                ? isTrue()
                : fromCloudEvent(
                        app.modelFactory(),
                        app.expressionFactory()
                                .buildPredicate(new ExpressionDescriptor(null, envelopePredObj)));
    }

    private CloudEventAttrPredicate<CloudEvent> fromCloudEvent(
            WorkflowModelFactory workflowModelFactory, WorkflowPredicate filter) {
        return (e, w, t) -> filter.test(w, t, workflowModelFactory.from(e));
    }

    @Override
    public boolean test(CloudEvent event, WorkflowContext workflow, TaskContext task) {
        return envelopePredicate.test(event, workflow, task) && super.test(event, workflow, task);
    }
}
