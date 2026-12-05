package io.quarkiverse.flow.runner.resources;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import io.quarkiverse.flow.runner.model.ActiveInstancesResponse;
import io.quarkiverse.flow.runner.model.InstanceSnapshot;
import io.quarkiverse.flow.runner.security.NamespaceAuthorizationService;

@DisplayName("InstancesResource Tests")
class InstancesResourceTest {

    private InstancesResource resource;
    private WorkflowApplication mockApplication;
    private NamespaceAuthorizationService mockNamespaceAuth;

    @BeforeEach
    void setUp() {
        resource = new InstancesResource();
        mockApplication = mock(WorkflowApplication.class);
        resource.application = mockApplication;

        mockNamespaceAuth = mock(NamespaceAuthorizationService.class);
        // Default authorization for tests not specifically testing restrictions.
        when(mockNamespaceAuth.isNamespaceAuthorized(anyString())).thenReturn(true);

        WorkflowDefinitionLookup lookup = new WorkflowDefinitionLookup();
        lookup.application = mockApplication;
        lookup.namespaceAuth = mockNamespaceAuth;
        resource.definitionLookup = lookup;

        when(mockApplication.id()).thenReturn("runner-pod-0");
        when(mockApplication.workflowDefinitions()).thenReturn(Map.of());
    }

    // --- helpers ---

    private record Seed(String id, String name, String namespace, String version, WorkflowStatus status) {
    }

    private Seed seed(String id, String name, String namespace, String version, WorkflowStatus status) {
        return new Seed(id, name, namespace, version, status);
    }

    private WorkflowInstance instance(String id, WorkflowStatus status) {
        WorkflowInstance instance = mock(WorkflowInstance.class);
        when(instance.id()).thenReturn(id);
        when(instance.status()).thenReturn(status);
        when(instance.startedAt()).thenReturn(Instant.now());
        return instance;
    }

    private void seedDefinitions(Seed... seeds) {
        Map<WorkflowDefinitionId, List<WorkflowInstance>> grouped = new LinkedHashMap<>();
        for (Seed s : seeds) {
            WorkflowDefinitionId id = new WorkflowDefinitionId(s.namespace(), s.name(), s.version());
            grouped.computeIfAbsent(id, k -> new ArrayList<>()).add(instance(s.id(), s.status()));
        }

        Map<WorkflowDefinitionId, WorkflowDefinition> definitions = new LinkedHashMap<>();
        grouped.forEach((id, instances) -> {
            WorkflowDefinition definition = mock(WorkflowDefinition.class);
            when(definition.id()).thenReturn(id);
            when(definition.activeInstances()).thenReturn(instances);
            definitions.put(id, definition);
        });

        when(mockApplication.workflowDefinitions()).thenReturn(definitions);
    }

    @SuppressWarnings("unchecked")
    private ActiveInstancesResponse body(Response response) {
        return (ActiveInstancesResponse) response.getEntity();
    }

    // --- tests: GET /q/flow/instances ---

