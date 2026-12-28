package io.quarkiverse.flow.config;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

@ConfigGroup
public interface FlowDevUIBackendConfig {

    StorageConfig storage();

    @ConfigGroup
    interface StorageConfig {

        /**
         * Whether the Dev UI records the workflow instances and their task runs, payloads included.
         * <p>
         * Only applies in dev mode. The 100 most recent instances of each workflow are kept in memory until the
         * application restarts.
         */
        @WithDefault("true")
        boolean enabled();
    }
}
