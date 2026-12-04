package io.quarkiverse.flow.providers;

import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import net.thisptr.jackson.jq.v2.core.Environment;
import tools.jackson.databind.JsonNode;

@Singleton
public class JQScopeSupplier implements Supplier<Environment<JsonNode>> {

    @Inject
    Environment<JsonNode> env; // provided by quarkus-jackson-jq

    @Override
    public Environment<JsonNode> get() {
        return env;
    }

}
