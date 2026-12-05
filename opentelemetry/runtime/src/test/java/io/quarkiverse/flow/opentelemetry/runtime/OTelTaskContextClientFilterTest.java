package io.quarkiverse.flow.opentelemetry.runtime;

import static io.quarkiverse.flow.opentelemetry.runtime.OTelTaskContextClientFilter.REQUEST_VERTX_CONTEXT_PROPERTY;
import static io.quarkiverse.flow.opentelemetry.runtime.OTelTaskContextRequestDecorator.TASK_CONTEXT_PROPERTY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import jakarta.ws.rs.client.ClientRequestContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.quarkus.opentelemetry.runtime.QuarkusContextStorage;
import io.smallrye.common.vertx.VertxContext;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClientRequest;

@DisplayName("OTelTaskContextClientFilter")
class OTelTaskContextClientFilterTest {

    private static final ContextKey<String> MARKER = ContextKey.named("marker");

    private final OTelTaskContextClientFilter filter = new OTelTaskContextClientFilter();
    private final Context taskContext = Context.root().with(MARKER, "task");
    private Vertx vertx;

    @BeforeEach
    void startVertx() {
        vertx = Vertx.vertx();
    }

    @AfterEach
    void closeVertx() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("test_runs_before_other_filters")
    void test_runs_before_other_filters() {
        assertThat(filter.priority()).isEqualTo(1);
    }

    @Test
    @DisplayName("test_attaches_the_task_context_to_the_current_duplicated_context")
    void test_attaches_the_task_context_to_the_current_duplicated_context() throws Exception {
        io.vertx.core.Context duplicated = VertxContext.createNewDuplicatedContext(vertx.getOrCreateContext());

        runOn(duplicated, () -> filter.filter(request(taskContext, null)));

        assertThat(QuarkusContextStorage.getOtelContext(duplicated)).isSameAs(taskContext);
    }

    @Test
    @DisplayName("test_attaches_the_task_context_to_the_duplicated_request_context")
    void test_attaches_the_task_context_to_the_duplicated_request_context() throws Exception {
        io.vertx.core.Context current = VertxContext.createNewDuplicatedContext(vertx.getOrCreateContext());
        io.vertx.core.Context requestContext = VertxContext.createNewDuplicatedContext(vertx.getOrCreateContext());

        runOn(current, () -> filter.filter(request(taskContext, requestContext)));

        assertThat(QuarkusContextStorage.getOtelContext(requestContext)).isSameAs(taskContext);
        assertThat(QuarkusContextStorage.getOtelContext(current)).isSameAs(taskContext);
    }

    @Test
    @DisplayName("test_never_attaches_to_a_root_context")
    void test_never_attaches_to_a_root_context() throws Exception {
        io.vertx.core.Context root = vertx.getOrCreateContext();

        runOn(root, () -> filter.filter(request(taskContext, root)));

        assertThat(QuarkusContextStorage.getOtelContext(root)).isNull();
    }

    @Test
    @DisplayName("test_does_nothing_without_a_current_vertx_context")
    void test_does_nothing_without_a_current_vertx_context() {
        assertThat(Vertx.currentContext()).isNull();

        filter.filter(request(taskContext, null));

        assertThat(Vertx.currentContext()).isNull();
    }

    @Test
    @DisplayName("test_does_nothing_without_the_task_context_property")
    void test_does_nothing_without_the_task_context_property() throws Exception {
        io.vertx.core.Context duplicated = VertxContext.createNewDuplicatedContext(vertx.getOrCreateContext());
        io.vertx.core.Context requestContext = VertxContext.createNewDuplicatedContext(vertx.getOrCreateContext());

        runOn(duplicated, () -> filter.filter(request(null, requestContext)));

        assertThat(QuarkusContextStorage.getOtelContext(duplicated)).isNull();
        assertThat(QuarkusContextStorage.getOtelContext(requestContext)).isNull();
    }

    @Test
    @DisplayName("test_reattaches_the_task_context_when_the_request_is_sent")
    void test_reattaches_the_task_context_when_the_request_is_sent() throws Exception {
        io.vertx.core.Context requestContext = VertxContext.createNewDuplicatedContext(vertx.getOrCreateContext());
        filter.filter(request(taskContext, requestContext));
        // What the REST client's context propagation does when it switches to the request context
        QuarkusContextStorage.INSTANCE.attach(requestContext, Context.root());

        runOn(requestContext, () -> filter.customizeRequest(mock(HttpClientRequest.class)));

        assertThat(QuarkusContextStorage.getOtelContext(requestContext)).isSameAs(taskContext);
    }

    @Test
    @DisplayName("test_does_not_reattach_without_a_stored_task_context")
    void test_does_not_reattach_without_a_stored_task_context() throws Exception {
        io.vertx.core.Context requestContext = VertxContext.createNewDuplicatedContext(vertx.getOrCreateContext());
        QuarkusContextStorage.INSTANCE.attach(requestContext, Context.root());

        runOn(requestContext, () -> filter.customizeRequest(mock(HttpClientRequest.class)));

        assertThat(QuarkusContextStorage.getOtelContext(requestContext)).isSameAs(Context.root());
    }

    @Test
    @DisplayName("test_does_not_reattach_without_a_current_vertx_context")
    void test_does_not_reattach_without_a_current_vertx_context() {
        assertThat(Vertx.currentContext()).isNull();

        filter.customizeRequest(mock(HttpClientRequest.class));

        assertThat(Vertx.currentContext()).isNull();
    }

    private static ClientRequestContext request(Context task, io.vertx.core.Context requestContext) {
        ClientRequestContext request = mock(ClientRequestContext.class);
        when(request.getProperty(TASK_CONTEXT_PROPERTY)).thenReturn(task);
        when(request.getProperty(REQUEST_VERTX_CONTEXT_PROPERTY)).thenReturn(requestContext);
        return request;
    }

    private static void runOn(io.vertx.core.Context vertxContext, Runnable action) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        vertxContext.runOnContext(ignored -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        done.get(5, TimeUnit.SECONDS);
    }
}
