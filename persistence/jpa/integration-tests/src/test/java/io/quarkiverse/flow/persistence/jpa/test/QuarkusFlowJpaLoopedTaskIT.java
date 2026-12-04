package io.quarkiverse.flow.persistence.jpa.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import cloud.openworkflow.sdk.impl.persistence.CompletedTaskInfo;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceHandlers;
import cloud.openworkflow.sdk.impl.persistence.PersistenceWorkflowInfo;
import io.quarkiverse.flow.persistence.jpa.JpaInstanceOperations;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * A task that ran more than once has one row per iteration; reading the instance must not fail on them.
 */
@QuarkusTest
@DisabledOnOs(OS.WINDOWS)
public class QuarkusFlowJpaLoopedTaskIT {

    @Inject
    LoopThenListenWorkflow flow;

    @Inject
    PersistenceInstanceHandlers handlers;

    @Inject
    JpaInstanceOperations operations;

    @Test
    void instanceWithARepeatedTaskCanBeRead() {
        WorkflowInstance instance = flow.instance(0);
        instance.start();
        await().atMost(Duration.ofSeconds(20)).until(() -> instance.status() == WorkflowStatus.WAITING);

        assertThat(handlers.reader().find(flow.definition(), instance.id())).isPresent();

        PersistenceWorkflowInfo info = QuarkusTransaction.requiringNew()
                .call(() -> operations.readWorkflowInfo(flow.definition(), instance.id()).orElseThrow());
        assertThat(info.tasks())
                .hasEntrySatisfying("do/0/increment", task -> assertThat(task)
                        .isInstanceOfSatisfying(CompletedTaskInfo.class, completed -> {
                            assertThat(completed.iteration()).isEqualTo(3);
                            assertThat(completed.model().as(Integer.class)).contains(3);
                        }));

        instance.cancel();
    }
}
