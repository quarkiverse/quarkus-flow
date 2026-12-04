package io.quarkiverse.flow.dsl.types;

import cloud.openworkflow.sdk.api.types.EventProperties;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.events.CloudEventPredicate;
import cloud.openworkflow.sdk.impl.events.CloudEventPredicateFactory;
import cloud.openworkflow.sdk.impl.events.DefaultCloudEventPredicate;

public class FuncCloudEventPredicateFactory implements CloudEventPredicateFactory {

    @Override
    public CloudEventPredicate build(WorkflowApplication appl, EventProperties props) {
        return props instanceof EventPropertiesPredicate funcProps
                ? new FuncCloudEventPredicate(funcProps, appl)
                : new DefaultCloudEventPredicate(props, appl);
    }
}
