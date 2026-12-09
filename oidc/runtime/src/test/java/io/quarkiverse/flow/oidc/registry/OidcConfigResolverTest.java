package io.quarkiverse.flow.oidc.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkus.oidc.client.runtime.OidcClientConfig;
import io.quarkus.oidc.client.runtime.OidcClientsConfig;

class OidcConfigResolverTest {

    private FlowOidcConfig flowOidcConfig;
    private OidcClientsConfig oidcClientsConfig;
    private OidcConfigResolver resolver;

    private Map<String, FlowOidcConfig.ClientOverrideConfig> clientOverrides;
    private Map<String, OidcClientConfig> namedClients;

    @BeforeEach
    void setUp() {
        flowOidcConfig = mock(FlowOidcConfig.class);
        oidcClientsConfig = mock(OidcClientsConfig.class);

        clientOverrides = new HashMap<>();
        namedClients = new HashMap<>();

        when(flowOidcConfig.client()).thenReturn(clientOverrides);
        when(oidcClientsConfig.namedClients()).thenReturn(namedClients);
        when(flowOidcConfig.creationTimeout()).thenReturn(Duration.ofSeconds(10));
        when(flowOidcConfig.connectionTimeout()).thenReturn(Duration.ofSeconds(10));

        resolver = new OidcConfigResolver(flowOidcConfig, oidcClientsConfig);
    }

    // ========== Connection Timeout Resolution Tests ==========

    @Test
    @DisplayName("resolveConnectionTimeout returns global default when no overrides")
    void test_resolveConnectionTimeout_global_default() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("resolveConnectionTimeout uses task-level full override (highest priority)")
    void test_resolveConnectionTimeout_task_level_full() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        String taskName = "my-task";

