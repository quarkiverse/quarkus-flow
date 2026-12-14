package io.quarkiverse.flow.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkiverse.flow.deployment.FlowResourceCollectorProcessor.WorkflowFileCollector;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.maven.dependency.ResolvedDependency;
import io.quarkus.maven.dependency.ResolvedDependencyBuilder;

class FlowResourceCollectorProcessorTest {

    private static final String FLOW_DIR = "flow";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("direct_runtime_dependency_is_eligible_for_workflow_discovery")
    void direct_runtime_dependency_is_eligible_for_workflow_discovery() throws IOException {
        assertThat(FlowResourceCollectorProcessor.isEligibleDependency(
                dependency("workflow-library", "", true).setRuntimeCp().build())).isTrue();
    }

    @Test
    @DisplayName("transitive_dependency_is_not_eligible_for_workflow_discovery")
    void transitive_dependency_is_not_eligible_for_workflow_discovery() throws IOException {
        assertThat(FlowResourceCollectorProcessor.isEligibleDependency(
                dependency("workflow-library", "", false).setRuntimeCp().build())).isFalse();
    }

    @Test
    @DisplayName("direct_dependency_outside_the_runtime_classpath_is_not_eligible_for_workflow_discovery")
    void direct_dependency_outside_the_runtime_classpath_is_not_eligible_for_workflow_discovery() throws IOException {
        assertThat(FlowResourceCollectorProcessor.isEligibleDependency(
                dependency("workflow-library", "", true).setDeploymentCp().build())).isFalse();
    }

    @Test
    @DisplayName("only_direct_dependencies_contribute_workflows")
    void only_direct_dependencies_contribute_workflows() throws IOException {
        ResolvedDependency direct = dependency("direct-library", "", true).setRuntimeCp().build();
        ResolvedDependency transitive = dependency("transitive-library", "", false).setRuntimeCp().build();
        writeWorkflow(direct, "flow/direct.yaml", "library", "direct");
        writeWorkflow(transitive, "flow/transitive.yaml", "library", "transitive");

        WorkflowFileCollector collector = new WorkflowFileCollector(FLOW_DIR, false);
        collector.scanDirectDependencies(List.of(transitive, direct));

        assertThat(collector.workflows())
                .extracting(DiscoveredWorkflowBuildItem::specIdentifier)
                .containsExactly("library:direct:1.0.0");
    }

    @Test
    @DisplayName("transitive_dependency_cannot_fail_the_build_with_a_conflicting_workflow")
    void transitive_dependency_cannot_fail_the_build_with_a_conflicting_workflow() throws IOException {
        ResolvedDependency direct = dependency("direct-library", "", true).setRuntimeCp().build();
        ResolvedDependency transitive = dependency("transitive-library", "", false).setRuntimeCp().build();
        writeWorkflow(direct, "flow/shared.yaml", "library", "shared");
        writeWorkflow(transitive, "flow/shared.yaml", "library", "shared");

        WorkflowFileCollector collector = new WorkflowFileCollector(FLOW_DIR, false);
        collector.scanDirectDependencies(List.of(direct, transitive));

        assertThat(collector.workflows()).hasSize(1);
    }

