package io.quarkiverse.flow.config;

import java.util.Map;

import io.quarkus.runtime.annotations.ConfigDocMapKey;
import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;

/**
 * Build-time configuration of the Quarkus Flow HTTP clients.
 * <p>
 * Shares the {@code quarkus.flow.http.client} prefix with the runtime {@link FlowHttpConfig}. The values are fixed at
 * build time because they reference classes that must be kept and validated by the build.
 */
@ConfigMapping(prefix = FlowHttpConfig.PREFIX)
@ConfigRoot(phase = ConfigPhase.BUILD_AND_RUN_TIME_FIXED)
public interface FlowHttpBuildConfig extends HttpClientBuildConfig {

    /**
     * Build-time configuration of the named HTTP clients, keyed by client name.
     *
     * <pre>
     * quarkus.flow.http.client.named.aws.providers = org.acme.AwsSigV4ClientFilter
     * </pre>
     */
    @ConfigDocMapKey("client-name")
    Map<String, HttpClientBuildConfig> named();
}
