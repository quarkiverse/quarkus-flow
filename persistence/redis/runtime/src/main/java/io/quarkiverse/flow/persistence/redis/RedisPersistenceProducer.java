package io.quarkiverse.flow.persistence.redis;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

import cloud.openworkflow.sdk.impl.persistence.DefaultPersistenceInstanceHandlers;
import cloud.openworkflow.sdk.impl.persistence.PersistenceExecutor;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceHandlers;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceStore;
import cloud.openworkflow.sdk.impl.persistence.PersistenceSchedulerEventAccumulatorFactories;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledEventAccumulatorFactory;

@ApplicationScoped
public class RedisPersistenceProducer {

    @Produces
    @ApplicationScoped
    PersistenceInstanceHandlers redisPersistenceHandlers(PersistenceInstanceStore store, PersistenceExecutor executor) {
        return DefaultPersistenceInstanceHandlers.builder(store).withPersistenceExecutor(executor).build();
    }

    @ApplicationScoped
    @Produces
    ScheduledEventAccumulatorFactory allStrategy(PersistenceInstanceStore store, PersistenceExecutor executor) {
        return PersistenceSchedulerEventAccumulatorFactories.from(executor, store);
    }
}
