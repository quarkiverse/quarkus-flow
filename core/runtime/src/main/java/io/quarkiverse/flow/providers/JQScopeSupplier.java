package io.quarkiverse.flow.providers;

import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.quarkiverse.jackson.jq.EnvironmentBuilderFactory;
import net.thisptr.jackson.jq.v2.core.EnvironmentBuilder;
import tools.jackson.databind.JsonNode;

@Singleton
public class JQScopeSupplier implements Supplier<EnvironmentBuilder<JsonNode>> {

    @Inject
    EnvironmentBuilderFactory env; // provided by quarkus-jackson-jq

    @Override
    public EnvironmentBuilder<JsonNode> get() {
        return env.newBuilder();
    }
}
