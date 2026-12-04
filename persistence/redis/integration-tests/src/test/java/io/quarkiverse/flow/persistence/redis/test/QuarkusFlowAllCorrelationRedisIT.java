package io.quarkiverse.flow.persistence.redis.test;

import jakarta.inject.Inject;

import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import cloud.openworkflow.sdk.impl.persistence.test.AbstractCorrelationPersistenceTest;
import cloud.openworkflow.sdk.impl.scheduler.AllStrategyCorrelationInfoFactory;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@DisabledOnOs(OS.WINDOWS)
public class QuarkusFlowAllCorrelationRedisIT extends AbstractCorrelationPersistenceTest {

    @Inject
    AllStrategyCorrelationInfoFactory factory;

    @Override
    protected AllStrategyCorrelationInfoFactory getAllStrategyCorrelationInfoFactory() {
        return factory;
    }
}
