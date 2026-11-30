package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.jackson.OutputAsMixIn;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

@JsonSerialize(using = FuncOutputAsSerializer.class)
@JsonDeserialize(using = FuncOutputAsDeserializer.class)
public abstract class FuncOutputAsMixIn extends OutputAsMixIn {
}
