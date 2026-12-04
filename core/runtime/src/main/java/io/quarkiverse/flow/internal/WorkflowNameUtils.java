package io.quarkiverse.flow.internal;

import java.util.Set;

import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowUtils;

public final class WorkflowNameUtils {

    private static final int MAX_LENGTH = 63;

    /**
     * Supported workflow file extensions.
     * Used by both core module (classpath scanning) and runner module (filesystem scanning).
     */
    public static final Set<String> SUPPORTED_WORKFLOW_FILE_EXTENSIONS = Set.of(".json", ".yaml", ".yml");

    private WorkflowNameUtils() {
    }

    public static WorkflowDefinitionId newId(Class<?> clazz) {
        return new WorkflowDefinitionId(safeName(clazz.getPackageName()), safeNameFromClass(clazz, null),
                WorkflowDefinitionId.DEFAULT_VERSION);
    }

    public static WorkflowDefinitionId newId(String classFqcn) {
        if (classFqcn == null || classFqcn.isEmpty()) {
            throw new IllegalArgumentException("Class name cannot be null or empty");
        }

        // Extract package name from FQCN
        int lastDot = classFqcn.lastIndexOf('.');
        String packageName = lastDot > 0 ? classFqcn.substring(0, lastDot) : "";
        String classNamePart = lastDot > 0 ? classFqcn.substring(lastDot + 1) : classFqcn;

        // For nested classes (Outer$Inner), extract just the simple name (Inner)
        // This matches Class.getSimpleName() behavior
        int lastDollar = classNamePart.lastIndexOf('$');
        String simpleName = lastDollar >= 0 ? classNamePart.substring(lastDollar + 1) : classNamePart;

        return new WorkflowDefinitionId(safeName(packageName), safeName(simpleName),
                WorkflowDefinitionId.DEFAULT_VERSION);
    }

    public static String yamlDescriptorIdentifier(String namespace, String name, String version) {
        return String.format("%s:%s:%s", namespace, name, version);
    }

    /**
     * Returns the versionless identifier for a workflow, i.e. {@code "namespace:name"}.
     * This is used to inject a workflow without specifying a version; the runtime will
     * resolve either the only available version or the latest one using semver ordering.
     */
    public static String versionlessIdentifier(String namespace, String name) {
        return String.format("%s:%s", namespace, name);
    }

    public static String safeNameFromClass(Class<?> clazz, String defaultValue) {
        if (clazz == null) {
            throw new IllegalArgumentException("Class cannot be null");
        }
        return safeName(clazz.getSimpleName(), defaultValue);
    }

    public static String safeName(String name) {
        return safeName(name, null);
    }

    public static String safeName(String name, String defaultValue) {
        if (!WorkflowUtils.isValid(name)) {
            if (!WorkflowUtils.isValid(defaultValue)) {
                throw new IllegalArgumentException("Simple name and defaultValue cannot be null or blank");
            }
            return defaultValue;
        }

        String sanitizedName = name.trim()
                .replaceAll("([A-Z])([A-Z][a-z])", "$1-$2")
                .replaceAll("([a-z0-9])([A-Z])", "$1-$2")
                .replaceAll("[^A-Za-z0-9-]", "-")
                .toLowerCase()
                .replaceAll("-+", "-")
                .replaceAll("^-+", "")
                .replaceAll("-+$", "");

        // Fallback if everything got stripped
        if (sanitizedName.isEmpty()) {
            // won't return here since we don't know if defaultValue is safe or not.
            sanitizedName = (WorkflowUtils.isValid(defaultValue)) ? safeName(defaultValue, "wf") : "wf";
        }

        // Ensure leading character is Alphanumeric
        if (!Character.isLetterOrDigit(sanitizedName.charAt(0))) {
            sanitizedName = "wf-" + sanitizedName;
        }

        // Truncate to MAX_LENGTH
        if (sanitizedName.length() > MAX_LENGTH) {
            sanitizedName = sanitizedName.substring(0, MAX_LENGTH).replaceAll("-+$", "");
        }

        return sanitizedName;
    }
}