    @Test
    @DisplayName("same_workflow_in_two_direct_dependencies_fails_the_build")
    void same_workflow_in_two_direct_dependencies_fails_the_build() throws IOException {
        ResolvedDependency first = dependency("library-a", "", true).setRuntimeCp().build();
        ResolvedDependency second = dependency("library-b", "", true).setRuntimeCp().build();
        writeWorkflow(first, "flow/a.yaml", "library", "shared");
        writeWorkflow(second, "flow/b.yaml", "library", "shared");

        WorkflowFileCollector collector = new WorkflowFileCollector(FLOW_DIR, false);

        assertThatThrownBy(() -> collector.scanDirectDependencies(List.of(first, second)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Duplicate workflow 'library:shared:1.0.0' contributed by multiple dependencies")
                .hasMessageContaining("org.acme:library-a")
                .hasMessageContaining("org.acme:library-b");
    }

    @Test
    @DisplayName("classifier_named_like_the_flow_directory_does_not_collide_with_a_nested_flow_directory")
    void classifier_named_like_the_flow_directory_does_not_collide_with_a_nested_flow_directory() throws IOException {
        ResolvedDependency unclassified = dependency("workflow-library", "", true).setRuntimeCp().build();
        ResolvedDependency classified = dependency("workflow-library", "flow", true).setRuntimeCp().build();
        writeWorkflow(unclassified, "flow/flow/shared.yaml", "library", "nested");
        writeWorkflow(classified, "flow/shared.yaml", "library", "classified");

        WorkflowFileCollector collector = new WorkflowFileCollector(FLOW_DIR, false);
        collector.scanDirectDependencies(List.of(unclassified, classified));

        assertDistinctDefinitions(collector, "nested", "classified");
    }

    @Test
    @DisplayName("classifiers_differing_only_by_special_characters_do_not_collide")
    void classifiers_differing_only_by_special_characters_do_not_collide() throws IOException {
        ResolvedDependency plus = dependency("workflow-library", "region+eu", true).setRuntimeCp().build();
        ResolvedDependency underscore = dependency("workflow-library", "region_eu", true).setRuntimeCp().build();
        writeWorkflow(plus, "flow/shared.yaml", "library", "plus");
        writeWorkflow(underscore, "flow/shared.yaml", "library", "underscore");

        WorkflowFileCollector collector = new WorkflowFileCollector(FLOW_DIR, false);
        collector.scanDirectDependencies(List.of(plus, underscore));

        assertDistinctDefinitions(collector, "plus", "underscore");
    }

    @Test
    @DisplayName("dependency_archive_id_encodes_the_full_artifact_key_in_four_segments")
    void dependency_archive_id_encodes_the_full_artifact_key_in_four_segments() {
        ArtifactKey unclassified = ArtifactKey.of("org.acme", "workflow-library", "", "jar");
        ArtifactKey classified = ArtifactKey.of("org.acme", "workflow-library", "flow", "jar");

        assertThat(FlowResourceCollectorProcessor.dependencyArchiveId(unclassified))
                .isEqualTo("org.acme/workflow-library/_/jar");
        assertThat(FlowResourceCollectorProcessor.dependencyArchiveId(classified))
                .isEqualTo("org.acme/workflow-library/flow/jar");
    }

    @Test
    @DisplayName("segment_encoding_is_lossless")
    void segment_encoding_is_lossless() {
        assertThat(FlowResourceCollectorProcessor.encodeSegment("region+eu")).isEqualTo("region_2Beu");
        assertThat(FlowResourceCollectorProcessor.encodeSegment("region_eu")).isEqualTo("region_5Feu");
        assertThat(FlowResourceCollectorProcessor.encodeSegment("a/b")).isEqualTo("a_2Fb");
        assertThat(FlowResourceCollectorProcessor.encodeSegment("..")).isEqualTo("_2E.");
        assertThat(FlowResourceCollectorProcessor.encodeSegment("")).isEqualTo("_");
        assertThat(FlowResourceCollectorProcessor.encodeSegment("_")).isEqualTo("_5F");
    }

    private static void assertDistinctDefinitions(WorkflowFileCollector collector, String firstName, String secondName) {
        assertThat(collector.workflows()).hasSize(2);
        assertThat(collector.workflows())
                .extracting(DiscoveredWorkflowBuildItem::definitionResourcePath)
                .doesNotHaveDuplicates()
                .allMatch(path -> path.startsWith(FlowResourceCollectorProcessor.DEPENDENCY_WORKFLOWS_DIR + "/"));
        for (DiscoveredWorkflowBuildItem item : collector.workflows()) {
            String expectedName = item.name().equals(firstName) ? firstName : secondName;
            assertThat(new String(collector.dependencyWorkflowContent(item), StandardCharsets.UTF_8))
                    .as("content generated at %s", item.definitionResourcePath())
                    .contains("name: " + expectedName);
        }
        assertThat(collector.workflows())
                .extracting(DiscoveredWorkflowBuildItem::name)
                .containsExactlyInAnyOrder(firstName, secondName);
    }

    private ResolvedDependencyBuilder dependency(String artifactId, String classifier, boolean direct) throws IOException {
        Path root = Files.createTempDirectory(tempDir, artifactId);
        return ResolvedDependencyBuilder.newInstance()
                .setGroupId("org.acme")
                .setArtifactId(artifactId)
                .setClassifier(classifier)
                .setVersion("1.0.0")
                .setDirect(direct)
                .setResolvedPath(root);
    }

    private static void writeWorkflow(ResolvedDependency dependency, String relativePath, String namespace, String name)
            throws IOException {
        Path file = dependency.getResolvedPaths().getSinglePath().resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                document:
                  dsl: '1.0.0'
                  namespace: %s
                  name: %s
                  version: '1.0.0'
                do:
                  - setMessage:
                      set:
                        message: hello
                """.formatted(namespace, name));
    }
}
