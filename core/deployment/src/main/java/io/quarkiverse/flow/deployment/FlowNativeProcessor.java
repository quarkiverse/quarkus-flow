package io.quarkiverse.flow.deployment;

import java.util.Set;
import java.util.TreeSet;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.IndexView;

import io.quarkiverse.flow.Flowable;
import io.quarkiverse.flow.dsl.executors.DataTypeConverter;
import io.quarkiverse.flow.dsl.types.FunctionObject;
import io.quarkiverse.flow.internal.FlowAgentInvocationListener;
import io.quarkiverse.flow.internal.FlowContextPropagator;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.nativeimage.LambdaCapturingTypeBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.serverlessworkflow.impl.AuthorizationDescriptor;
import io.serverlessworkflow.impl.WorkflowModelFactory;
import io.serverlessworkflow.impl.additional.NamedWorkflowAdditionalObject;
import io.serverlessworkflow.impl.auth.JWTConverter;
import io.serverlessworkflow.impl.events.CloudEventPredicateFactory;
import io.serverlessworkflow.impl.events.EventConsumer;
import io.serverlessworkflow.impl.events.EventPublisher;
import io.serverlessworkflow.impl.executors.CallableTaskBuilder;
import io.serverlessworkflow.impl.executors.CallableTaskProxyBuilder;
import io.serverlessworkflow.impl.executors.RunnableTaskBuilder;
import io.serverlessworkflow.impl.executors.TaskExecutorFactory;
import io.serverlessworkflow.impl.executors.http.HttpRequestDecorator;
import io.serverlessworkflow.impl.expressions.DateTimeDescriptor;
import io.serverlessworkflow.impl.expressions.ExpressionDescriptor;
import io.serverlessworkflow.impl.expressions.ExpressionFactory;
import io.serverlessworkflow.impl.expressions.RuntimeDescriptor;
import io.serverlessworkflow.impl.expressions.TaskDescriptor;
import io.serverlessworkflow.impl.expressions.WorkflowDescriptor;
import io.serverlessworkflow.impl.lifecycle.WorkflowExecutionListener;
import io.serverlessworkflow.impl.resources.URITemplateResolver;
import io.serverlessworkflow.impl.schema.SchemaValidatorFactory;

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
        sp.produce(ServiceProviderBuildItem.allProvidersFromClassPath(HttpRequestDecorator.class.getName()));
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
    }

    @BuildStep
    void runtimeInitialization(BuildProducer<RuntimeInitializedClassBuildItem> rt) {
        rt.produce(new RuntimeInitializedClassBuildItem(
                "io.serverlessworkflow.impl.executors.openapi.jackson.JacksonUnifiedOpenAPIReaderFactory$JacksonUnifiedOpenAPIReaderHolder"));
    }

    /**
     * Registers the classes declaring DSL lambdas as lambda capturing types, so their {@code writeReplace} method is
     * available in native mode.
     * <p>
     * DSL lambdas may be declared anywhere, not only in {@link Flowable} implementors (e.g. a utility method returning a
     * {@code SerializableFunction}). Every class that declares such a lambda references the target {@link FunctionObject}
     * sub-interface in its constant pool, so the known users of those interfaces are registered as well.
     */
    @BuildStep
    void registerSerializableFunctions(CombinedIndexBuildItem indexedClasses,
            BuildProducer<LambdaCapturingTypeBuildItem> producer) {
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
        declaringClasses.stream().map(LambdaCapturingTypeBuildItem::new).forEach(producer::produce);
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
                .queryConstructors(true)
                .constructors(true)
                .methods(true)
                .fields(true)
                .classes()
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
                .queryConstructors(true)
                .constructors(true)
                .methods(true)
                .fields(true)
                .classes()
                .build();
    }
}
