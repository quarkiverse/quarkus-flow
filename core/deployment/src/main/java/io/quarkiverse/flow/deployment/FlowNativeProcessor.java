package io.quarkiverse.flow.deployment;

import org.jboss.jandex.ClassInfo;

import cloud.openworkflow.sdk.http.URITemplateResolver;
import cloud.openworkflow.sdk.impl.AuthorizationDescriptor;
import cloud.openworkflow.sdk.impl.WorkflowModelFactory;
import cloud.openworkflow.sdk.impl.additional.NamedWorkflowAdditionalObject;
import cloud.openworkflow.sdk.impl.auth.JWTConverter;
import cloud.openworkflow.sdk.impl.events.CloudEventPredicateFactory;
import cloud.openworkflow.sdk.impl.events.EventConsumer;
import cloud.openworkflow.sdk.impl.events.EventPublisher;
import cloud.openworkflow.sdk.impl.executors.CallableTaskBuilder;
import cloud.openworkflow.sdk.impl.executors.CallableTaskProxyBuilder;
import cloud.openworkflow.sdk.impl.executors.RunnableTaskBuilder;
import cloud.openworkflow.sdk.impl.executors.TaskExecutorFactory;
import cloud.openworkflow.sdk.impl.expressions.DateTimeDescriptor;
import cloud.openworkflow.sdk.impl.expressions.ExpressionDescriptor;
import cloud.openworkflow.sdk.impl.expressions.ExpressionFactory;
import cloud.openworkflow.sdk.impl.expressions.RuntimeDescriptor;
import cloud.openworkflow.sdk.impl.expressions.TaskDescriptor;
import cloud.openworkflow.sdk.impl.expressions.WorkflowDescriptor;
import cloud.openworkflow.sdk.impl.http.WorkflowHttpTransportFactory;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import cloud.openworkflow.sdk.impl.schema.SchemaValidatorFactory;
import io.quarkiverse.flow.Flowable;
import io.quarkiverse.flow.dsl.executors.DataTypeConverter;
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
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(CloudEventPredicateFactory.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(RunnableTaskBuilder.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(URITemplateResolver.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(CallableTaskProxyBuilder.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(FlowContextPropagator.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(FlowAgentInvocationListener.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(SchemaValidatorFactory.class.getName()));
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(WorkflowHttpTransportFactory.class.getName()));
    }

    @BuildStep
    void runtimeInitialization(BuildProducer<RuntimeInitializedClassBuildItem> rt) {
        rt.produce(new RuntimeInitializedClassBuildItem(
                "cloud.openworkflow.sdk.impl.executors.openapi.jackson.JacksonUnifiedOpenAPIReaderFactory$JacksonUnifiedOpenAPIReaderHolder"));
    }

    /**
     * Generates <a href="https://www.graalvm.org/latest/reference-manual/native-image/metadata/#reflection-metadata">reflection
     * metadata</a>
     * for {@link Flowable} class.
     */
    @BuildStep
    void registerLambdaCapturingTypes(CombinedIndexBuildItem indexedClasses,
            BuildProducer<GeneratedResourceBuildItem> generatedResources) {
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode root = mapper.createObjectNode();
        ArrayNode reflectionArr = root.putArray("reflection");

        for (ClassInfo ci : indexedClasses.getIndex()
                .getAllKnownImplementations(Flowable.class)) {
            var arrItem = mapper.createObjectNode();
            var type = arrItem.putObject("type");
            var lambda = type.putObject("lambda");
            lambda.put("declaringClass", ci.name().toString());
            var interfaces = lambda.putArray("interfaces");
            interfaces.add("java.util.function.Supplier");
            reflectionArr.add(arrItem);
        }

        if (!root.isEmpty()) {
            generatedResources.produce(new GeneratedResourceBuildItem(
                    "META-INF/native-image/io.quarkiverse.flow/quarkus-flow/reachability-metadata.json",
                    mapper.writeValueAsBytes(root)));
        }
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

    /**
     * TODO: It is a "workaround" until we have a sdk-java release with the changes
     * added on this <a href="https://github.com/open-workflow-specification/sdk-java/pull/1781">pull request</a>.
     */
    @BuildStep
    ReflectiveClassBuildItem registerJQScopeDescriptorsForReflection() {
        return ReflectiveClassBuildItem.builder(
                RuntimeDescriptor.class,
                WorkflowDescriptor.class,
                TaskDescriptor.class,
                DateTimeDescriptor.class,
                DateTimeDescriptor.Epoch.class,
                ExpressionDescriptor.class,
                AuthorizationDescriptor.class)
                .constructors(true)
                .methods(true)
                .fields(true)
                .build();
    }
}
