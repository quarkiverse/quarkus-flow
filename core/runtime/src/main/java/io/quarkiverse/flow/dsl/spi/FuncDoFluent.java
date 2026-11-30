package io.quarkiverse.flow.dsl.spi;

import java.util.function.Consumer;

import cloud.openworkflow.sdk.fluent.spec.WorkflowTaskBuilder;
import cloud.openworkflow.sdk.fluent.spec.spi.CallHttpFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.CallOpenAPIFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.EmitFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.ForEachFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.ForkFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.ListenFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.RaiseFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.SetFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.SwitchFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.TryCatchFluent;
import cloud.openworkflow.sdk.fluent.spec.spi.WorkflowFluent;
import io.quarkiverse.flow.dsl.FuncCallGrpcTaskBuilder;
import io.quarkiverse.flow.dsl.FuncCallHttpTaskBuilder;
import io.quarkiverse.flow.dsl.FuncCallOpenAPITaskBuilder;
import io.quarkiverse.flow.dsl.FuncCallTaskBuilder;
import io.quarkiverse.flow.dsl.FuncEmitTaskBuilder;
import io.quarkiverse.flow.dsl.FuncForTaskBuilder;
import io.quarkiverse.flow.dsl.FuncForkTaskBuilder;
import io.quarkiverse.flow.dsl.FuncListenTaskBuilder;
import io.quarkiverse.flow.dsl.FuncRaiseTaskBuilder;
import io.quarkiverse.flow.dsl.FuncSetTaskBuilder;
import io.quarkiverse.flow.dsl.FuncSwitchTaskBuilder;
import io.quarkiverse.flow.dsl.FuncTryTaskBuilder;

public interface FuncDoFluent<SELF extends FuncDoFluent<SELF>>
        extends SetFluent<FuncSetTaskBuilder, SELF>,
        EmitFluent<FuncEmitTaskBuilder, SELF>,
        ForEachFluent<FuncForTaskBuilder, SELF>,
        SwitchFluent<FuncSwitchTaskBuilder, SELF>,
        ForkFluent<FuncForkTaskBuilder, SELF>,
        ListenFluent<FuncListenTaskBuilder, SELF>,
        RaiseFluent<FuncRaiseTaskBuilder, SELF>,
        TryCatchFluent<FuncTryTaskBuilder, SELF>,
        CallFnFluent<FuncCallTaskBuilder, SELF>,
        CallHttpFluent<FuncCallHttpTaskBuilder, SELF>,
        CallOpenAPIFluent<FuncCallOpenAPITaskBuilder, SELF>,
        CallGrpcFluent<FuncCallGrpcTaskBuilder, SELF>,
        WorkflowFluent<WorkflowTaskBuilder, SELF> {

    default SELF subflow(String name, Consumer<WorkflowTaskBuilder> itemsConfigurer) {
        return this.workflow(name, itemsConfigurer);
    }

    default SELF subflow(Consumer<WorkflowTaskBuilder> itemsConfigurer) {
        return this.workflow(itemsConfigurer);
    }
}
