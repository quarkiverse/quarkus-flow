package io.quarkiverse.flow.dsl;

import cloud.openworkflow.sdk.api.types.CallOpenAPI;
import cloud.openworkflow.sdk.api.types.OpenAPIArguments;
import cloud.openworkflow.sdk.api.types.WithOpenAPIParameters;
import cloud.openworkflow.sdk.fluent.spec.TaskBaseBuilder;
import cloud.openworkflow.sdk.fluent.spec.spi.CallOpenAPITaskFluent;
import io.quarkiverse.flow.dsl.spi.ConditionalTaskBuilder;
import io.quarkiverse.flow.dsl.spi.FuncTaskTransformations;

public class FuncCallOpenAPITaskBuilder extends TaskBaseBuilder<FuncCallOpenAPITaskBuilder>
        implements CallOpenAPITaskFluent<FuncCallOpenAPITaskBuilder>,
        FuncTaskTransformations<FuncCallOpenAPITaskBuilder>,
        ConditionalTaskBuilder<FuncCallOpenAPITaskBuilder> {

    FuncCallOpenAPITaskBuilder() {
        final CallOpenAPI callOpenAPI = new CallOpenAPI();
        callOpenAPI.setWith(new OpenAPIArguments().withParameters(new WithOpenAPIParameters()));
        super.setTask(callOpenAPI);
    }

    @Override
    public FuncCallOpenAPITaskBuilder self() {
        return this;
    }
}
