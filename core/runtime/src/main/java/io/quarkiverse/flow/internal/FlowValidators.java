package io.quarkiverse.flow.internal;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.InstanceHandle;

public final class FlowValidators {

    private static volatile Validator defaultValidator;

    private FlowValidators() {
    }

    public static Validator validator() {
        ArcContainer container = Arc.container();
        if (container != null) {
            InstanceHandle<ValidatorFactory> factory = container.instance(ValidatorFactory.class);
            if (factory.isAvailable()) {
                // The application includes quarkus-hibernate-validator: honor its configuration and use its
                // build-time metadata, which is what makes validation work in native executables
                return factory.get().getValidator();
            }
        }
        // No CDI container (workflows read at build time, plain unit tests) or no quarkus-hibernate-validator in a JVM
        // application
        return defaultValidator();
    }

    private static Validator defaultValidator() {
        Validator current = defaultValidator;
        if (current == null) {
            synchronized (FlowValidators.class) {
                current = defaultValidator;
                if (current == null) {
                    current = defaultValidator = Validation.buildDefaultValidatorFactory().getValidator();
                }
            }
        }
        return current;
    }
}
