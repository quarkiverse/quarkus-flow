package io.quarkiverse.flow.providers;

import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import net.thisptr.jackson.jq.v2.core.Environment;
import net.thisptr.jackson.jq.v2.core.EnvironmentBuilder;
import tools.jackson.databind.JsonNode;

/**
 * Supplies a fresh {@link EnvironmentBuilder} configured with the JSON provider and JQ version
 * of the {@link Environment} provided by the {@code quarkus-jackson-jq} extension.
 *
 * <p>
 * A new builder is returned on every call because the SDK mutates it (declaring the workflow
 * variables) before building the environment used to compile each expression.
 */
@Singleton
public class JQScopeSupplier implements Supplier<EnvironmentBuilder<JsonNode>> {

    @Inject
    Environment<JsonNode> env; // provided by quarkus-jackson-jq

    @Override
    public EnvironmentBuilder<JsonNode> get() {
        return EnvironmentBuilder.withDefaultLoaders(env.getJsonProvider(), env.getJqVersion(),
                Thread.currentThread().getContextClassLoader());
    }

}
