package io.quarkiverse.flow.persistence.infinispan.test;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceHandlers;
import cloud.openworkflow.sdk.impl.persistence.test.AbstractHandlerPersistenceTest;
import io.quarkiverse.flow.persistence.spi.InstanceLocator;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@QuarkusTestResource(value = InfinispanRespClusteredResource.class, restrictToAnnotatedClass = true)
@DisabledOnOs(OS.WINDOWS)
public class QuarkusFlowInfinispanClusteredIT extends AbstractHandlerPersistenceTest {

    @Inject
    PersistenceInstanceHandlers handlers;

    @Inject
    InstanceLocator locator;

    @Inject
    RedisDataSource redisDataSource;

    @Test
    void discovery_locator_uses_clustered_infinispan_resp_store() {
        InfinispanInstanceLocatorAssertions.locatesIndexedInstance(locator, redisDataSource);
    }

    @Override
    protected PersistenceInstanceHandlers getPersistenceHandlers() {
        return handlers;
    }
}
