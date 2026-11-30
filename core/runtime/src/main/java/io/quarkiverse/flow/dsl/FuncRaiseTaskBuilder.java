package io.quarkiverse.flow.dsl;

import cloud.openworkflow.sdk.fluent.spec.BaseRaiseTaskBuilder;
import io.quarkiverse.flow.dsl.spi.ConditionalTaskBuilder;
import io.quarkiverse.flow.dsl.spi.FuncTaskTransformations;

public class FuncRaiseTaskBuilder extends BaseRaiseTaskBuilder<FuncRaiseTaskBuilder>
        implements FuncTaskTransformations<FuncRaiseTaskBuilder>,
        ConditionalTaskBuilder<FuncRaiseTaskBuilder> {

    FuncRaiseTaskBuilder() {
        super();
    }

    @Override
    protected FuncRaiseTaskBuilder self() {
        return this;
    }
}
