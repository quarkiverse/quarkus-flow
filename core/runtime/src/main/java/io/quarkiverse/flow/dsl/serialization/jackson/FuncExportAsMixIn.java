package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.jackson.OutputAsMixIn;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

@JsonSerialize(using = FuncExportAsSerializer.class)
@JsonDeserialize(using = FuncExportAsDeserializer.class)
public abstract class FuncExportAsMixIn extends OutputAsMixIn {
}
