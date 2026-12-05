package io.quarkiverse.flow.dsl;

import cloud.openworkflow.sdk.api.types.CallHTTP;
import cloud.openworkflow.sdk.api.types.HTTPArguments;
import cloud.openworkflow.sdk.fluent.spec.TaskBaseBuilder;
import cloud.openworkflow.sdk.fluent.spec.spi.CallHttpTaskFluent;
import io.quarkiverse.flow.dsl.spi.ConditionalTaskBuilder;
import io.quarkiverse.flow.dsl.spi.FuncTaskTransformations;

public class FuncCallHttpTaskBuilder extends TaskBaseBuilder<FuncCallHttpTaskBuilder>
        implements CallHttpTaskFluent<FuncCallHttpTaskBuilder>,
        FuncTaskTransformations<FuncCallHttpTaskBuilder>,
        ConditionalTaskBuilder<FuncCallHttpTaskBuilder> {

    FuncCallHttpTaskBuilder() {
        super.setTask(new CallHTTP().withWith(new HTTPArguments()));
    }

    @Override
    public FuncCallHttpTaskBuilder self() {
        return this;
    }
}
