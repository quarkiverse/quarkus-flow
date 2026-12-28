package io.quarkiverse.flow.persistence.jpa;

import java.util.Collection;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilderInfo;
import cloud.openworkflow.sdk.impl.persistence.CorrelationOperations;
import cloud.openworkflow.sdk.impl.persistence.OperationScheduledEventAccumulator;
import cloud.openworkflow.sdk.impl.persistence.PersistenceExecutor;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceHandlers;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceOperations;
import cloud.openworkflow.sdk.impl.scheduler.RegEventModelTuple;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledEventAccumulator;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledEventAccumulatorFactory;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledInstanceRunnable;
import io.cloudevents.CloudEvent;
import io.quarkus.narayana.jta.QuarkusTransaction;

public class JpaPersistenceHandlerProducer {

    @ApplicationScoped
    @Produces
    PersistenceInstanceHandlers jpaPersistenceHandlers(JpaInstanceWriter writer, JpaInstanceReader reader) {
        return new PersistenceInstanceHandlers(writer, reader);
    }

    @ApplicationScoped
    @Produces
    ScheduledEventAccumulatorFactory correlationFactory(PersistenceExecutor executor,
            PersistenceInstanceOperations operations) {
        return new JpaCorrelationStrategyFactory(executor, operations);
    }

    private static class JpaCorrelationStrategyFactory implements ScheduledEventAccumulatorFactory {

        private final PersistenceExecutor executor;
        private final PersistenceInstanceOperations operations;

        public JpaCorrelationStrategyFactory(PersistenceExecutor executor, PersistenceInstanceOperations operations) {
            this.executor = executor;
            this.operations = operations;
        }

        @Override
        public ScheduledEventAccumulator buildAccumulator(WorkflowDefinition definition,
                EventRegistrationBuilderInfo builderInfo, Function<CloudEvent, WorkflowModel> converter,
                ScheduledInstanceRunnable starter) {
            return new JpaCorrelationStrategy(definition, builderInfo, executor, operations, converter, starter);
        }
    }

    private static class JpaCorrelationStrategy extends OperationScheduledEventAccumulator {

        public JpaCorrelationStrategy(WorkflowDefinition definition, EventRegistrationBuilderInfo builderInfo,
                PersistenceExecutor executor,
                PersistenceInstanceOperations operations, Function<CloudEvent, WorkflowModel> converter,
                ScheduledInstanceRunnable starter) {
            super(definition, builderInfo, converter, starter, executor, operations);
        }

        @Override
        protected Collection<RegEventModelTuple> doTransaction(
                Function<CorrelationOperations, Collection<RegEventModelTuple>> function) {
            return QuarkusTransaction.requiringNew().call(() -> super.doTransaction(function));
        }
    }
}
