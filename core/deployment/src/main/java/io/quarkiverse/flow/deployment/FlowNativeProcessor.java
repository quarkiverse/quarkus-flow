package io.quarkiverse.flow.deployment;

import java.util.Collection;
import java.util.List;

import org.jboss.jandex.ClassInfo;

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
import cloud.openworkflow.sdk.serialization.WorkflowValidatorFactory;
import io.quarkiverse.flow.Flowable;
import io.quarkiverse.flow.dsl.executors.DataTypeConverter;
import io.quarkiverse.flow.dsl.types.AgentFunction;
import io.quarkiverse.flow.dsl.types.ContextFunction;
import io.quarkiverse.flow.dsl.types.ContextPredicate;
import io.quarkiverse.flow.dsl.types.FilterFunction;
import io.quarkiverse.flow.dsl.types.FilterPredicate;
import io.quarkiverse.flow.dsl.types.FunctionObject;
import io.quarkiverse.flow.dsl.types.InstanceIdFunction;
import io.quarkiverse.flow.dsl.types.LoopFunction;
import io.quarkiverse.flow.dsl.types.LoopFunctionIndex;
import io.quarkiverse.flow.dsl.types.LoopPredicate;
import io.quarkiverse.flow.dsl.types.LoopPredicateIndex;
import io.quarkiverse.flow.dsl.types.LoopPredicateIndexContext;
import io.quarkiverse.flow.dsl.types.LoopPredicateIndexFilter;
import io.quarkiverse.flow.dsl.types.SerializableConsumer;
import io.quarkiverse.flow.dsl.types.SerializableFunction;
import io.quarkiverse.flow.dsl.types.SerializablePredicate;
import io.quarkiverse.flow.dsl.types.UniqueIdBiFunction;
import io.quarkiverse.flow.internal.FlowAgentInvocationListener;
import io.quarkiverse.flow.internal.FlowContextPropagator;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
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
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(WorkflowValidatorFactory.class.getName()));
    }

    @BuildStep
    void runtimeInitialization(BuildProducer<RuntimeInitializedClassBuildItem> rt) {
        rt.produce(new RuntimeInitializedClassBuildItem(
                "cloud.openworkflow.sdk.impl.executors.openapi.jackson.JacksonUnifiedOpenAPIReaderFactory$JacksonUnifiedOpenAPIReaderHolder"));
    }

    private static final List<Class<? extends FunctionObject>> DSL_LAMBDA_INTERFACES = List.of(
            AgentFunction.class,
            ContextFunction.class,
            ContextPredicate.class,
            FilterFunction.class,
            FilterPredicate.class,
            InstanceIdFunction.class,
            LoopFunction.class,
            LoopFunctionIndex.class,
            LoopPredicate.class,
            LoopPredicateIndex.class,
            LoopPredicateIndexContext.class,
            LoopPredicateIndexFilter.class,
            SerializableConsumer.class,
            SerializableFunction.class,
            SerializablePredicate.class,
            UniqueIdBiFunction.class);

    /**
     * Generates <a href="https://www.graalvm.org/latest/reference-manual/native-image/metadata/#reflection-metadata">reflection
     * metadata</a> for the DSL lambdas declared in {@link Flowable} implementors, so their {@code writeReplace} method is
     * available in native mode.
     */
    @BuildStep
    void registerLambdaCapturingTypes(CombinedIndexBuildItem indexedClasses,
            BuildProducer<GeneratedResourceBuildItem> generatedResources) {
        Collection<ClassInfo> flowables = indexedClasses.getIndex().getAllKnownImplementations(Flowable.class);
        if (!flowables.isEmpty()) {
            ObjectMapper mapper = new ObjectMapper();
            ObjectNode root = mapper.createObjectNode();
            ArrayNode reflectionArr = root.putArray("reflection");
            for (ClassInfo ci : flowables) {
                String declaringClass = ci.name().toString();
                for (Class<? extends FunctionObject> dslInterface : DSL_LAMBDA_INTERFACES) {
                    addLambdaEntry(reflectionArr, declaringClass, dslInterface);
                }
            }
            generatedResources.produce(new GeneratedResourceBuildItem(
                    "META-INF/native-image/io.quarkiverse.flow/quarkus-flow/reachability-metadata.json",
                    mapper.writeValueAsBytes(root)));
        }
    }

    private static void addLambdaEntry(ArrayNode reflection, String declaringClass, Class<?> dslInterface) {
        ObjectNode entry = reflection.addObject();
        entry.putObject("type").putObject("lambda")
                .put("declaringClass", declaringClass)
                .putArray("interfaces").add(dslInterface.getName());
        entry.put("allDeclaredFields", true);
        entry.put("allDeclaredMethods", true);
    }

    @BuildStep
    ReflectiveClassBuildItem registerForReflection() {
        return ReflectiveClassBuildItem.builder(
                // Jakarta validation's constraints used by the Open Workflow Specification sdk-java types.
                "org.hibernate.validator.internal.constraintvalidators.bv.PatternValidator",
                "org.hibernate.validator.internal.constraintvalidators.bv.NotNullValidator",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArray",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfBoolean",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfByte",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfChar",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfDouble",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfFloat",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfInt",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfLong",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfPrimitives",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForArraysOfShort",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForCharSequence",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForCollection",
                "org.hibernate.validator.internal.constraintvalidators.bv.size.SizeValidatorForMap",
                "org.hibernate.validator.internal.constraintvalidators.bv.number.bound.decimal.DecimalMaxValidatorForInteger",
                "org.hibernate.validator.internal.constraintvalidators.bv.number.bound.decimal.DecimalMinValidatorForInteger")
                .constructors(true)
                .methods(true)
                .fields(true)
                .build();
    }
}
