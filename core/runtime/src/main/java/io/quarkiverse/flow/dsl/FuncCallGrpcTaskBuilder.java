package io.quarkiverse.flow.dsl;

import cloud.openworkflow.sdk.api.types.CallGRPC;
import cloud.openworkflow.sdk.api.types.GRPCArguments;
import cloud.openworkflow.sdk.fluent.spec.TaskBaseBuilder;
import cloud.openworkflow.sdk.fluent.spec.spi.CallGrpcTaskFluent;
import io.quarkiverse.flow.dsl.spi.ConditionalTaskBuilder;
import io.quarkiverse.flow.dsl.spi.FuncTaskTransformations;

public class FuncCallGrpcTaskBuilder extends TaskBaseBuilder<FuncCallGrpcTaskBuilder>
        implements CallGrpcTaskFluent<FuncCallGrpcTaskBuilder>,
        FuncTaskTransformations<FuncCallGrpcTaskBuilder>,
        ConditionalTaskBuilder<FuncCallGrpcTaskBuilder> {

    FuncCallGrpcTaskBuilder() {
        final CallGRPC callGRPC = new CallGRPC();
        callGRPC.setWith(new GRPCArguments());
        super.setTask(callGRPC);
    }

    @Override
    public FuncCallGrpcTaskBuilder self() {
        return this;
    }
}
