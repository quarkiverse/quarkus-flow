package io.quarkiverse.flow.persistence.jpa.test;

import jakarta.inject.Inject;

import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import cloud.openworkflow.sdk.impl.persistence.test.AbstractScheduledEventAccumulatorPersistenceTest;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledEventAccumulatorFactory;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@DisabledOnOs(OS.WINDOWS)
public class QuarkusFlowScheduledEventAccumulatorJpaIT extends AbstractScheduledEventAccumulatorPersistenceTest {

    @Inject
    ScheduledEventAccumulatorFactory factory;

    @Override
    protected ScheduledEventAccumulatorFactory getAllStrategyCorrelationInfoFactory() {
        return factory;
    }
}