        // Set up all levels to verify task-level full wins
        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20)); // workflow short
        addConnectionTimeoutOverride("test-ns:test-workflow", Duration.ofSeconds(25)); // workflow medium
        addConnectionTimeoutOverride("test-ns:test-workflow:1.0.0", Duration.ofSeconds(30)); // workflow full
        addConnectionTimeoutOverride("test-workflow.task.my-task", Duration.ofSeconds(35)); // task short
        addConnectionTimeoutOverride("test-ns:test-workflow.task.my-task", Duration.ofSeconds(40)); // task medium
        addConnectionTimeoutOverride("test-ns:test-workflow:1.0.0.task.my-task", Duration.ofSeconds(45)); // task full ← wins

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, taskName, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(45));
    }

    @Test
    @DisplayName("resolveConnectionTimeout falls back to task-level medium when full not present")
    void test_resolveConnectionTimeout_task_level_medium() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        String taskName = "my-task";

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20));
        addConnectionTimeoutOverride("test-ns:test-workflow.task.my-task", Duration.ofSeconds(40)); // ← wins

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, taskName, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(40));
    }

    @Test
    @DisplayName("resolveConnectionTimeout falls back to task-level short when medium not present")
    void test_resolveConnectionTimeout_task_level_short() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        String taskName = "my-task";

        addConnectionTimeoutOverride("test-workflow.task.my-task", Duration.ofSeconds(35)); // ← wins

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, taskName, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(35));
    }

    @Test
    @DisplayName("resolveConnectionTimeout uses workflow-level full when no task overrides")
    void test_resolveConnectionTimeout_workflow_level_full() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20));
        addConnectionTimeoutOverride("test-ns:test-workflow", Duration.ofSeconds(25));
        addConnectionTimeoutOverride("test-ns:test-workflow:1.0.0", Duration.ofSeconds(30)); // ← wins

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("resolveConnectionTimeout uses workflow-level medium when full not present")
    void test_resolveConnectionTimeout_workflow_level_medium() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20));
        addConnectionTimeoutOverride("test-ns:test-workflow", Duration.ofSeconds(25)); // ← wins

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(25));
    }

    @Test
    @DisplayName("resolveConnectionTimeout uses workflow-level short when medium not present")
    void test_resolveConnectionTimeout_workflow_level_short() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20)); // ← wins

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(20));
    }

    @Test
    @DisplayName("resolveConnectionTimeout uses named policy override")
    void test_resolveConnectionTimeout_named_policy() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        String authPolicyName = "my-keycloak-policy";

        addConnectionTimeoutOverride(authPolicyName, Duration.ofSeconds(50));

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, authPolicyName);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(50));
    }

    @Test
    @DisplayName("resolveConnectionTimeout task-level beats named policy")
    void test_resolveConnectionTimeout_task_beats_named_policy() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        String taskName = "my-task";
        String authPolicyName = "my-policy";

        addConnectionTimeoutOverride("test-workflow.task.my-task", Duration.ofSeconds(35)); // task short
        addConnectionTimeoutOverride(authPolicyName, Duration.ofSeconds(50)); // named policy

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, taskName, authPolicyName);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(35)); // task wins
    }

    @Test
    @DisplayName("resolveConnectionTimeout workflow-level beats named policy")
    void test_resolveConnectionTimeout_workflow_beats_named_policy() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        String authPolicyName = "my-policy";

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20)); // workflow short
        addConnectionTimeoutOverride(authPolicyName, Duration.ofSeconds(50)); // named policy

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, authPolicyName);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(20)); // workflow wins
    }

    @Test
    @DisplayName("resolveConnectionTimeout handles null task name")
    void test_resolveConnectionTimeout_null_task_name() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20));

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(20));
    }

    @Test
    @DisplayName("resolveConnectionTimeout handles blank task name")
    void test_resolveConnectionTimeout_blank_task_name() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20));

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, "", null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(20));
    }

    @Test
    @DisplayName("resolveConnectionTimeout handles null auth policy name")
    void test_resolveConnectionTimeout_null_auth_policy() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20));

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(20));
    }

    @Test
    @DisplayName("resolveConnectionTimeout handles blank auth policy name")
    void test_resolveConnectionTimeout_blank_auth_policy() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addConnectionTimeoutOverride("test-workflow", Duration.ofSeconds(20));

        Duration timeout = resolver.resolveConnectionTimeout(workflowId, null, "");

        assertThat(timeout).isEqualTo(Duration.ofSeconds(20));
    }

    // ========== Creation Timeout Resolution Tests (verify existing behavior) ==========

    @Test
    @DisplayName("resolveCreationTimeout returns global default when no overrides")
    void test_resolveCreationTimeout_global_default() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        Duration timeout = resolver.resolveCreationTimeout(workflowId, null, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("resolveCreationTimeout uses task-level full override")
    void test_resolveCreationTimeout_task_level_full() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        String taskName = "my-task";

        addCreationTimeoutOverride("test-ns:test-workflow:1.0.0.task.my-task", Duration.ofSeconds(45));

        Duration timeout = resolver.resolveCreationTimeout(workflowId, taskName, null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(45));
    }

    // ========== Named Client Connection Timeout Tests ==========

    @Test
    @DisplayName("namedConnectionTimeout returns named client timeout when configured")
    void test_namedConnectionTimeout_uses_named_client() {
        String clientName = "my-keycloak-client";
        OidcClientConfig clientConfig = mock(OidcClientConfig.class);
        when(clientConfig.connectionTimeout()).thenReturn(Duration.ofSeconds(30));

        namedClients.put(clientName, clientConfig);

        Duration timeout = resolver.namedConnectionTimeout(clientName);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("namedConnectionTimeout falls back to global when named client has no timeout")
    void test_namedConnectionTimeout_fallback_when_no_client_timeout() {
        String clientName = "my-keycloak-client";
        OidcClientConfig clientConfig = mock(OidcClientConfig.class);
        when(clientConfig.connectionTimeout()).thenReturn(null);

        namedClients.put(clientName, clientConfig);

        Duration timeout = resolver.namedConnectionTimeout(clientName);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(10)); // global fallback
    }

    @Test
    @DisplayName("namedConnectionTimeout falls back to global when client not found")
    void test_namedConnectionTimeout_fallback_when_client_not_found() {
        Duration timeout = resolver.namedConnectionTimeout("non-existent-client");

        assertThat(timeout).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("namedConnectionTimeout falls back to global when client name is null")
    void test_namedConnectionTimeout_fallback_when_null() {
        Duration timeout = resolver.namedConnectionTimeout(null);

        assertThat(timeout).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("resolveTokenPropagation returns false when no overrides")
    void test_resolveTokenPropagation_default_false() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        assertThat(resolver.resolveTokenPropagation(workflowId, "my-task", "my-policy")).isFalse();
    }

    @Test
    @DisplayName("resolveTokenPropagation applies a workflow-level value to its tasks")
    void test_resolveTokenPropagation_workflow_level() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addTokenPropagationOverride("test-workflow", Optional.of(true)); // workflow short

        assertThat(resolver.resolveTokenPropagation(workflowId, "my-task", null)).isTrue();
    }

    @Test
    @DisplayName("resolveTokenPropagation lets a task-level value override the workflow-level one")
    void test_resolveTokenPropagation_task_level_overrides_workflow() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addTokenPropagationOverride("test-ns:test-workflow:1.0.0", Optional.of(true)); // workflow full
        addTokenPropagationOverride("test-workflow.task.my-task", Optional.of(false)); // task short ← wins

        assertThat(resolver.resolveTokenPropagation(workflowId, "my-task", null)).isFalse();
        assertThat(resolver.resolveTokenPropagation(workflowId, "other-task", null)).isTrue();
    }

    @Test
    @DisplayName("resolveTokenPropagation skips a more specific entry that doesn't set token-propagation.enabled")
    void test_resolveTokenPropagation_skips_unset_entries() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addTokenPropagationOverride("test-workflow", Optional.of(true)); // workflow short
        // Task entry that only routes to a named client
        addTokenPropagationOverride("test-ns:test-workflow:1.0.0.task.my-task", Optional.empty());
        when(clientOverrides.get("test-ns:test-workflow:1.0.0.task.my-task").name())
                .thenReturn(Optional.of("named-client"));

        assertThat(resolver.resolveTokenPropagation(workflowId, "my-task", null)).isTrue();
    }

    @Test
    @DisplayName("resolveTokenPropagation uses the named authentication policy when no workflow or task key matches")
    void test_resolveTokenPropagation_named_policy() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addTokenPropagationOverride("my-policy", Optional.of(true));

        assertThat(resolver.resolveTokenPropagation(workflowId, "my-task", "my-policy")).isTrue();
        assertThat(resolver.resolveTokenPropagation(workflowId, "my-task", null)).isFalse();
    }

    @Test
    @DisplayName("resolveTokenPropagation prefers the workflow/task cascade over the named authentication policy")
    void test_resolveTokenPropagation_cascade_wins_over_named_policy() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        addTokenPropagationOverride("my-policy", Optional.of(true));
        addTokenPropagationOverride("test-ns:test-workflow", Optional.of(false)); // workflow medium ← wins

        assertThat(resolver.resolveTokenPropagation(workflowId, "my-task", "my-policy")).isFalse();
    }

    // ========== Helper Methods ==========

    // ========== Subject Token Resolution Tests ==========

    @Test
    @DisplayName("subject_token_settings_fall_back_to_the_global_values")
    void subject_token_settings_fall_back_to_the_global_values() {
        globalSubjectToken("subjectToken", true, Optional.empty());
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");

        assertThat(resolver.resolveSubjectInputKey(workflowId, "my-task", "my-policy")).isEqualTo("subjectToken");
        assertThat(resolver.resolveSecurityIdentityEnabled(workflowId, "my-task", "my-policy")).isTrue();
        assertThat(resolver.resolveSecurityIdentityAttribute(workflowId, "my-task", "my-policy")).isEmpty();
    }

    @Test
    @DisplayName("subject_token_settings_follow_the_cascade_per_property")
    void subject_token_settings_follow_the_cascade_per_property() {
        globalSubjectToken("subjectToken", true, Optional.of("global.token"));
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        addSubjectTokenOverride("test-ns:test-workflow", Optional.of("authToken"), Optional.empty(),
                Optional.of("workflow.token"));
        // Only sets the attribute: the input key still comes from the workflow entry
        addSubjectTokenOverride("test-ns:test-workflow:1.0.0.task.charge", Optional.empty(), Optional.empty(),
                Optional.of("payments.token"));
        addSubjectTokenOverride("test-ns:test-workflow:1.0.0.task.audit", Optional.empty(), Optional.of(false),
                Optional.empty());

        assertThat(resolver.resolveSubjectInputKey(workflowId, "charge", null)).isEqualTo("authToken");
        assertThat(resolver.resolveSecurityIdentityAttribute(workflowId, "charge", null)).contains("payments.token");
        assertThat(resolver.resolveSecurityIdentityAttribute(workflowId, "list", null)).contains("workflow.token");
        assertThat(resolver.resolveSecurityIdentityEnabled(workflowId, "audit", null)).isFalse();
        assertThat(resolver.resolveSecurityIdentityEnabled(workflowId, "charge", null)).isTrue();
    }

    @Test
    @DisplayName("subject_token_settings_use_the_named_policy_after_the_workflow_cascade")
    void subject_token_settings_use_the_named_policy_after_the_workflow_cascade() {
        globalSubjectToken("subjectToken", true, Optional.empty());
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        addSubjectTokenOverride("my-policy", Optional.of("policyToken"), Optional.empty(), Optional.empty());

        assertThat(resolver.resolveSubjectInputKey(workflowId, "my-task", "my-policy")).isEqualTo("policyToken");
        assertThat(resolver.resolveSubjectInputKey(workflowId, "my-task", null)).isEqualTo("subjectToken");
    }

    @Test
    @DisplayName("exchange_refresh_token_is_off_unless_a_key_enables_it")
    void exchange_refresh_token_is_off_unless_a_key_enables_it() {
        WorkflowDefinitionId workflowId = createWorkflowId("test-ns", "test-workflow", "1.0.0");
        assertThat(resolver.resolveExchangeRefreshToken(workflowId, "charge", "my-policy")).isFalse();

        FlowOidcConfig.ExchangeRefreshTokenConfig refresh = mock(FlowOidcConfig.ExchangeRefreshTokenConfig.class);
        when(refresh.enabled()).thenReturn(Optional.of(true));
        FlowOidcConfig.ClientOverrideConfig override = mock(FlowOidcConfig.ClientOverrideConfig.class,
                org.mockito.Mockito.RETURNS_DEEP_STUBS);
        when(override.tokenExchange().refreshToken()).thenReturn(refresh);
        clientOverrides.put("test-ns:test-workflow", override);

        assertThat(resolver.resolveExchangeRefreshToken(workflowId, "charge", null)).isTrue();
    }

    private void globalSubjectToken(String inputKey, boolean enabled, Optional<String> attribute) {
        FlowOidcConfig.SecurityIdentityConfig identity = mock(FlowOidcConfig.SecurityIdentityConfig.class);
        when(identity.enabled()).thenReturn(enabled);
        when(identity.attribute()).thenReturn(attribute);
        FlowOidcConfig.SubjectTokenConfig subjectToken = mock(FlowOidcConfig.SubjectTokenConfig.class);
        when(subjectToken.inputKey()).thenReturn(inputKey);
        when(subjectToken.securityIdentity()).thenReturn(identity);
        when(flowOidcConfig.subjectToken()).thenReturn(subjectToken);
    }

    private void addSubjectTokenOverride(String key, Optional<String> inputKey, Optional<Boolean> enabled,
            Optional<String> attribute) {
        FlowOidcConfig.SecurityIdentityOverrideConfig identity = mock(FlowOidcConfig.SecurityIdentityOverrideConfig.class);
        when(identity.enabled()).thenReturn(enabled);
        when(identity.attribute()).thenReturn(attribute);
        FlowOidcConfig.SubjectTokenOverrideConfig subjectToken = mock(FlowOidcConfig.SubjectTokenOverrideConfig.class);
        when(subjectToken.inputKey()).thenReturn(inputKey);
        when(subjectToken.securityIdentity()).thenReturn(identity);
        FlowOidcConfig.ClientOverrideConfig config = mock(FlowOidcConfig.ClientOverrideConfig.class);
        when(config.subjectToken()).thenReturn(subjectToken);
        when(config.name()).thenReturn(Optional.empty());
        clientOverrides.put(key, config);
    }

    private WorkflowDefinitionId createWorkflowId(String namespace, String name, String version) {
        Workflow workflow = FlowWorkflowBuilder.workflow(name, namespace, version).build();
        return WorkflowDefinitionId.of(workflow);
    }

    private void addConnectionTimeoutOverride(String key, Duration timeout) {
        FlowOidcConfig.ClientOverrideConfig config = mock(FlowOidcConfig.ClientOverrideConfig.class);
        when(config.connectionTimeout()).thenReturn(timeout);
        when(config.creationTimeout()).thenReturn(Duration.ofSeconds(10)); // default
        when(config.name()).thenReturn(Optional.empty());
        clientOverrides.put(key, config);
    }

    private void addTokenPropagationOverride(String key, Optional<Boolean> enabled) {
        FlowOidcConfig.TokenPropagationConfig tokenPropagation = mock(FlowOidcConfig.TokenPropagationConfig.class);
        when(tokenPropagation.enabled()).thenReturn(enabled);
        FlowOidcConfig.ClientOverrideConfig config = mock(FlowOidcConfig.ClientOverrideConfig.class);
        when(config.tokenPropagation()).thenReturn(tokenPropagation);
        when(config.name()).thenReturn(Optional.empty());
        clientOverrides.put(key, config);
    }

    private void addCreationTimeoutOverride(String key, Duration timeout) {
        FlowOidcConfig.ClientOverrideConfig config = mock(FlowOidcConfig.ClientOverrideConfig.class);
        when(config.creationTimeout()).thenReturn(timeout);
        when(config.connectionTimeout()).thenReturn(Duration.ofSeconds(10)); // default
        when(config.name()).thenReturn(Optional.empty());
        clientOverrides.put(key, config);
    }
}
