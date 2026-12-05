package io.quarkiverse.flow.dsl;

import java.util.concurrent.CompletableFuture;

import cloud.openworkflow.sdk.impl.events.InMemoryEvents;
import io.cloudevents.CloudEvent;

public class LaggedInMemoryEvents extends InMemoryEvents {

    @Override
    public CompletableFuture<Void> publish(CloudEvent ce) {

        return super.publish(ce)
                .thenRun(
                        () -> {
                            try {
                                Thread.sleep(50);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        });
    }
}
