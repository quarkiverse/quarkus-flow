package io.quarkiverse.flow.providers;

import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Predicate;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.ConfigProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContextData;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ClientInterceptors;
import io.grpc.MethodDescriptor;
import io.grpc.internal.SerializingExecutor;
import io.quarkiverse.flow.config.ClientConfigCascade;
import io.quarkiverse.flow.config.ClientNamingConvention;
import io.quarkiverse.flow.config.FlowGrpcConfig;
import io.quarkiverse.flow.recorders.WorkflowApplicationBuilderCustomizer;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InjectableInstance;
import io.quarkus.arc.Unremovable;
import io.quarkus.grpc.GrpcClient;
import io.smallrye.config.SmallRyeConfig;

@ApplicationScoped
@Unremovable
public class GrpcChannelProvider implements WorkflowApplicationBuilderCustomizer {

    static final String GRPC_CHANNEL_PROVIDER_KEY = "grpcChannelProvider";

    static final String DEFAULT_CHANNEL_NAME = "flowGrpc";

    private static final Logger LOG = LoggerFactory.getLogger(GrpcChannelProvider.class);

    /**
     * Quarkus gRPC clients are backed by Vert.x, whose {@code ClientCall} dispatches each listener callback
     * to {@link CallOptions#getExecutor()} as an independent task. With a multi-threaded executor (as the SDK
     * provides) {@code onClose} may run before {@code onMessage}, dropping the response. Wrapping the executor
     * in a {@link SerializingExecutor} (the same one grpc-java's own {@code ClientCallImpl} uses) restores the
     * ordering guaranteed by grpc-java.
     */
    private static final ClientInterceptor SEQUENTIAL_CALLBACKS = new ClientInterceptor() {
        @Override
        public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(MethodDescriptor<ReqT, RespT> method,
                CallOptions callOptions, Channel next) {
            Executor executor = callOptions.getExecutor();
            return next.newCall(method, executor == null ? callOptions
                    : callOptions.withExecutor(new SerializingExecutor(executor)));
        }
    };

    private final FlowGrpcConfig config = ConfigProvider.getConfig()
            .unwrap(SmallRyeConfig.class)
            .getConfigMapping(FlowGrpcConfig.class);

    @Override
    public void customize(WorkflowApplication.Builder builder) {
        LOG.info("Flow: Registering gRPC channel provider (Quarkus named client routing)");
        builder.withAdditionalObject(GRPC_CHANNEL_PROVIDER_KEY, this::channelFor);
    }

    private Channel channelFor(WorkflowContextData workflowContextData, TaskContextData taskContextData) {
        WorkflowDefinitionId id = workflowContextData.definition().id();
        String taskName = taskContextData.taskName();
        return getNamedChannel(resolveClientName(id, taskName));
    }

    private String resolveClientName(WorkflowDefinitionId workflowId, String taskName) {
        return resolveClientName(config.client(), this::channelExists, workflowId, taskName);
    }

    static String resolveClientName(Map<String, FlowGrpcConfig.ClientOverrideConfig> overrides,
            Predicate<String> channelExists, WorkflowDefinitionId workflowId, String taskName) {

        // 6-level cascade (task full → task medium → task short → workflow full → workflow medium → workflow short)
        String cascadeResult = ClientConfigCascade.resolve(key -> overrideName(overrides, key), workflowId, taskName);
        if (cascadeResult != null) {
            return cascadeResult;
        }

        // gRPC-specific: default channel
        if (channelExists.test(DEFAULT_CHANNEL_NAME)) {
            return DEFAULT_CHANNEL_NAME;
        }

        // SDK fallback
        LOG.debug("No Quarkus gRPC client configured for workflow '{}'; SDK will use its default channel",
                ClientNamingConvention.workflowKeyFull(workflowId));
        return null;
    }

    private static String overrideName(Map<String, FlowGrpcConfig.ClientOverrideConfig> overrides, String key) {
        FlowGrpcConfig.ClientOverrideConfig override = overrides.get(key);
        if (override != null && override.name().isPresent()) {
            return override.name().get();
        }
        return null;
    }

    private boolean channelExists(String name) {
        return Arc.container().select(Channel.class, GrpcClient.Literal.of(name)).isResolvable();
    }

    private Channel getNamedChannel(String name) {
        if (name == null) {
            return null;
        }
        InjectableInstance<? extends Channel> instance = Arc.container()
                .select(Channel.class, GrpcClient.Literal.of(name));
        if (instance.isResolvable()) {
            LOG.debug("Resolved named gRPC channel '{}' from Quarkus CDI", name);
            return ClientInterceptors.intercept(instance.get(), SEQUENTIAL_CALLBACKS);
        } else {
            LOG.warn("Could not resolve named gRPC channel '{}'. Available instances are {}", name,
                    instance.listActive());
            return null;
        }
    }
}