    @Test
    @DisplayName("test_returns_empty_instances_and_application_id_when_registry_empty")
    void test_returns_empty_instances_and_application_id_when_registry_empty() {
        Response response = resource.listActiveInstances(null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).applicationId()).isEqualTo("runner-pod-0");
        assertThat(body(response).instances()).isEmpty();
    }

    @Test
    @DisplayName("test_returns_all_instances_across_definitions_when_no_status_filter")
    void test_returns_all_instances_across_definitions_when_no_status_filter() {
        seedDefinitions(
                seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-b", "default", "1.0.0", WorkflowStatus.WAITING),
                seed("i3", "flow-a", "default", "2.0.0", WorkflowStatus.SUSPENDED));

        Response response = resource.listActiveInstances(null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).instances()).hasSize(3);
        assertThat(body(response).applicationId()).isEqualTo("runner-pod-0");
    }

    @Test
    @DisplayName("test_filters_by_status")
    void test_filters_by_status() {
        seedDefinitions(
                seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-b", "default", "1.0.0", WorkflowStatus.SUSPENDED),
                seed("i3", "flow-a", "default", "2.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstances(WorkflowStatus.RUNNING);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).instances()).hasSize(2);
        assertThat(body(response).instances()).extracting(InstanceSnapshot::status)
                .containsOnly(WorkflowStatus.RUNNING);
    }

    @Test
    @DisplayName("test_returns_all_for_admin_bypassing_namespace_filter")
    void test_returns_all_for_admin_bypassing_namespace_filter() {
        // Admin bypass is decided by NamespaceAuthorizationService; from the resource's
        // perspective this looks identical to "authorized for every namespace".
        when(mockNamespaceAuth.isNamespaceAuthorized(anyString())).thenReturn(true);
        seedDefinitions(
                seed("i1", "flow-a", "ns1", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-b", "ns2", "1.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstances(null);

        assertThat(body(response).instances()).hasSize(2);
    }

    @Test
    @DisplayName("test_returns_all_when_namespace_validation_disabled")
    void test_returns_all_when_namespace_validation_disabled() {
        // Validation-disabled is decided by NamespaceAuthorizationService; from the resource's
        // perspective this looks identical to "authorized for every namespace".
        when(mockNamespaceAuth.isNamespaceAuthorized(anyString())).thenReturn(true);
        seedDefinitions(
                seed("i1", "flow-a", "ns1", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-b", "ns2", "1.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstances(null);

        assertThat(body(response).instances()).hasSize(2);
    }

    @Test
    @DisplayName("test_filters_by_authorized_namespaces")
    void test_filters_by_authorized_namespaces() {
        when(mockNamespaceAuth.isNamespaceAuthorized(anyString())).thenReturn(false);
        when(mockNamespaceAuth.isNamespaceAuthorized("ns1")).thenReturn(true);
        seedDefinitions(
                seed("i1", "flow-a", "ns1", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-b", "ns2", "1.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstances(null);

        assertThat(body(response).instances()).hasSize(1);
        assertThat(body(response).instances().get(0).workflowNamespace()).isEqualTo("ns1");
    }

    @Test
    @DisplayName("test_returns_empty_when_no_authorized_namespaces")
    void test_returns_empty_when_no_authorized_namespaces() {
        when(mockNamespaceAuth.isNamespaceAuthorized(anyString())).thenReturn(false);
        seedDefinitions(seed("i1", "flow-a", "ns1", "1.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstances(null);

        assertThat(body(response).instances()).isEmpty();
    }

    // --- tests: GET /q/flow/instances/{namespace}/{name} (latest version) ---

    @Test
    @DisplayName("test_latest_version_endpoint_resolves_highest_version")
    void test_latest_version_endpoint_resolves_highest_version() {
        seedDefinitions(
                seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-a", "default", "2.0.0", WorkflowStatus.RUNNING),
                seed("i3", "flow-b", "default", "1.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstancesForWorkflow("default", "flow-a", null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).instances()).hasSize(1);
        assertThat(body(response).instances().get(0).instanceId()).isEqualTo("i2");
    }

    @Test
    @DisplayName("test_latest_version_endpoint_no_match_returns_404")
    void test_latest_version_endpoint_no_match_returns_404() {
        seedDefinitions(seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstancesForWorkflow("default", "unknown-flow", null);

        assertThat(response.getStatus()).isEqualTo(404);
    }

    // --- tests: GET /q/flow/instances/{namespace}/{name}/{version} ---

    @Test
    @DisplayName("test_scoped_endpoint_filters_by_namespace_name_and_version")
    void test_scoped_endpoint_filters_by_namespace_name_and_version() {
        seedDefinitions(
                seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-a", "default", "2.0.0", WorkflowStatus.RUNNING),
                seed("i3", "flow-a", "other-ns", "1.0.0", WorkflowStatus.RUNNING),
                seed("i4", "flow-b", "default", "1.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstancesForWorkflowVersion("default", "flow-a", "1.0.0", null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).instances()).hasSize(1);
        assertThat(body(response).instances().get(0).instanceId()).isEqualTo("i1");
    }

    @Test
    @DisplayName("test_scoped_endpoint_filters_by_status")
    void test_scoped_endpoint_filters_by_status() {
        seedDefinitions(
                seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-a", "default", "1.0.0", WorkflowStatus.SUSPENDED));

        Response response = resource.listActiveInstancesForWorkflowVersion("default", "flow-a", "1.0.0",
                WorkflowStatus.SUSPENDED);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).instances()).hasSize(1);
        assertThat(body(response).instances().get(0).instanceId()).isEqualTo("i2");
    }

    @Test
    @DisplayName("test_scoped_endpoint_no_match_returns_404")
    void test_scoped_endpoint_no_match_returns_404() {
        seedDefinitions(seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING));

        Response response = resource.listActiveInstancesForWorkflowVersion("default", "flow-a", "9.9.9", null);

        assertThat(response.getStatus()).isEqualTo(404);
    }

    // --- tests: deprecated GET /q/flow/{namespace}/{name}[/{version}]/instances ---

    @Test
    @DisplayName("test_deprecated_latest_version_endpoint_delegates_to_new_endpoint")
    @SuppressWarnings("removal")
    void test_deprecated_latest_version_endpoint_delegates_to_new_endpoint() {
        seedDefinitions(
                seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-a", "default", "2.0.0", WorkflowStatus.RUNNING));

        Response response = resource.deprecatedListActiveInstancesForWorkflow("default", "flow-a", null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).instances()).extracting(InstanceSnapshot::instanceId).containsExactly("i2");
    }

    @Test
    @DisplayName("test_deprecated_scoped_endpoint_delegates_to_new_endpoint")
    @SuppressWarnings("removal")
    void test_deprecated_scoped_endpoint_delegates_to_new_endpoint() {
        seedDefinitions(
                seed("i1", "flow-a", "default", "1.0.0", WorkflowStatus.RUNNING),
                seed("i2", "flow-a", "default", "1.0.0", WorkflowStatus.SUSPENDED));

        Response response = resource.deprecatedListActiveInstancesForWorkflowVersion("default", "flow-a", "1.0.0",
                WorkflowStatus.SUSPENDED);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).instances()).extracting(InstanceSnapshot::instanceId).containsExactly("i2");
        assertThat(resource.deprecatedListActiveInstancesForWorkflowVersion("default", "flow-a", "9.9.9", null)
                .getStatus()).isEqualTo(404);
    }
}
