package io.quarkiverse.flow.devui;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.impl.WorkflowStatus;
import io.smallrye.mutiny.subscription.Cancellable;
import io.vertx.core.json.JsonArray;
import tools.jackson.databind.json.JsonMapper;

class InstanceChangesStreamTest {

    private final InMemoryWorkflowInstanceStore store = new InMemoryWorkflowInstanceStore();
    private final ManagementLifecycleRPCService service = new ManagementLifecycleRPCService(store, new JsonMapper());
    private final List<JsonArray> messages = new CopyOnWriteArrayList<>();

    @Test
    @DisplayName("Repeated changes are grouped into distinct ids")
    void groups_repeated_changes_into_distinct_ids() throws InterruptedException {
        Cancellable subscription = service.streamInstanceChanges().subscribe().with(messages::add);

        for (int i = 0; i < 100; i++) {
            save("id1");
        }
        save("id2");

        waitUntilReceived(Set.of("id1", "id2"));
        subscription.cancel();
        assertThat(messages).hasSizeLessThan(10);
        assertThat(messages).allSatisfy(message -> assertThat(message.getList()).doesNotHaveDuplicates());
    }

    @Test
    @DisplayName("Nothing is sent while nothing changes, and later changes still arrive")
    void sends_nothing_while_nothing_changes() throws InterruptedException {
        Cancellable subscription = service.streamInstanceChanges().subscribe().with(messages::add);

        Thread.sleep(600);
        assertThat(messages).isEmpty();

        save("id1");
        waitUntilReceived(Set.of("id1"));
        subscription.cancel();
    }

    private void save(String id) {
        store.saveOrUpdate(new FlowInstance(id, "test", "wf", "1.0.0", WorkflowStatus.RUNNING, Instant.EPOCH, null));
    }

    private void waitUntilReceived(Set<String> ids) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        while (!receivedIds().equals(ids) && Instant.now().isBefore(deadline)) {
            Thread.sleep(20);
        }
        assertThat(receivedIds()).isEqualTo(ids);
    }

    private Set<Object> receivedIds() {
        List<Object> ids = new ArrayList<>();
        messages.forEach(message -> message.forEach(ids::add));
        return new HashSet<>(ids);
    }
}
