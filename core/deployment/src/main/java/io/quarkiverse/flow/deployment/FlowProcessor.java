package io.quarkiverse.flow.deployment;

import static io.quarkiverse.flow.deployment.DotNames.CLIENT_REQUEST_FILTER;
import static io.quarkiverse.flow.deployment.DotNames.CLIENT_RESPONSE_FILTER;
import static io.quarkiverse.flow.deployment.FlowLoggingUtils.logWorkflowList;
import static io.quarkiverse.flow.deployment.WorkflowNamingConverter.generateFlowClassIdentifier;
import static io.quarkiverse.flow.deployment.WorkflowNamingConverter.namespaceToPackage;
import static io.quarkus.arc.processor.DotNames.SINGLETON;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.ws.rs.Priorities;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.zafarkhaja.semver.ParseException;
import com.github.zafarkhaja.semver.Version;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.events.EventConsumer;
import cloud.openworkflow.sdk.impl.events.EventPublisher;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionCompletableListener;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import io.quarkiverse.flow.config.FlowDefinitionsConfig;
import io.quarkiverse.flow.config.FlowHttpBuildConfig;
import io.quarkiverse.flow.customizer.ObjectMapperCloudEventCustomizer;
import io.quarkiverse.flow.health.WorkflowEngineHealthCheck;
import io.quarkiverse.flow.internal.NoOpScheduler;
import io.quarkiverse.flow.internal.SDKObjectMapperInitializer;
import io.quarkiverse.flow.internal.WorkflowApplicationBeanCreator;
import io.quarkiverse.flow.internal.WorkflowApplicationInitializer;
import io.quarkiverse.flow.internal.WorkflowDefinitionBeanCreators;
import io.quarkiverse.flow.internal.WorkflowNameUtils;
import io.quarkiverse.flow.internal.WorkflowRegistrarService;
import io.quarkiverse.flow.metrics.MicrometerExecutionListener;
import io.quarkiverse.flow.providers.CredentialsProviderSecretManager;
import io.quarkiverse.flow.providers.FaultToleranceProvider;
import io.quarkiverse.flow.providers.HttpClientProvider;
import io.quarkiverse.flow.providers.JQScopeSupplier;
import io.quarkiverse.flow.providers.MicroprofileConfigManager;
import io.quarkiverse.flow.providers.QuarkusManagedExecutorServiceFactory;
import io.quarkiverse.flow.providers.WorkflowExceptionMapper;
import io.quarkiverse.flow.recorders.WorkflowApplicationCreator;
import io.quarkiverse.flow.structuredlogging.StructuredLoggingListener;
import io.quarkus.arc.Unremovable;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.BeanContainerBuildItem;
import io.quarkus.arc.deployment.GeneratedBeanBuildItem;
import io.quarkus.arc.deployment.GeneratedBeanGizmoAdaptor;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem.ValidationErrorBuildItem;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.IsDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Consume;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.HotDeploymentWatchedFileBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.metrics.MetricsCapabilityBuildItem;
import io.quarkus.gizmo.ClassCreator;
import io.quarkus.gizmo.FieldCreator;
import io.quarkus.resteasy.reactive.spi.ExceptionMapperBuildItem;
import io.quarkus.runtime.metrics.MetricsFactory;
import io.smallrye.common.annotation.Identifier;

class FlowProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(FlowProcessor.class); // NEW

    private static final String FEATURE = "flow";

    private static final String ARC_STARTUP_EVENT_SERVICE = "io.quarkus.arc.startup-event";

    /**
     * Groups workflows by their versionless identifier (namespace:name) and selects
     * the workflow with the highest semantic version for each group.
     *
     * @param workflows List of discovered workflows from spec files
     * @return Map of versionless identifiers to their highest-version representative workflow
     */
    private static Map<String, DiscoveredWorkflowBuildItem> selectLatestVersionPerWorkflow(
            List<DiscoveredWorkflowBuildItem> workflows) {
        return workflows.stream()
                .collect(Collectors.toMap(
                        d -> WorkflowNameUtils.versionlessIdentifier(d.namespace(), d.name()),
                        d -> d,
                        (a, b) -> {
                            return tryParseSemver(a.version(), a).compareTo(tryParseSemver(b.version(), b)) >= 0 ? a : b;
                        }));
    }

    public static Version tryParseSemver(String semver, DiscoveredWorkflowBuildItem discoveredWorkflow) {
        try {
            return Version.parse(semver);
        } catch (IllegalArgumentException | ParseException e) {
            throw new IllegalArgumentException(
                    String.format("Invalid semantic version '%s' in workflow '%s:%s' (resource: %s). " +
                            "Expected format: MAJOR.MINOR.PATCH (e.g., '1.0.0')",
                            discoveredWorkflow.version(), discoveredWorkflow.namespace(), discoveredWorkflow.name(),
                            discoveredWorkflow.sourceResourcePath()),
                    e);
        }
    }

    private static SyntheticBeanBuildItem produceSyntheticWorkflowDefinitionBean(String identifier,
            DiscoveredWorkflowBuildItem workflow) {
        // Load workflow from classpath resource at runtime
        return SyntheticBeanBuildItem
                .configure(WorkflowDefinition.class)
                .scope(ApplicationScoped.class)
                .unremovable()
                .addQualifier().annotation(DotNames.IDENTIFIER)
                .addValue("value", identifier).done()
                .addInjectionPoint(ClassType.create(DotName.createSimple(WorkflowRegistrarService.class)))
                .creator(WorkflowDefinitionBeanCreators.FromResource.class)
                .param(WorkflowDefinitionBeanCreators.FromResource.RESOURCE_PATH, workflow.definitionResourcePath())
                .done();
    }

    /**
     * Produces a versionless {@code @Identifier("namespace:name")} synthetic bean that delegates
     * to the highest-semver versioned {@link WorkflowDefinition} bean.
     * <p>
     * An explicit injection point on the versioned bean is declared so CDI creates — and
     * registers into {@code WorkflowApplication} — the versioned bean before this one,
     * preventing any ordering / lookup-before-registration issues at startup.
     */
    private static SyntheticBeanBuildItem produceVersionlessSyntheticBean(String versionlessIdentifier,
            DiscoveredWorkflowBuildItem representative) {
        String versionedIdentifier = representative.specIdentifier();
        return SyntheticBeanBuildItem.configure(WorkflowDefinition.class)
                .scope(ApplicationScoped.class)
                .unremovable()
                .addQualifier().annotation(DotNames.IDENTIFIER)
                .addValue("value", versionlessIdentifier).done()
                .addInjectionPoint(
                        ClassType.create(DotName.createSimple(WorkflowDefinition.class)),
                        AnnotationInstance.builder(DotNames.IDENTIFIER).value(versionedIdentifier).build())
                .creator(WorkflowDefinitionBeanCreators.VersionlessDelegate.class)
                .param(WorkflowDefinitionBeanCreators.VersionlessDelegate.VERSIONED_IDENTIFIER, versionedIdentifier)
                .done();
    }

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    @BuildStep
    void keepAndReflectFlowDescriptors(
            List<DiscoveredWorkflowBuildItem> discoveredWorkflows,
            BuildProducer<UnremovableBeanBuildItem> keep) {

        if (discoveredWorkflows.isEmpty()) {
            return;
        }

        List<String> workflowClassNames = discoveredWorkflows.stream().filter(DiscoveredWorkflowBuildItem::fromSource)
                .map(DiscoveredWorkflowBuildItem::className)
                .distinct()
                .toList();

        // Keep producers from being removed
        keep.produce(UnremovableBeanBuildItem.beanClassNames(workflowClassNames.toArray(String[]::new)));
    }

    @BuildStep
    AdditionalBeanBuildItem registerRuntimeServices() {
        return AdditionalBeanBuildItem.builder()
                .addBeanClass(JQScopeSupplier.class)
                .addBeanClass(CredentialsProviderSecretManager.class)
                .addBeanClass(MicroprofileConfigManager.class)
                .addBeanClass(HttpClientProvider.class)
                .addBeanClass(FaultToleranceProvider.class)
                .addBeanClass(QuarkusManagedExecutorServiceFactory.class)
                .addBeanClass(WorkflowApplicationCreator.class)
                .addBeanClass(WorkflowApplicationInitializer.class)
                .addBeanClass(WorkflowRegistrarService.class)
                .addBeanClass(NoOpScheduler.class)
                .addBeanClass(ObjectMapperCloudEventCustomizer.class)
                .addBeanClass(WorkflowEngineHealthCheck.class)
                .addBeanClass(StructuredLoggingListener.class)
                .setUnremovable()
                .build();
    }

    @BuildStep
    UnremovableBeanBuildItem keepCustomEventAdapters() {
        return UnremovableBeanBuildItem.beanTypes(Set.of(
                DotName.createSimple(EventPublisher.class.getName()),
                DotName.createSimple(EventConsumer.class.getName())));
    }

    @BuildStep
    UnremovableBeanBuildItem keepCustomExecutionListeners() {
        return UnremovableBeanBuildItem.beanTypes(WorkflowExecutionListener.class, WorkflowExecutionCompletableListener.class);
    }

    /**
     * Keeps the filter beans listed in {@code quarkus.flow.http.client[.named.<name>].providers}: they are only referenced
     * from configuration, and {@code HttpClientProvider} resolves them from the container at runtime. Other unused
     * filter beans of the application are still removed.
     */
    @BuildStep
    void keepConfiguredHttpClientFilters(FlowHttpBuildConfig httpBuildConfig,
            BuildProducer<UnremovableBeanBuildItem> unremovable) {
        Set<String> providers = configuredHttpClientProviders(httpBuildConfig).values().stream()
                .flatMap(List::stream)
                .collect(Collectors.toSet());
        if (!providers.isEmpty()) {
            unremovable.produce(UnremovableBeanBuildItem.beanClassNames(providers));
        }
    }

    /**
     * Fails the build when a configured HTTP client provider is not a class bean implementing
     * {@code ClientRequestFilter} or {@code ClientResponseFilter}.
     */
    @BuildStep
    void validateHttpClientProviders(FlowHttpBuildConfig httpBuildConfig, ValidationPhaseBuildItem validationPhase,
            BuildProducer<ValidationErrorBuildItem> errors) {
        Set<DotName> filterTypes = Set.of(CLIENT_REQUEST_FILTER,
                CLIENT_RESPONSE_FILTER);
        configuredHttpClientProviders(httpBuildConfig).forEach((clientLabel, classNames) -> {
            for (String className : classNames) {
                boolean found = !validationPhase.getContext().beans().classBeans()
                        .filter(bean -> bean.getBeanClass().toString().equals(className))
                        .filter(bean -> bean.getTypes().stream().anyMatch(type -> filterTypes.contains(type.name())))
                        .isEmpty();
                if (!found) {
                    errors.produce(new ValidationErrorBuildItem(new IllegalStateException(
                            "Provider " + className + " of Flow HTTP client '" + clientLabel + "' is not a CDI bean "
                                    + "implementing ClientRequestFilter or ClientResponseFilter.")));
                }
            }
        });
    }

    /**
     * Configured providers per client label ({@code "default"} or the named-client name).
     */
    private static Map<String, List<String>> configuredHttpClientProviders(FlowHttpBuildConfig httpBuildConfig) {
        Map<String, List<String>> result = new HashMap<>();
        httpBuildConfig.providers().ifPresent(classNames -> result.put("default", classNames));
        httpBuildConfig.named().forEach((name, clientConfig) -> clientConfig.providers()
                .ifPresent(classNames -> result.put(name, classNames)));
        return result;
    }

    /**
     * Registers our default {@link WorkflowExceptionMapper} to the JAX-RS exception mappers.
     */
    @BuildStep
    void registerWorkflowExceptionMapper(BuildProducer<ExceptionMapperBuildItem> mappers) {
        mappers.produce(new ExceptionMapperBuildItem(
                WorkflowExceptionMapper.class.getName(),
                WorkflowException.class.getName(),
                Priorities.USER,
                true));
    }

    /**
     * Produce one WorkflowDefinition bean per discovered descriptor.
     * Each bean is qualified with @Identifier("<id>").
     */
    @BuildStep
    void produceWorkflowDefinitions(BuildProducer<SyntheticBeanBuildItem> beans,
            BuildProducer<FlowIdentifierBuildItem> identifiers,
            List<DiscoveredWorkflowBuildItem> discoveredWorkflows,
            FlowDefinitionsConfig flowDefinitionsConfig) {

        List<DiscoveredWorkflowBuildItem> fromSource = discoveredWorkflows.stream()
                .filter(DiscoveredWorkflowBuildItem::fromSource)
                .toList();
        for (DiscoveredWorkflowBuildItem d : fromSource) {
            produceWorkflowBeanFromSource(beans, identifiers, d);
        }

        List<DiscoveredWorkflowBuildItem> fromSpec = discoveredWorkflows.stream()
                .filter(DiscoveredWorkflowBuildItem::fromSpecFile)
                .toList();

        for (DiscoveredWorkflowBuildItem d : fromSpec) {
            produceVersionedWorkflowDefinitionBean(beans, identifiers, d, flowDefinitionsConfig);
        }

        if (flowDefinitionsConfig.namingStrategy() == FlowDefinitionsConfig.NamingStrategy.SPEC) {
            selectLatestVersionPerWorkflow(fromSpec)
                    .forEach((versionlessId, representative) -> {
                        String displayLabel = versionlessId + "  →  " + representative.specIdentifier() + " (latest)";
                        beans.produce(produceVersionlessSyntheticBean(versionlessId, representative));
                        identifiers.produce(new FlowIdentifierBuildItem(
                                Set.of(versionlessId),
                                Map.of(versionlessId, displayLabel)));
                    });
        }
    }

    private void produceWorkflowBeanFromSource(
            BuildProducer<SyntheticBeanBuildItem> beans, BuildProducer<FlowIdentifierBuildItem> identifiers,
            DiscoveredWorkflowBuildItem it) {
        beans.produce(SyntheticBeanBuildItem.configure(WorkflowDefinition.class)
                .scope(ApplicationScoped.class)
                .unremovable()
                .addQualifier().annotation(DotNames.IDENTIFIER).addValue("value", it.className()).done()
                .addInjectionPoint(ClassType.create(DotName.createSimple(it.className())),
                        AnnotationInstance.builder(DotName.createSimple(Any.class)).build())
                .addInjectionPoint(ClassType.create(DotName.createSimple(WorkflowRegistrarService.class)))
                .creator(WorkflowDefinitionBeanCreators.FromFlow.class)
                .param(WorkflowDefinitionBeanCreators.FromFlow.FLOW_CLASS_NAME, it.className())
                .done());
        identifiers.produce(new FlowIdentifierBuildItem(Set.of(it.className())));
    }

    private void produceVersionedWorkflowDefinitionBean(
            BuildProducer<SyntheticBeanBuildItem> beans, BuildProducer<FlowIdentifierBuildItem> identifiers,
            DiscoveredWorkflowBuildItem workflow, FlowDefinitionsConfig flowDefinitionsConfig) {

        String flowSubclassIdentifier = flowDefinitionsConfig.namespace().prefix()
                .map(fromConfig -> generateFlowClassIdentifier(workflow.workflowDefinitionId(), namespaceToPackage(fromConfig)))
                .orElse(generateFlowClassIdentifier(workflow.workflowDefinitionId(),
                        namespaceToPackage(workflow.workflowDefinitionId().namespace())));

        String identifier = flowDefinitionsConfig.namingStrategy() == FlowDefinitionsConfig.NamingStrategy.SPEC
                ? workflow.specIdentifier()
                : flowSubclassIdentifier;

        beans.produce(produceSyntheticWorkflowDefinitionBean(identifier, workflow));
        identifiers.produce(new FlowIdentifierBuildItem(Set.of(identifier)));
    }

    @BuildStep
    void produceGeneratedFlows(List<DiscoveredWorkflowBuildItem> workflows,
            BuildProducer<GeneratedBeanBuildItem> classes,
            FlowDefinitionsConfig flowDefinitionsConfig) {

        List<DiscoveredWorkflowBuildItem> fromSpec = workflows.stream()
                .filter(DiscoveredWorkflowBuildItem::fromSpecFile)
                .toList();

        GeneratedBeanGizmoAdaptor gizmo = new GeneratedBeanGizmoAdaptor(classes);

        for (DiscoveredWorkflowBuildItem workflow : fromSpec) {
            produceVersionedFlowGizmoBean(workflow, gizmo, flowDefinitionsConfig);
        }

        // 2. ONE versionless Flow subclass per unique namespace:name.
        if (flowDefinitionsConfig.namingStrategy() == FlowDefinitionsConfig.NamingStrategy.SPEC) {
            selectLatestVersionPerWorkflow(fromSpec)
                    .forEach((versionlessId, representative) -> produceVersionlessFlowGizmoBean(versionlessId, representative,
                            gizmo, flowDefinitionsConfig));
        }
    }

    @BuildStep
    void registerWorkflowApp(BuildProducer<SyntheticBeanBuildItem> beans) {

        beans.produce(SyntheticBeanBuildItem.configure(WorkflowApplication.class)
                .scope(ApplicationScoped.class)
                .unremovable()
                .addInjectionPoint(ClassType.create(DotName.createSimple(WorkflowApplicationCreator.class)))
                .creator(WorkflowApplicationBeanCreator.class)
                .destroyer(WorkflowApplicationBeanCreator.class)
                .done());
        LOG.info("Flow: Registering Workflow Application bean: {}", WorkflowApplication.class.getName());
    }

    @BuildStep
    @Produce(SyntheticBeanBuildItem.class)
    void logRegisteredWorkflows(
            List<FlowIdentifierBuildItem> registeredIdentifiers) {
        List<String> allDisplayLabels = registeredIdentifiers.stream()
                .flatMap(item -> item.displayIdentifiers().values().stream())
                .distinct()
                .collect(Collectors.toList());
        logWorkflowList(LOG,
                allDisplayLabels,
                "Flow: No WorkflowDefinition beans were registered.",
                "Flow: Registered WorkflowDefinition beans",
                "Workflow identifier");
    }

    @BuildStep
    @Consume(BeanContainerBuildItem.class)
    ServiceStartBuildItem overrideObjectMapper(ServiceRegistrar reg) {
        reg.forService("io.quarkiverse.flow.object-mapper")
                .require(BeanContainer.class)
                .before(ARC_STARTUP_EVENT_SERVICE)
                .onStart((ctx, container) -> SDKObjectMapperInitializer.injectQuarkusObjectMapper(container));
        return new ServiceStartBuildItem("flow-object-mapper");
    }

    @BuildStep(onlyIf = { IsDevelopment.class })
    public void watchChanges(List<DiscoveredWorkflowBuildItem> workflows,
            BuildProducer<HotDeploymentWatchedFileBuildItem> watchedFiles) {

        // Watch workflow resource files for changes in dev mode
        // Since workflows are now loaded from classpath resources, we watch the resource paths
        // Dependency-provided paths are a no-op for packaged JARs, but enable live reload when
        // the dependency is a local module in a multi-module dev mode workspace
        List<String> resourcePaths = workflows.stream()
                .filter(DiscoveredWorkflowBuildItem::fromSpecFile)
                .map(DiscoveredWorkflowBuildItem::sourceResourcePath)
                .toList();

        for (String resourcePath : resourcePaths) {
            watchedFiles.produce(HotDeploymentWatchedFileBuildItem.builder()
                    .setLocation(resourcePath)
                    .setRestartNeeded(true)
                    .build());
        }
    }

    @BuildStep
    void configureRegistryPrometheusIntegration(
            Optional<MetricsCapabilityBuildItem> metricsCapability,
            BuildProducer<AdditionalBeanBuildItem> additionalBeans) {

        boolean micrometerExecutionListenerNeeded = metricsCapability
                .map(capability -> capability.metricsSupported(MetricsFactory.MICROMETER)).orElse(false);
        if (micrometerExecutionListenerNeeded) {
            additionalBeans.produce(AdditionalBeanBuildItem.builder()
                    .addBeanClasses(MicrometerExecutionListener.class).setUnremovable()
                    .setDefaultScope(SINGLETON)
                    .build());
        }
    }

    private void produceVersionedFlowGizmoBean(DiscoveredWorkflowBuildItem workflow,
            GeneratedBeanGizmoAdaptor gizmo, FlowDefinitionsConfig flowDefinitionsConfig) {

        String flowSubclassIdentifier = flowDefinitionsConfig.namespace().prefix()
                .map(fromConfig -> generateFlowClassIdentifier(workflow.workflowDefinitionId(), namespaceToPackage(fromConfig)))
                .orElse(generateFlowClassIdentifier(workflow.workflowDefinitionId(),
                        namespaceToPackage(workflow.workflowDefinitionId().namespace())));

        String identifier = flowDefinitionsConfig.namingStrategy() == FlowDefinitionsConfig.NamingStrategy.SPEC
                ? workflow.specIdentifier()
                : flowSubclassIdentifier;

        try (ClassCreator creator = ClassCreator.builder()
                .className(flowSubclassIdentifier)
                .superClass(DotNames.FLOW.toString())
                .classOutput(gizmo)
                .build()) {

            creator.addAnnotation(Unremovable.class);
            creator.addAnnotation(ApplicationScoped.class);
            creator.addAnnotation(Identifier.class).add("value", identifier);

            FieldCreator fieldCreator = GizmoFlowHelper.addWorkflowDefinitionField(creator, identifier);
            GizmoFlowHelper.addIdentifierMethod(creator, identifier);
            GizmoFlowHelper.addDescriptorMethod(creator, fieldCreator);
        }
    }

    /**
     * Generates a single versionless {@code Flow} subclass qualified with
     * {@code @Identifier("namespace:name")}. Only called once per unique namespace:name pair,
     * so no duplicate class/bean is produced when multiple versions of the same workflow exist.
     */
    private void produceVersionlessFlowGizmoBean(String versionlessId,
            DiscoveredWorkflowBuildItem representative,
            GeneratedBeanGizmoAdaptor gizmo,
            FlowDefinitionsConfig flowDefinitionsConfig) {

        // Use versionlessId (namespace:name) to generate class name, not the representative's version
        // This ensures the class name remains stable regardless of which version is "latest"
        String namespace = representative.namespace();
        String name = representative.name();

        String versionlessClassName = flowDefinitionsConfig.namespace().prefix()
                .map(prefix -> generateFlowClassIdentifier(namespace, name, prefix))
                .orElse(generateFlowClassIdentifier(namespace, name));

        try (ClassCreator creator = ClassCreator.builder()
                .className(versionlessClassName)
                .superClass(DotNames.FLOW.toString())
                .classOutput(gizmo)
                .build()) {

            creator.addAnnotation(Unremovable.class);
            creator.addAnnotation(ApplicationScoped.class);
            creator.addAnnotation(Identifier.class).add("value", versionlessId);

            FieldCreator fieldCreator = GizmoFlowHelper.addWorkflowDefinitionField(creator, versionlessId);
            GizmoFlowHelper.addIdentifierMethod(creator, versionlessId);
            GizmoFlowHelper.addDescriptorMethod(creator, fieldCreator);
        }
    }
}
