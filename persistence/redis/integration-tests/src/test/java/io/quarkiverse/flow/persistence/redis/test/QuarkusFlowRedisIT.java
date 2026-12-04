package io.quarkiverse.flow.persistence.redis.test;

import jakarta.inject.Inject;

import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceHandlers;
import cloud.openworkflow.sdk.impl.persistence.hashing.HashFactory;
import cloud.openworkflow.sdk.impl.persistence.test.AbstractHandlerPersistenceTest;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@DisabledOnOs(OS.WINDOWS)
public class QuarkusFlowRedisIT extends AbstractHandlerPersistenceTest {
    @Inject
    PersistenceInstanceHandlers handlers;

    @Inject
    HashFactory factory;

    @Override
    protected PersistenceInstanceHandlers getPersistenceHandlers() {
        return handlers;
    }

    @Override
    protected HashFactory hashFactory() {
        return factory;
    }
}
