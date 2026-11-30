package io.quarkiverse.flow.runner.security.kubernetes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.flow.runner.FlowRunnerConfig;

@DisplayName("Kubernetes in-cluster detection tests")
class KubernetesInClusterTest {

    private FlowRunnerConfig config;
    private FlowRunnerConfig.Security security;
    private FlowRunnerConfig.Security.Service service;
    private FlowRunnerConfig.Security.Service.Kubernetes kubernetes;

    @BeforeEach
    void setUp() {
        config = mock(FlowRunnerConfig.class);
        security = mock(FlowRunnerConfig.Security.class);
        service = mock(FlowRunnerConfig.Security.Service.class);
        kubernetes = mock(FlowRunnerConfig.Security.Service.Kubernetes.class);

        when(config.security()).thenReturn(security);
        when(security.service()).thenReturn(service);
        when(service.kubernetes()).thenReturn(kubernetes);
    }

    @Test
    @DisplayName("test_mechanism_active_when_enabled_true")
    void testMechanismActiveWhenEnabledTrue() {
        when(kubernetes.enabled()).thenReturn(FlowRunnerConfig.Security.Service.Kubernetes.Enabled.TRUE);

        assertThat(KubernetesInCluster.isMechanismActive(config)).isTrue();
    }

    @Test
    @DisplayName("test_mechanism_inactive_when_enabled_false")
    void testMechanismInactiveWhenEnabledFalse() {
        when(kubernetes.enabled()).thenReturn(FlowRunnerConfig.Security.Service.Kubernetes.Enabled.FALSE);

        assertThat(KubernetesInCluster.isMechanismActive(config)).isFalse();
    }

    @Test
    @DisplayName("test_mechanism_auto_requires_env_and_token_file")
    void testMechanismAutoRequiresEnvAndTokenFile() {
        // auto + not in cluster -> inactive
        assertThat(KubernetesInCluster.computeActive(
                FlowRunnerConfig.Security.Service.Kubernetes.Enabled.AUTO, false)).isFalse();
        // auto + in cluster -> active
        assertThat(KubernetesInCluster.computeActive(
                FlowRunnerConfig.Security.Service.Kubernetes.Enabled.AUTO, true)).isTrue();
        // auto config delegates to in-cluster detection
        when(kubernetes.enabled()).thenReturn(FlowRunnerConfig.Security.Service.Kubernetes.Enabled.AUTO);
        assertThat(KubernetesInCluster.isMechanismActive(config))
                .isEqualTo(KubernetesInCluster.isRunningInCluster());
    }

    @Test
    @DisplayName("test_compute_active_matrix")
    void testComputeActiveMatrix() {
        assertThat(KubernetesInCluster.computeActive(
                FlowRunnerConfig.Security.Service.Kubernetes.Enabled.TRUE, false)).isTrue();
        assertThat(KubernetesInCluster.computeActive(
                FlowRunnerConfig.Security.Service.Kubernetes.Enabled.TRUE, true)).isTrue();
        assertThat(KubernetesInCluster.computeActive(
                FlowRunnerConfig.Security.Service.Kubernetes.Enabled.FALSE, false)).isFalse();
        assertThat(KubernetesInCluster.computeActive(
                FlowRunnerConfig.Security.Service.Kubernetes.Enabled.FALSE, true)).isFalse();
    }

    @Test
    @DisplayName("test_is_running_in_cluster_reads_env_and_token_file")
    void testIsRunningInClusterReadsEnvAndTokenFile() {
        boolean expected = System.getenv("KUBERNETES_SERVICE_HOST") != null
                && java.nio.file.Files.isReadable(
                        java.nio.file.Path.of("/var/run/secrets/kubernetes.io/serviceaccount/token"));

        assertThat(KubernetesInCluster.isRunningInCluster()).isEqualTo(expected);
    }
}
