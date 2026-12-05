package io.quarkiverse.flow.providers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;

import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.ClientRequestContext;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.flow.internal.FlowHttpClientRequestFilter;

class HttpClientProviderRequestFilterTest {

    @Test
    @DisplayName("test_registers_every_filter_with_its_priority")
    void test_registers_every_filter_with_its_priority() {
        ClientBuilder builder = mock(ClientBuilder.class);
        FlowHttpClientRequestFilter first = new PrioritizedFilter(1);
        FlowHttpClientRequestFilter second = ClientRequestContext::getUri;

        assertThat(HttpClientProvider.registerRequestFilters(builder, List.of(first, second))).isSameAs(builder);

        verify(builder).register(first, 1);
        verify(builder).register(second, Priorities.USER);
    }

    @Test
    @DisplayName("test_registers_nothing_without_filters")
    void test_registers_nothing_without_filters() {
        ClientBuilder builder = mock(ClientBuilder.class);

        HttpClientProvider.registerRequestFilters(builder, List.of());

        verify(builder, never()).register(any(Object.class), anyInt());
    }

    @Test
    @DisplayName("test_no_filters_are_discovered_without_registrations")
    void test_no_filters_are_discovered_without_registrations() {
        assertThat(FlowHttpClientRequestFilter.all()).isEmpty();
    }

    private record PrioritizedFilter(int priority) implements FlowHttpClientRequestFilter {
        @Override
        public void filter(ClientRequestContext requestContext) {
        }
    }
}
