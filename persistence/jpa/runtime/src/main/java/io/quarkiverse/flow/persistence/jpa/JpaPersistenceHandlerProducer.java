package io.quarkiverse.flow.persistence.jpa;

import java.util.Collection;
import java.util.Map;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilder;
import cloud.openworkflow.sdk.impl.persistence.CorrelationOperations;
import cloud.openworkflow.sdk.impl.persistence.OperationAllStrategyCorrelationInfo;
import cloud.openworkflow.sdk.impl.persistence.PersistenceExecutor;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceHandlers;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceOperations;
import cloud.openworkflow.sdk.impl.scheduler.AllStrategyCorrelationInfo;
import cloud.openworkflow.sdk.impl.scheduler.AllStrategyCorrelationInfoFactory;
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
    AllStrategyCorrelationInfoFactory correlationFactory(PersistenceExecutor executor,
            PersistenceInstanceOperations operations) {
        return new JpaCorrelationStrategyFactory(executor, operations);
    }

    private static class JpaCorrelationStrategyFactory implements AllStrategyCorrelationInfoFactory {

        private final PersistenceExecutor executor;
        private final PersistenceInstanceOperations operations;

        public JpaCorrelationStrategyFactory(PersistenceExecutor executor, PersistenceInstanceOperations operations) {
            this.executor = executor;
            this.operations = operations;
        }

        @Override
        public AllStrategyCorrelationInfo apply(WorkflowDefinition def) {
            return new JpaCorrelationStrategy(def, executor, operations);
        }
    }

    private static class JpaCorrelationStrategy extends OperationAllStrategyCorrelationInfo {

        public JpaCorrelationStrategy(WorkflowDefinition definition, PersistenceExecutor executor,
                PersistenceInstanceOperations operations) {
            super(definition, executor, operations);
        }

        @Override
        protected Collection<Map<EventRegistrationBuilder, CloudEvent>> doTransaction(
                Function<CorrelationOperations, Collection<Map<EventRegistrationBuilder, CloudEvent>>> function) {
            return QuarkusTransaction.requiringNew().call(() -> super.doTransaction(function));
        }
    }
}
