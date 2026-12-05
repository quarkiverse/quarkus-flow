package io.quarkiverse.flow.dsl.spi;

import cloud.openworkflow.sdk.api.types.TaskBase;
import io.quarkiverse.flow.dsl.types.utils.TypesUtils;

class ConditionalTaskBuilderHelper {

    private ConditionalTaskBuilderHelper() {
    }

    static void setMetadata(TaskBase task, Object predicate) {
        TypesUtils.initMetadata(task).setAdditionalProperty(TypesUtils.IF_PREDICATE, predicate);
    }
}
