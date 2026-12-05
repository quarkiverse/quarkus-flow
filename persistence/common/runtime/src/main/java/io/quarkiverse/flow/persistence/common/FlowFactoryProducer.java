package io.quarkiverse.flow.persistence.common;

import java.util.concurrent.ExecutorService;

import jakarta.enterprise.inject.Produces;

import cloud.openworkflow.sdk.impl.marshaller.DefaultBufferFactory;
import cloud.openworkflow.sdk.impl.marshaller.WorkflowBufferFactory;
import cloud.openworkflow.sdk.impl.persistence.AsyncPersistenceExecutor;
import cloud.openworkflow.sdk.impl.persistence.PersistenceExecutor;
import io.quarkus.arc.DefaultBean;

public class FlowFactoryProducer {
    @Produces
    @DefaultBean
    WorkflowBufferFactory workflowBufferFactory() {
        return DefaultBufferFactory.factory();
    }

    @Produces
    @DefaultBean
    PersistenceExecutor persistenceExecutor(ExecutorService service) {
        return new AsyncPersistenceExecutor(service);
    }
}
