package io.quarkiverse.flow.recorders;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.ConfigProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.types.CallHTTP;
import cloud.openworkflow.sdk.api.types.CallOpenAPI;
import cloud.openworkflow.sdk.api.types.TaskBase;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowApplication.Builder;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.config.ConfigManager;
import cloud.openworkflow.sdk.impl.config.SecretManager;
import cloud.openworkflow.sdk.impl.events.EventConsumer;
import cloud.openworkflow.sdk.impl.events.EventPublisher;
import cloud.openworkflow.sdk.impl.executors.CallableTask;
import cloud.openworkflow.sdk.impl.executors.CallableTaskProxyBuilder;
import cloud.openworkflow.sdk.impl.jakarta.http.JakartaTransportFactory;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionCompletableListener;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import cloud.openworkflow.sdk.impl.model.jackson.JacksonModelFactory;
import io.quarkiverse.flow.config.FlowBuildConfig;
import io.quarkiverse.flow.config.FlowRuntimeConfig;
import io.quarkiverse.flow.config.FlowTracingConfig;
import io.quarkiverse.flow.dsl.model.JavaModelFactory;
import io.quarkiverse.flow.internal.FlowTraceProvider;
import io.quarkiverse.flow.internal.NoOpScheduler;
import io.quarkiverse.flow.internal.NoOpSchemaValidatorFactory;
import io.quarkiverse.flow.metrics.MicrometerExecutionListener;
import io.quarkiverse.flow.providers.CredentialsProviderSecretManager;
import io.quarkiverse.flow.providers.FaultToleranceProvider;
import io.quarkiverse.flow.providers.HttpClientProvider;
import io.quarkiverse.flow.providers.JQScopeSupplier;
import io.quarkiverse.flow.providers.MetadataPropagationRequestDecorator;
import io.quarkiverse.flow.providers.PrioritizedJQExpressionFactory;
import io.quarkiverse.flow.providers.QuarkusManagedExecutorServiceFactory;
import io.quarkiverse.flow.providers.WorkflowTaskContext;
import io.quarkiverse.flow.structuredlogging.StructuredLoggingListener;
import io.quarkiverse.flow.tracing.FlowObservabilityListener;
import io.quarkiverse.flow.tracing.TraceLoggerExecutionListener;
import io.quarkus.runtime.LaunchMode;
import io.smallrye.faulttolerance.api.TypedGuard;

