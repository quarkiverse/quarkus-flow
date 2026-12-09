package io.quarkiverse.flow.oidc.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData;
import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationDataClient;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkiverse.flow.dsl.FlowDSL;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.OidcClients;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.helpers.test.UniAssertSubscriber;

class OidcWorkflowRegistrarTest {

    private OidcClientWorkflowRegistrar listener;
    private OidcClients oidcClients;
    private OidcClientRegistry registry;
    private FlowOidcConfig config;
    private OidcConfigResolver configResolver;

    @BeforeEach
    void setUp() {
        oidcClients = mock(OidcClients.class);
        registry = mock(OidcClientRegistry.class);
        config = mock(FlowOidcConfig.class);
        configResolver = mock(OidcConfigResolver.class);

        when(config.connectionTimeout()).thenReturn(Duration.ofSeconds(10));
        when(config.creationTimeout()).thenReturn(Duration.ofSeconds(10));

        // Mock timeout resolution - return default timeouts for all workflows/tasks
        when(configResolver.resolveCreationTimeout(any(), any(), any())).thenReturn(Duration.ofSeconds(10));
        when(configResolver.resolveConnectionTimeout(any(), any(), any())).thenReturn(Duration.ofSeconds(10));
        when(configResolver.namedConnectionTimeout(any())).thenReturn(Duration.ofSeconds(10));

        // Mock successful client creation
        OidcClient mockClient = mock(OidcClient.class);
        Uni<OidcClient> clientUni = Uni.createFrom().item(mockClient);
        when(oidcClients.newClient(any())).thenReturn(clientUni);

        listener = new OidcClientWorkflowRegistrar();
        listener.oidcClients = oidcClients;
        listener.registry = registry;
        listener.config = config;
        listener.configResolver = configResolver;
    }

    @Test
    @DisplayName("Named policy without routing override - uses policy name")
    void named_policy_no_override_uses_policy_name() {
        // Given: workflow with named policy "keycloak"
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .use(use -> use.authentications(auth -> auth.authentication("keycloak", a -> a.oauth2(
                        oauth2 -> oauth2.authority("https://auth.example.com")
                                .grant(OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS)))))
                .build();

        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);

        // No routing override
        when(configResolver.resolveOidcClientName(eq(workflowId), eq(null), eq("keycloak")))
                .thenReturn(Optional.empty());

        // When
        listener.registerStaticOidcClientsFor(workflow);

