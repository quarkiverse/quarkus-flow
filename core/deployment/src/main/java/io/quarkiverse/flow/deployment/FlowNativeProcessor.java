package io.quarkiverse.flow.deployment;

import java.util.Set;
import java.util.TreeSet;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.IndexView;

import cloud.openworkflow.sdk.http.URITemplateResolver;
import cloud.openworkflow.sdk.impl.WorkflowModelFactory;
import cloud.openworkflow.sdk.impl.additional.NamedSuppliedAdditionalObject;
import cloud.openworkflow.sdk.impl.additional.NamedWorkflowAdditionalObject;
import cloud.openworkflow.sdk.impl.auth.JWTConverter;
import cloud.openworkflow.sdk.impl.events.CloudEventPredicateFactory;
import cloud.openworkflow.sdk.impl.events.EventConsumer;
import cloud.openworkflow.sdk.impl.events.EventPublisher;
import cloud.openworkflow.sdk.impl.executors.CallableTaskBuilder;
import cloud.openworkflow.sdk.impl.executors.CallableTaskProxyBuilder;
import cloud.openworkflow.sdk.impl.executors.RunnableTaskBuilder;
import cloud.openworkflow.sdk.impl.executors.TaskExecutorFactory;
import cloud.openworkflow.sdk.impl.expressions.ExpressionFactory;
import cloud.openworkflow.sdk.impl.http.WorkflowHttpTransportFactory;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import cloud.openworkflow.sdk.impl.schema.SchemaValidatorFactory;
import io.quarkiverse.flow.Flowable;
import io.quarkiverse.flow.dsl.executors.DataTypeConverter;
import io.quarkiverse.flow.dsl.types.FunctionObject;
import io.quarkiverse.flow.internal.FlowAgentInvocationListener;
import io.quarkiverse.flow.internal.FlowContextPropagator;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.IndexDependencyBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

final class FlowNativeProcessor {

    /**
     * Registers the CNCF Java SDK default providers for native compilation.
     */
    @BuildStep
    void registerSDKServiceProviders(BuildProducer<ServiceProviderBuildItem> sp) {
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(ExpressionFactory.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(TaskExecutorFactory.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(EventConsumer.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(EventPublisher.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(WorkflowExecutionListener.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(WorkflowModelFactory.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(JWTConverter.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(DataTypeConverter.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(CallableTaskBuilder.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(NamedWorkflowAdditionalObject.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(NamedSuppliedAdditionalObject.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(CloudEventPredicateFactory.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(RunnableTaskBuilder.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(URITemplateResolver.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(CallableTaskProxyBuilder.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(FlowContextPropagator.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(FlowAgentInvocationListener.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(SchemaValidatorFactory.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(WorkflowHttpTransportFactory.class.getName()));
    }

    /**
     * Generates <a href="https://www.graalvm.org/latest/reference-manual/native-image/metadata/#reflection-metadata">reflection
     * metadata</a> for the DSL lambdas, so their {@code writeReplace} method is available in native mode.
     * <p>
     * DSL lambdas may be declared anywhere, not only in {@link Flowable} implementors (e.g. a utility method returning a
     * {@code SerializableFunction}). Every class that declares such a lambda references the target {@link FunctionObject}
     * sub-interface in its constant pool, so the known users of those interfaces are registered as lambda declaring classes.
     */
    @BuildStep
    void registerLambdaCapturingTypes(CombinedIndexBuildItem indexedClasses,
            BuildProducer<GeneratedResourceBuildItem> generatedResources) {
        IndexView index = indexedClasses.getIndex();
        Set<String> declaringClasses = new TreeSet<>();
        for (ClassInfo flowable : index.getAllKnownImplementations(Flowable.class)) {
            declaringClasses.add(flowable.name().toString());
        }
        for (ClassInfo functionObjectType : index.getAllKnownSubinterfaces(FunctionObject.class)) {
            for (ClassInfo user : index.getKnownUsers(functionObjectType.name())) {
                declaringClasses.add(user.name().toString());
            }
        }
        if (!declaringClasses.isEmpty()) {
            ObjectMapper mapper = new ObjectMapper();
            ObjectNode root = mapper.createObjectNode();
            ArrayNode reflectionArr = root.putArray("reflection");
            for (String declaringClass : declaringClasses) {
                ObjectNode entry = reflectionArr.addObject();
                entry.putObject("type").putObject("lambda")
                        .put("declaringClass", declaringClass)
                        .putArray("interfaces").add(FunctionObject.class.getName());
                entry.put("allDeclaredFields", true);
                entry.put("allDeclaredMethods", true);
            }
            generatedResources.produce(new GeneratedResourceBuildItem(
                    "META-INF/native-image/io.quarkiverse.flow/quarkus-flow/reachability-metadata.json",
                    mapper.writeValueAsBytes(root)));
        }
    }

    /**
     * Indexes the SDK types so that the Quarkus Hibernate Validator extension discovers their constraints.
     */
    @BuildStep
    IndexDependencyBuildItem indexSdkTypes(Capabilities capabilities) {
        return capabilities.isMissing(Capability.HIBERNATE_VALIDATOR) ? null
                : new IndexDependencyBuildItem("cloud.openworkflow.sdk", "openworkflow-types");
    }
}