@Singleton
public class WorkflowApplicationCreator {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowApplicationCreator.class);

    @Inject
    QuarkusManagedExecutorServiceFactory executorServiceFactory;

    @Inject
    JQScopeSupplier jqScopeSupplier;

    @Inject
    HttpClientProvider httpClientProvider;

    @Inject
    FaultToleranceProvider faultToleranceProvider;

    @Inject
    @Any
    Instance<WorkflowExecutionListener> executionListeners;

    @Inject
    @Any
    Instance<WorkflowExecutionCompletableListener> completableListeners;

    @Inject
    @Any
    Instance<EventConsumer<?, ?>> eventConsumers;

    @Inject
    @Any
    Instance<EventPublisher> eventPublishers;

    @Inject
    @Any
    Instance<SecretManager> secretManagers;

    @Inject
    @Any
    Instance<ConfigManager> configManagers;

    @Inject
    Instance<MicrometerExecutionListener> micrometerListeners;

    @Inject
    Instance<FlowTraceProvider> traceProviders;

    @Inject
    Instance<StructuredLoggingListener> structuredLoggingListeners;

    @Inject
    @Any
    Instance<WorkflowApplicationBuilderCustomizer> customizers;

    @Inject
    LaunchMode launchMode;

    @Inject
    NoOpScheduler scheduler;

    @Inject
    FlowRuntimeConfig flowRuntimeConfig;

    @Inject
    FlowBuildConfig flowBuildConfig;

    @Inject
    FlowTracingConfig flowTracingConfig;

    public WorkflowApplication create() {
        final Builder builder = WorkflowApplication.builder();
        injectObservabilityListener(builder);

        builder.withContextFactory(new JavaModelFactory()).withModelFactory(new JacksonModelFactory());
        builder.withScheduler(scheduler);
        builder.withAllowedCommands(flowBuildConfig.run().shell().allowedCommands().orElse(new ArrayList<>()));

        injectAppId(builder);
        injectExecutorServiceFactory(builder);
        injectJQExpressionFactory(builder);
        injectEventConsumers(builder);
        injectEventPublishers(builder);
        injectSecretManager(builder);
        injectConfigManager(builder);
        injectHttpClientProvider(builder);
        injectMicrometerListener(builder);
        injectFaultTolerance(builder);
        injectCustomListeners(builder);
        injectSchemaValidation(builder);

        customizers.stream().forEachOrdered(customizer -> customizer.customize(builder));

        return builder.build();
    }

    private void injectAppId(final Builder builder) {
        ConfigProvider.getConfig().getOptionalValue("quarkus.application.name", String.class).ifPresent(builder::withId);
    }

    private void injectExecutorServiceFactory(Builder builder) {
        builder.withExecutorFactory(executorServiceFactory);
        LOG.debug("Flow: Bound ExecutorServiceFactory bean: {}", executorServiceFactory.getClass().getName());
    }

    /**
     * Registers tracing and lifecycle logging as one listener, so log lines see the span of their event (see
     * {@link FlowObservabilityListener}).
     */
    private void injectObservabilityListener(Builder builder) {
        List<WorkflowExecutionListener> loggers = new ArrayList<>();
        if (flowTracingConfig.enabled().orElse(launchMode.isDevOrTest())) {
            LOG.debug("Flow: Tracing enabled");
            loggers.add(new TraceLoggerExecutionListener());
        }
        if (structuredLoggingListeners.isResolvable()) {
            loggers.add(structuredLoggingListeners.get());
        }
        FlowTraceProvider traceProvider = traceProviders.isResolvable() ? traceProviders.get()
                : null;
        FlowObservabilityListener listener = new FlowObservabilityListener(traceProvider, loggers);
        if (!listener.isEmpty()) {
            builder.withListener(listener);
            LOG.debug("Flow: Bound FlowObservabilityListener with trace provider: {}, loggers: {}",
                    traceProvider == null ? "none" : traceProvider.getClass().getName(), loggers.size());
        }
    }

    private void injectCustomListeners(Builder builder) {
        final Set<Class<?>> internalListeners = Set.of(
                TraceLoggerExecutionListener.class,
                MicrometerExecutionListener.class);

        executionListeners.stream()
                .filter(listener -> !internalListeners.contains(listener.getClass()))
                .filter(listener -> !(listener instanceof FlowTraceProvider)
                        && !(listener instanceof StructuredLoggingListener))
                .forEach(listener -> {
                    builder.withListener(listener);
                    LOG.debug("Flow: Bound WorkflowExecutionListener bean: {}", listener.getClass().getName());
                });

        completableListeners.stream()
                .forEach(listener -> {
                    builder.withListener(listener);
                    LOG.debug("Flow: Bound WorkflowExecutionCompletableListener bean: {}", listener.getClass().getName());
                });
    }

    private void injectEventConsumers(final Builder builder) {
        if (eventConsumers.isResolvable()) {
            EventConsumer<?, ?> consumer = eventConsumers.get();
            builder.withEventConsumer(consumer);
            LOG.debug("Flow: Bound EventConsumer bean: {}", consumer.getClass().getName());
        } else if (eventConsumers.isAmbiguous()) {
            throw new IllegalStateException(
                    "Multiple EventConsumer beans found. Provide exactly one, or configure selection.");
        } else {
            LOG.debug("Flow: No EventConsumer bean found; using default fallback.");
        }
    }

    private void injectEventPublishers(final Builder builder) {
        final List<EventPublisher> pubHandles = eventPublishers.stream().toList();
        if (!pubHandles.isEmpty()) {
            for (EventPublisher pub : pubHandles) {
                builder.withEventPublisher(pub);
            }
            LOG.debug("Flow: Bound {} EventPublisher bean(s): {}",
                    pubHandles.size(), pubHandles.stream()
                            .map(p -> p.getClass().getName())
                            .collect(Collectors.joining(", ")));
        } else {
            LOG.debug("Flow: No EventPublisher beans found; using default fallback.");
        }
    }

    private void injectSecretManager(final Builder builder) {
        List<SecretManager> managers = secretManagers.stream().toList();

        if (managers.isEmpty()) {
            LOG.debug("Flow: No SecretManager bean found; skipping so SDK can fall back to MicroProfile Config.");
            return;
        }

        List<SecretManager> usable = managers.stream()
                .filter(sm -> !(sm instanceof CredentialsProviderSecretManager)
                        || ((CredentialsProviderSecretManager) sm).hasAnyProviders())
                .sorted(Comparator.comparingInt(SecretManager::priority))
                .toList();

        if (usable.isEmpty()) {
            LOG.debug("Flow: SecretManager beans present but none usable (no CredentialsProvider available); " +
                    "skipping so SDK can fall back to MicroProfile Config.");
        } else {
            SecretManager chosen = usable.get(0);
            builder.withSecretManager(chosen);
            LOG.debug("Flow: SecretManager bound: {} (priority: {})",
                    chosen.getClass().getName(), chosen.priority());
        }
    }

    private void injectConfigManager(final Builder builder) {
        if (configManagers.isResolvable()) {
            ConfigManager configManager = configManagers.get();
            builder.withConfigManager(configManager);
            LOG.debug("Flow: Bound ConfigManager bean: {}", configManager.getClass().getName());
        } else if (configManagers.isAmbiguous()) {
            throw new IllegalStateException(
                    "Multiple ConfigManager beans found. Must exist only one in the classpath");
        } else {
            LOG.debug("Flow: No ConfigManager bean found; workflow runtime 'secrets' expression and definitions won't work.");
        }
    }

    private void injectHttpClientProvider(final Builder builder) {
        builder.withAdditionalObject(JakartaTransportFactory.HTTP_CLIENT_PROVIDER,
                ((workflowContextData, taskContextData) -> httpClientProvider.clientFor(workflowContextData.definition().id(),
                        taskContextData.taskName())));
        builder.withAdditionalObject(JakartaTransportFactory.HTTP_REQUEST_DECORATOR, ((workflowContextData,
                taskContextData) -> List.of(new MetadataPropagationRequestDecorator(workflowContextData, taskContextData))));
    }

    private void injectMicrometerListener(Builder builder) {
        if (micrometerListeners.isResolvable()) {
            builder.withListener(micrometerListeners.get());
        }
    }

    private void injectSchemaValidation(Builder builder) {
        if (!flowRuntimeConfig.validation().input().enabled()) {
            LOG.debug("Flow: Input schema validation disabled; using no-op SchemaValidatorFactory");
            builder.withSchemaValidatorFactory(new NoOpSchemaValidatorFactory());
        }
    }

    private void injectJQExpressionFactory(Builder builder) {
        builder.withExpressionFactory(new PrioritizedJQExpressionFactory(jqScopeSupplier));
    }

    private void injectFaultTolerance(Builder builder) {
        LOG.debug("Flow: Bound FaultToleranceProvider bean: {}", faultToleranceProvider.getClass().getName());
        builder.withCallableProxy(new CallableTaskProxyBuilder() {
            @Override
            public CallableTask build(CallableTask delegate) {
                return (workflowContext, taskContext, input) -> {
                    TypedGuard<CompletionStage<WorkflowModel>> guard = faultToleranceProvider
                            .guardFor(new WorkflowTaskContext(workflowContext.definition().id(),
                                    taskContext.taskName()));

                    return guard.get(() -> delegate.apply(workflowContext, taskContext, input)).toCompletableFuture();
                };
            }

            @Override
            public boolean accept(TaskBase taskBase) {
                return taskBase instanceof CallHTTP || taskBase instanceof CallOpenAPI;
            }
        });
    }
}
