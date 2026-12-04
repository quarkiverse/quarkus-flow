package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.jackson.OutputAsMixIn;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

@JsonSerialize(using = FuncInputFromSerializer.class)
@JsonDeserialize(using = FuncInputFromDeserializer.class)
public abstract class FuncInputFromMixIn extends OutputAsMixIn {
}
