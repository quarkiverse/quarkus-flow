package io.quarkiverse.flow.deployment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.WorkflowReader;
import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.config.FlowDefinitionsConfig;
import io.quarkiverse.flow.internal.WorkflowNameUtils;
import io.quarkus.deployment.ApplicationArchive;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.pkg.builditem.CurateOutcomeBuildItem;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.maven.dependency.ResolvedDependency;
import io.quarkus.paths.PathTree;

/**
 * Processor responsible for discovering workflow definitions from classpath resource files (YAML/JSON).
 */
public class FlowResourceCollectorProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(FlowResourceCollectorProcessor.class);

    /**
     * Classpath directory holding the build-generated copies of dependency-provided workflow definitions.
     */
    static final String DEPENDENCY_WORKFLOWS_DIR = "META-INF/quarkus-flow/dependencies";

    /**
     * Path segment standing for an empty artifact key component. {@link #encodeSegment} never produces it,
     * since it always follows an underscore with two hexadecimal digits.
     */
    private static final String EMPTY_SEGMENT = "_";

    /**
     * Prefix of the path segment identifying an archive without dependency metadata. It cannot collide
     * with an encoded artifact key, since {@link #encodeSegment} only emits uppercase hexadecimal digits.
     */
    private static final String UNRESOLVED_ARCHIVE_PREFIX = "_archive-";

    private static final String APPLICATION_LABEL = "application";

    private static final char[] HEX_DIGITS = "0123456789ABCDEF".toCharArray();

    /**
     * Collect all workflow files from the application and its direct dependencies, and produce
     * build items for each unique workflow.
     * <p>
     * The root archive holds the application's own resources, with test resources automatically
     * taking precedence over main resources.
     * When {@code quarkus.flow.definitions.scan-dependencies} is enabled (default), the content of the
     * application's <b>direct</b> runtime dependencies is scanned as well. Dependencies are read straight
     * from the application model: they are not registered as application archives, so no dependency gets
     * indexed because of this feature and transitive ones are never opened.
     * The application's own workflows take precedence over dependency-provided ones with the
     * same identifier. Dependency-provided definitions are copied to a unique generated resource, so
     * files sharing the same path in different JARs cannot shadow each other on the classpath.
     */
    @BuildStep
    public void collectWorkflowFiles(
            ApplicationArchivesBuildItem archives,
            CurateOutcomeBuildItem curateOutcome,
            FlowDefinitionsConfig flowDefinitionsConfig,
            BuildProducer<DiscoveredWorkflowBuildItem> workflows,
            BuildProducer<GeneratedResourceBuildItem> generatedResources,
            BuildProducer<NativeImageResourceBuildItem> nativeImageResources) {

        final WorkflowFileCollector collector = new WorkflowFileCollector(
                flowDefinitionsConfig.dir().orElse(FlowDefinitionsConfig.DEFAULT_FLOW_DIR),
                flowDefinitionsConfig.followSymlinks());

        // Scan the root archive first (application's own resources)
        // In test mode, the root archive contains merged src/main/resources + src/test/resources
        // with test resources taking precedence
        archives.getRootArchive().accept(collector::scanApplication);

        if (flowDefinitionsConfig.scanDependencies()) {
            collector.scanDirectDependencies(curateOutcome.getApplicationModel().getDependencies());

            // Archives explicitly added to the build have no dependency metadata: they are not part of
            // the application model and are application archives regardless of this feature
            int archiveIndex = 0;
            for (ApplicationArchive archive : archives.getArchives()) {
                if (archive.getResolvedDependency() != null) {
                    continue;
                }
                final String label = "archive-" + (++archiveIndex);
                final String archiveId = UNRESOLVED_ARCHIVE_PREFIX + archiveIndex;
                archive.accept(tree -> collector.scanDependency(tree, archiveId, label));
            }
        }

        // Produce workflow build items, and the unique runtime copies of the selected dependency-provided ones
        for (DiscoveredWorkflowBuildItem item : collector.workflows()) {
            if (item.fromDependencySpec()) {
                generatedResources.produce(new GeneratedResourceBuildItem(item.definitionResourcePath(),
                        collector.dependencyWorkflowContent(item)));
            }
            workflows.produce(item);
        }

        // Register workflow resources for native image compilation
        List<String> resourcePaths = collector.workflows().stream()
                .map(DiscoveredWorkflowBuildItem::definitionResourcePath)
                .toList();

        if (!resourcePaths.isEmpty()) {
            nativeImageResources.produce(new NativeImageResourceBuildItem(resourcePaths));
            LOG.info("Registered {} workflow resources for native image compilation", resourcePaths.size());
        }
    }

    /**
     * Only resolved JARs that are direct dependencies of the application and part of its runtime
     * classpath may contribute workflow definitions.
     */
    static boolean isEligibleDependency(ResolvedDependency dependency) {
        return dependency.isDirect() && dependency.isRuntimeCp() && dependency.isJar() && dependency.isResolved();
    }

    /**
     * Builds the path identifying a dependency under {@link #DEPENDENCY_WORKFLOWS_DIR}.
     * <p>
     * The full artifact key is encoded losslessly and always spans four segments
     * ({@code groupId/artifactId/classifier/type}), so two different artifacts can never produce the same
     * generated resource path, whatever their coordinates or the layout of their flow directory.
     */
    static String dependencyArchiveId(ArtifactKey key) {
        return encodeSegment(key.getGroupId())
                + "/" + encodeSegment(key.getArtifactId())
                + "/" + encodeSegment(key.getClassifier())
                + "/" + encodeSegment(key.getType());
    }

    /**
     * Encodes a value as a single path segment. ASCII letters, digits, {@code -} and non-leading {@code .}
     * are kept as is; any other byte of the UTF-8 representation is written as {@code _XX}. The encoding is
     * injective: two different values never produce the same segment.
     */
    static String encodeSegment(String value) {
        if (value == null || value.isEmpty()) {
            return EMPTY_SEGMENT;
        }
        final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        final StringBuilder encoded = new StringBuilder(bytes.length);
        for (int i = 0; i < bytes.length; i++) {
            final int b = bytes[i] & 0xFF;
            final boolean alphanumeric = (b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z') || (b >= '0' && b <= '9');
            // A leading dot is encoded, so a segment is never '.', '..' or a hidden entry
            if (alphanumeric || b == '-' || (b == '.' && i > 0)) {
                encoded.append((char) b);
            } else {
                encoded.append('_').append(HEX_DIGITS[b >> 4]).append(HEX_DIGITS[b & 0x0F]);
            }
        }
        return encoded.toString();
    }

    /**
     * Accumulates the workflow definitions found in the application and its dependencies,
     * applying the precedence and uniqueness rules.
     */
    static final class WorkflowFileCollector {

        private final String flowResourcePath;
        private final boolean followSymlinks;
        // Insertion order keeps the produced build items deterministic
        private final Map<String, DiscoveredWorkflowBuildItem> workflowsById = new LinkedHashMap<>();
        private final Map<String, String> workflowOrigins = new HashMap<>();
        private final Map<String, byte[]> dependencyWorkflowContents = new HashMap<>();

        WorkflowFileCollector(String flowResourcePath, boolean followSymlinks) {
            this.flowResourcePath = flowResourcePath;
            this.followSymlinks = followSymlinks;
        }

        Collection<DiscoveredWorkflowBuildItem> workflows() {
            return workflowsById.values();
        }

        byte[] dependencyWorkflowContent(DiscoveredWorkflowBuildItem item) {
            return dependencyWorkflowContents.get(item.definitionResourcePath());
        }

        void scanApplication(PathTree tree) {
            scan(tree, null, APPLICATION_LABEL);
        }

        /**
         * Scans the content of the eligible dependencies, in a stable order. Transitive dependencies
         * are skipped without being opened.
         */
        void scanDirectDependencies(Collection<ResolvedDependency> dependencies) {
            List<ResolvedDependency> eligible = dependencies.stream()
                    .filter(FlowResourceCollectorProcessor::isEligibleDependency)
                    .sorted(Comparator.comparing(ResolvedDependency::getKey))
                    .toList();
            for (ResolvedDependency dependency : eligible) {
                scanDependency(dependency.getContentTree(), dependencyArchiveId(dependency.getKey()),
                        dependency.getKey().toGacString());
            }
        }

        void scanDependency(PathTree tree, String archiveId, String archiveLabel) {
            scan(tree, archiveId, archiveLabel);
        }

        /**
         * @param dependencyArchiveId unique identifier of the dependency archive, or {@code null} for the application
         */
        private void scan(PathTree tree, String dependencyArchiveId, String archiveLabel) {
            final boolean application = dependencyArchiveId == null;

            // walkIfContains short-circuits trees without the flow directory and visits only its subtree
            tree.walkIfContains(flowResourcePath, visit -> {
                String relativePath = visit.getRelativePath("/");

                // Only process files in the configured flow directory
                if (relativePath.startsWith(flowResourcePath + "/") &&
                        WorkflowNameUtils.SUPPORTED_WORKFLOW_FILE_EXTENSIONS.stream()
                                .anyMatch(relativePath::endsWith)
                        &&
                        (!Files.isSymbolicLink(visit.getPath()) || followSymlinks)) {

                    Path filePath = visit.getPath();
                    try {
                        // Parse workflow to extract metadata (namespace, name, version)
                        Workflow workflow = WorkflowReader.readWorkflow(filePath);

                        DiscoveredWorkflowBuildItem item;
                        if (application) {
                            // No need to read content - we'll load from classpath at runtime
                            item = DiscoveredWorkflowBuildItem.fromSpec(relativePath, workflow);
                        } else {
                            // Keep the content: the definition is loaded at runtime from a unique generated copy
                            String generatedPath = DEPENDENCY_WORKFLOWS_DIR + "/" + dependencyArchiveId + "/"
                                    + relativePath;
                            item = DiscoveredWorkflowBuildItem.fromDependencySpec(relativePath, generatedPath, workflow);
                        }

                        boolean selected = tryAddUniqueWorkflow(item, archiveLabel);
                        if (selected && item.fromDependencySpec()) {
                            // Only read the content of the definitions that will actually be used
                            dependencyWorkflowContents.put(item.definitionResourcePath(), Files.readAllBytes(filePath));
                        }
                        LOG.debug("Discovered workflow: {} at {}", item.workflowDefinitionId(), relativePath);
                    } catch (IOException e) {
                        LOG.error("Failed to parse workflow file: {}", filePath, e);
                        throw new UncheckedIOException("Error parsing workflow file: " + filePath, e);
                    }
                }
            });
        }

        /**
         * @return {@code true} if the item was selected, {@code false} if it was ignored in favor of an existing one
         */
        private boolean tryAddUniqueWorkflow(DiscoveredWorkflowBuildItem item, String archiveLabel) {
            DiscoveredWorkflowBuildItem existing = workflowsById.get(item.specIdentifier());

            if (existing == null) {
                workflowsById.put(item.specIdentifier(), item);
                workflowOrigins.put(item.specIdentifier(), archiveLabel);
                return true;
            }

            if (item.fromSpec()) {
                // Allow test resources to override main resources (Maven convention)
                // The tree walk processes resources in order, so the last one wins
                workflowsById.put(item.specIdentifier(), item);
                workflowOrigins.put(item.specIdentifier(), archiveLabel);
                LOG.debug("Workflow {} found in multiple locations - using {}, overriding {}",
                        item.workflowDefinitionId(),
                        item.sourceResourcePath(),
                        existing.sourceResourcePath());
                return true;
            }

            if (existing.fromSpec()) {
                // The application's own workflow always wins over a dependency-provided one
                LOG.info(
                        "Workflow {}: application definition at '{}' overrides dependency-provided definition at '{}' ({})",
                        item.workflowDefinitionId(),
                        existing.sourceResourcePath(),
                        item.sourceResourcePath(),
                        archiveLabel);
                return false;
            }

            String existingOrigin = workflowOrigins.get(item.specIdentifier());
            if (archiveLabel.equals(existingOrigin)) {
                // Same workflow identifier defined twice inside the same dependency archive
                throw new IllegalStateException(String.format(
                        "Duplicate workflow '%s' defined twice in dependency %s: '%s' and '%s'. " +
                                "Workflow identifiers (namespace:name:version) must be unique within a dependency. " +
                                "Rename one of them, or disable dependency scanning with " +
                                "quarkus.flow.definitions.scan-dependencies=false.",
                        item.specIdentifier(),
                        archiveLabel,
                        existing.sourceResourcePath(),
                        item.sourceResourcePath()));
            }

            // Same workflow identifier contributed by two dependency archives: fail the build,
            // silently picking one would depend on classpath ordering and be non-reproducible
            throw new IllegalStateException(String.format(
                    "Duplicate workflow '%s' contributed by multiple dependencies: '%s' (%s) and '%s' (%s). " +
                            "Workflow identifiers (namespace:name:version) must be unique across dependencies. " +
                            "Rename one of them, or disable dependency scanning with " +
                            "quarkus.flow.definitions.scan-dependencies=false.",
                    item.specIdentifier(),
                    existing.sourceResourcePath(),
                    existingOrigin,
                    item.sourceResourcePath(),
                    archiveLabel));
        }
    }
}
