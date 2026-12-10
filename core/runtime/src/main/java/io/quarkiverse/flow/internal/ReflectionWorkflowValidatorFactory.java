package io.quarkiverse.flow.internal;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

import org.hibernate.accessor.reflection.impl.ReflectionAccessorFactory;
import org.hibernate.validator.HibernateValidator;

import cloud.openworkflow.sdk.serialization.WorkflowValidatorFactory;

/**
 * {@link WorkflowValidatorFactory} used by the SDK to validate workflow definitions on deserialization.
 * <p>
 * Hibernate Validator's default accessor factory generates hidden classes at runtime ({@code $$HibernateAccessor}),
 * which is not supported in native mode. This factory uses the reflection based accessor instead.
 */
public class ReflectionWorkflowValidatorFactory implements WorkflowValidatorFactory {

    @Override
    public Validator get() {
        return Validation.byProvider(HibernateValidator.class)
                .configure()
                .accessorFactory(ReflectionAccessorFactory.INSTANCE)
                .buildValidatorFactory()
                .getValidator();
    }
}
