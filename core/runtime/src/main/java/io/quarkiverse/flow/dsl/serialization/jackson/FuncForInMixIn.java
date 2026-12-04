package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.jackson.ForInMixIn;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

@JsonSerialize(using = FuncForInSerializer.class)
@JsonDeserialize(using = FuncForInDeserializer.class)
public abstract class FuncForInMixIn extends ForInMixIn {
}
