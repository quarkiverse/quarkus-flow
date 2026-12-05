package io.quarkiverse.flow.runner;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.WorkflowReader;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkiverse.flow.internal.WorkflowApplicationReadyEvent;
import io.quarkiverse.flow.internal.WorkflowNameUtils;
import io.quarkiverse.flow.internal.WorkflowRegistrarService;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class WorkflowDefinitionRuntimeLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(WorkflowDefinitionRuntimeLoader.class.getName());

    @Inject
    WorkflowRegistrarService registrarService;

    @Inject
    FlowRunnerConfig config;

    void onStart(@Observes WorkflowApplicationReadyEvent ev) {
        if (!config.enabled()) {
            LOGGER.info("Flow Runner: Workflow runner is disabled. Skipping loading Workflow Definitions from file system.");
            return;
        }
        if (config.source().path().isEmpty()) {
            LOGGER.info(
                    "Flow Runner: quarkus.flow.runner.source.path is not defined, skipping loading Workflow Definitions from file system.");
            return;
        }
        final Collection<WorkflowDefinitionId> workflowDefinitionIds = loadWorkflowDefinitions();
        if (workflowDefinitionIds.isEmpty())
            LOGGER.warn(
                    "Flow Runner: No Workflow Definitions found in path {}, make sure you have valid workflow definition files with extensions: {}",
                    config.source().path(),
                    WorkflowNameUtils.SUPPORTED_WORKFLOW_FILE_EXTENSIONS);
        else
            LOGGER.info("Flow Runner: Workflow Definitions loaded for {}:\n{}", config.source().path(), workflowDefinitionIds);
    }

    private Collection<WorkflowDefinitionId> loadWorkflowDefinitions() {
        Path basePath = Path.of(config.source().path().orElse(""));
        LOGGER.info("Flow Runner: Loading workflows from filesystem: {}", basePath);

        if (!Files.exists(basePath))
            throw new IllegalStateException("Workflow directory does not exist: " + basePath);

        if (!Files.isDirectory(basePath))
            throw new IllegalStateException("Workflow path is not a directory: " + basePath);

        if (Files.isSymbolicLink(basePath) && !config.source().followSymlinks()) {
            LOGGER.debug(
                    "Flow Runner: path is a symbolic link: {}, skipping it. To enable processing symlinks set quarkus.flow.runner.source.follow-symlinks=true.",
                    basePath);
            return List.of();
        }

        final Set<WorkflowDefinitionId> workflowDefinitionIds = new HashSet<>();
        final List<Path> failedFiles = new ArrayList<>();
        for (Path path : scanWorkflowFiles()) {
            try {
                loadWorkflow(path, workflowDefinitionIds);
            } catch (Exception e) {
                failedFiles.add(path);
                LOGGER.error("Flow Runner: Failed to load workflow definition from {}, skipping it and continuing with "
                        + "the remaining files", path, e);
            }
        }
        if (!failedFiles.isEmpty()) {
            LOGGER.warn("Flow Runner: {} workflow definition(s) failed to load and were skipped: {}. "
                    + "See errors above for details.", failedFiles.size(), failedFiles);
        }
        return workflowDefinitionIds;
    }

    /**
     * Scans the configured source path and returns all supported workflow file paths.
     * Respects the {@code followSymlinks} configuration.
     *
     * @return list of workflow file paths, or empty list if the path is not configured or invalid
     */
    List<Path> scanWorkflowFiles() {
        if (config.source().path().isEmpty()) {
            return List.of();
        }
        Path basePath = Path.of(config.source().path().get());
        if (!Files.exists(basePath) || !Files.isDirectory(basePath)) {
            return List.of();
        }
        try (Stream<Path> paths = config.source().followSymlinks()
                ? Files.walk(basePath, FileVisitOption.FOLLOW_LINKS).sorted()
                : Files.walk(basePath).sorted()) {
            return paths
                    .filter(Files::isRegularFile)
                    .filter(this::isSupportedWorkflowFile)
                    .filter(f -> !Files.isSymbolicLink(f) || config.source().followSymlinks())
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Flow Runner: Failed to scan workflow directory: " + basePath, e);
        }
    }

    private boolean isSupportedWorkflowFile(Path path) {
        String fileName = path.getFileName().toString().toLowerCase();
        return WorkflowNameUtils.SUPPORTED_WORKFLOW_FILE_EXTENSIONS.stream()
                .anyMatch(fileName::endsWith);
    }

    private void loadWorkflow(Path path, Set<WorkflowDefinitionId> alreadyLoaded) throws IOException {
        Workflow workflow = WorkflowReader.readWorkflow(path);
        WorkflowDefinitionId defId = WorkflowDefinitionId.of(workflow);
        if (!alreadyLoaded.contains(defId)) {
            registrarService.register(workflow);
            alreadyLoaded.add(defId);
            LOGGER.debug("Flow Runner: Registered workflow {} from {}", defId,
                    path);
        } else {
            LOGGER.warn("Flow Runner: Skipping duplicated workflow definition ({}) found in path {}",
                    defId.toString(":"), path);
        }
    }

}