        // Then: registry should be called with "keycloak"
        ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
        verify(registry).register(nameCaptor.capture(), any(), any());
        assertThat(nameCaptor.getValue()).isEqualTo("keycloak");
    }

    @Test
    @DisplayName("Named policy with routing override - uses override name")
    void named_policy_with_override_uses_override_name() {
        // Given: workflow with named policy "keycloak"
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .use(use -> use.authentications(auth -> auth.authentication("keycloak", a -> a.oauth2(
                        oauth2 -> oauth2.authority("https://auth.example.com")
                                .grant(OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS)))))
                .build();

        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);

        // Routing override to "prodKeycloak"
        when(configResolver.resolveOidcClientName(eq(workflowId), eq(null), eq("keycloak")))
                .thenReturn(Optional.of("prodKeycloak"));

        // When
        listener.registerStaticOidcClientsFor(workflow);

        // Then: registry should be called with "prodKeycloak"
        ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
        verify(registry).register(nameCaptor.capture(), any(), any());
        assertThat(nameCaptor.getValue()).isEqualTo("prodKeycloak");
    }

    @Test
    @DisplayName("Inline auth without routing override - uses composite name")
    void inline_auth_no_override_uses_composite_name() {
        // Given: workflow with inline auth on task "payment"
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .tasks(FlowDSL.call(
                        FlowDSL.http("payment")
                                .post()
                                .uri(URI.create("https://api.example.com/payment"),
                                        FlowDSL.oauth2("https://auth.example.com",
                                                OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS,
                                                "client", "secret",
                                                e -> e.token("/oauth2/token")))))
                .build();

        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);

        // No routing override (task name is auto-generated, use any())
        when(configResolver.resolveOidcClientName(eq(workflowId), any(String.class), eq(null)))
                .thenReturn(Optional.empty());

        // When
        listener.registerStaticOidcClientsFor(workflow);

        // Then: registry should be called with composite name (task name is auto-generated by DSL)
        ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
        verify(registry).register(nameCaptor.capture(), any(), any());
        assertThat(nameCaptor.getValue()).startsWith("acme:orders:1.0.0.task.");
    }

    @Test
    @DisplayName("Inline auth with task-level routing override - uses override name")
    void inline_auth_with_task_override_uses_override_name() {
        // Given: workflow with inline auth on task "payment"
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .tasks(FlowDSL.call(
                        FlowDSL.http("payment")
                                .post()
                                .uri(URI.create("https://api.example.com/payment"),
                                        FlowDSL.oauth2("https://auth.example.com",
                                                OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS,
                                                "client", "secret",
                                                e -> e.token("/oauth2/token")))))
                .build();

        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);

        // Routing override via quarkus.flow.oidc.orders.task.payment.name=customPaymentAuth
        when(configResolver.resolveOidcClientName(eq(workflowId), any(String.class), eq(null)))
                .thenReturn(Optional.of("customPaymentAuth"));

        // When
        listener.registerStaticOidcClientsFor(workflow);

        // Then: registry should be called with "customPaymentAuth"
        ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
        verify(registry).register(nameCaptor.capture(), any(), any());
        assertThat(nameCaptor.getValue()).isEqualTo("customPaymentAuth");
    }

    @Test
    @DisplayName("Inline auth with workflow-level routing override - uses override name")
    void inline_auth_with_workflow_override_uses_override_name() {
        // Given: workflow with inline auth on task "payment"
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .tasks(FlowDSL.call(
                        FlowDSL.http("payment")
                                .post()
                                .uri(URI.create("https://api.example.com/payment"),
                                        FlowDSL.oauth2("https://auth.example.com",
                                                OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS,
                                                "client", "secret",
                                                e -> e.token("/oauth2/token")))))
                .build();

        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);

        // Routing override via quarkus.flow.oidc.orders.name=ordersAuth
        when(configResolver.resolveOidcClientName(eq(workflowId), any(String.class), eq(null)))
                .thenReturn(Optional.of("ordersAuth"));

        // When
        listener.registerStaticOidcClientsFor(workflow);

        // Then: registry should be called with "ordersAuth"
        ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
        verify(registry).register(nameCaptor.capture(), any(), any());
        assertThat(nameCaptor.getValue()).isEqualTo("ordersAuth");
    }

    @Test
    @DisplayName("User-configured client exists - skips creation but registers policy")
    void user_configured_client_exists_skips_creation() {
        // Given: workflow with named policy "keycloak"
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .use(use -> use.authentications(auth -> auth.authentication("keycloak", a -> a.oauth2(
                        oauth2 -> oauth2.authority("https://auth.example.com")
                                .grant(OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS)))))
                .build();

        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);

        // No routing override
        when(configResolver.resolveOidcClientName(eq(workflowId), eq(null), eq("keycloak")))
                .thenReturn(Optional.empty());

        // User already configured "keycloak" client - skip via registry check
        OidcClient existingClient = mock(OidcClient.class);
        when(registry.get("keycloak")).thenReturn(existingClient);

        // When
        listener.registerStaticOidcClientsFor(workflow);

        // Then: should skip creation but still register policy for endpoint matching
        verify(oidcClients, never()).newClient(any());
        verify(registry, times(1)).register(eq("keycloak"), eq(existingClient), any(EndpointKey.class));
    }

    @Test
    @DisplayName("Client already in registry - skips creation but registers policy")
    void client_already_in_registry_skips_creation() {
        // Given: workflow with named policy "keycloak"
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .use(use -> use.authentications(auth -> auth.authentication("keycloak", a -> a.oauth2(
                        oauth2 -> oauth2.authority("https://auth.example.com")
                                .grant(OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS)))))
                .build();

        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);

        // No routing override
        when(configResolver.resolveOidcClientName(eq(workflowId), eq(null), eq("keycloak")))
                .thenReturn(Optional.empty());

        // Not in user config
        when(oidcClients.getClient("keycloak")).thenReturn(null);

        // But already in our registry
        OidcClient existingClient = mock(OidcClient.class);
        when(registry.get("keycloak")).thenReturn(existingClient);

        // When
        listener.registerStaticOidcClientsFor(workflow);

        // Then: should skip creation but still register policy for endpoint matching
        verify(oidcClients, never()).newClient(any());
        verify(registry, times(1)).register(eq("keycloak"), eq(existingClient), any(EndpointKey.class));
    }

    @Test
    @DisplayName("Multiple policies in same workflow - all registered correctly")
    void multiple_policies_all_registered() {
        // Given: workflow with both named and inline auth
        Workflow workflow = FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .use(use -> use.authentications(auth -> auth.authentication("keycloak", a -> a.oauth2(
                        oauth2 -> oauth2.authority("https://auth.example.com")
                                .grant(OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS)))))
                .tasks(
                        FlowDSL.call(FlowDSL.http("auth-task").uri(URI.create("https://api1.example.com"),
                                FlowDSL.use("keycloak"))),
                        FlowDSL.call(FlowDSL.http("payment")
                                .post()
                                .uri(URI.create("https://api.example.com/payment"),
                                        FlowDSL.oauth2("https://auth.example.com",
                                                OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS,
                                                "client", "secret",
                                                e -> e.token("/oauth2/token")))))
                .build();

        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);

        // No routing overrides
        when(configResolver.resolveOidcClientName(eq(workflowId), eq(null), eq("keycloak")))
                .thenReturn(Optional.empty());
        when(configResolver.resolveOidcClientName(eq(workflowId), any(String.class), eq(null)))
                .thenReturn(Optional.empty());

        // When
        listener.registerStaticOidcClientsFor(workflow);

        // Then: both should be registered
        ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
        verify(registry, org.mockito.Mockito.times(2)).register(nameCaptor.capture(), any(), any());

        // Named policy uses exact name, inline uses auto-generated task name
        assertThat(nameCaptor.getAllValues()).contains("keycloak");
        assertThat(nameCaptor.getAllValues().stream()
                .filter(n -> n.startsWith("acme:orders:1.0.0.task."))
                .count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Policy with unsupported client authentication fails registration when tokens are not propagated")
    void unsupported_client_authentication_fails_registration_without_propagation() {
        Workflow workflow = privateKeyJwtWorkflow();

        assertThatThrownBy(() -> listener.registerStaticOidcClientsFor(workflow))
                .isInstanceOf(IllegalStateException.class)
                .rootCause().hasMessageContaining("PRIVATE_KEY_JWT client authentication is not supported");
    }

    @Test
    @DisplayName("Policy whose tokens are propagated is not turned into a client, so its unused settings can't fail startup")
    void propagated_policy_skips_client_creation() {
        Workflow workflow = privateKeyJwtWorkflow();
        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);
        when(configResolver.resolveOidcClientName(eq(workflowId), eq(null), eq("keycloak")))
                .thenReturn(Optional.empty());
        when(configResolver.resolveTokenPropagation(eq(workflowId), eq(null), eq("keycloak"))).thenReturn(true);

        listener.registerStaticOidcClientsFor(workflow);

        verify(oidcClients, never()).newClient(any());
        verify(registry, never()).register(any(String.class), any(), any());
    }

    @Test
    @DisplayName("Policy whose tokens are propagated still maps its existing client, for tasks that don't propagate")
    void propagated_policy_still_registers_existing_client() {
        Workflow workflow = privateKeyJwtWorkflow();
        WorkflowDefinitionId workflowId = WorkflowDefinitionId.of(workflow);
        when(configResolver.resolveOidcClientName(eq(workflowId), eq(null), eq("keycloak")))
                .thenReturn(Optional.empty());
        when(configResolver.resolveTokenPropagation(eq(workflowId), eq(null), eq("keycloak"))).thenReturn(true);
        OidcClient existingClient = mock(OidcClient.class);
        when(registry.get("keycloak")).thenReturn(existingClient);

        listener.registerStaticOidcClientsFor(workflow);

        verify(oidcClients, never()).newClient(any());
        verify(registry).register(eq("keycloak"), eq(existingClient), any(EndpointKey.class));
    }

    private static Workflow privateKeyJwtWorkflow() {
        return FlowWorkflowBuilder.workflow("orders", "acme", "1.0.0")
                .use(use -> use.authentications(auth -> auth.authentication("keycloak", a -> a.oauth2(
                        oauth2 -> oauth2.authority("https://auth.example.com")
                                .grant(OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS)
                                .client(c -> c.id("client").secret("secret")
                                        .authentication(
                                                OAuth2AuthenticationDataClient.ClientAuthentication.PRIVATE_KEY_JWT))))))
                .build();
    }

    @Test
    @DisplayName("registerDynamicOidcClientFor - resolves the created client and registers it by endpoint, without blocking")
    void register_dynamic_client_resolves_and_registers() {
        // Given
        EndpointKey endpointKey = new EndpointKey(
                "https://auth.example.com", null, null, true,
                "client-id", "client-secret",
                OAuth2AuthenticationDataClient.ClientAuthentication.CLIENT_SECRET_POST,
                OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS,
                List.of(), List.of());

        // When
        Uni<OidcClient> result = listener.registerDynamicOidcClientFor(endpointKey, Duration.ofSeconds(10),
                Duration.ofSeconds(10));

        // Then: the Uni resolves without the caller ever blocking on it
        UniAssertSubscriber<OidcClient> subscriber = result.subscribe().withSubscriber(UniAssertSubscriber.create());
        subscriber.awaitItem(Duration.ofSeconds(1)).assertCompleted();
        verify(registry).register(subscriber.getItem(), endpointKey);
    }

    @Test
    @DisplayName("registerDynamicOidcClientFor - fails the Uni (does not block the calling thread) when creation exceeds creationTimeout")
    void register_dynamic_client_times_out_without_blocking() {
        // Given: client creation that never emits
        when(oidcClients.newClient(any())).thenReturn(Uni.createFrom().nothing());
        EndpointKey endpointKey = new EndpointKey(
                "https://auth.example.com", null, null, true,
                "client-id", "client-secret",
                OAuth2AuthenticationDataClient.ClientAuthentication.CLIENT_SECRET_POST,
                OAuth2AuthenticationData.OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS,
                List.of(), List.of());

        // When
        Uni<OidcClient> result = listener.registerDynamicOidcClientFor(endpointKey, Duration.ofMillis(50),
                Duration.ofSeconds(10));

        // Then
        UniAssertSubscriber<OidcClient> subscriber = result.subscribe().withSubscriber(UniAssertSubscriber.create());
        subscriber.awaitFailure(Duration.ofSeconds(1));
        verify(registry, never()).register(any(OidcClient.class), any());
    }
}
