package io.quarkiverse.flow.config;

import static io.quarkiverse.flow.config.FlowDefinitionsConfig.ROOT_KEY;

import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.common.annotation.Identifier;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = ROOT_KEY)
@ConfigRoot(phase = ConfigPhase.BUILD_TIME)
public interface FlowDefinitionsConfig {

    enum NamingStrategy {
        SPEC("spec"),
        CLASS("class");

        private final String configValue;

        NamingStrategy(String configValue) {
            this.configValue = configValue;
        }

        @Override
        public String toString() {
            return configValue;
        }
    }

    String DEFAULT_FLOW_DIR = "flow";
    String ROOT_KEY = "quarkus.flow.definitions";

    /**
     * Whether to follow symbolic links when scanning for workflow definition files
     * on the classpath.
     * <p>
     * When {@code false} (default), symbolic links are excluded from the scan.
     * This prevents the same workflow file from being discovered more than once
     * when the classpath contains symlinked entries (e.g., on Kubernetes where
     * ConfigMap volume mounts use an internal symlink structure).
     * <p>
     * Set to {@code true} if your workflow definition files are intentionally
     * provided via symbolic links and should be resolved during the scan.
     *
     * @see <a href="https://github.com/quarkiverse/quarkus-flow/issues/835">Issue #835</a>
     */
    @WithDefault("false")
    Boolean followSymlinks();

    /**
     * Classpath resource path where workflow definition files are located.
     * <p>
     * Workflow files must be placed in <code>src/main/resources/{path}</code> to be
     * available at runtime. Maven automatically copies files from <code>src/main/resources</code>
     * to the classpath.
     * <p>
     * Default: <code>flow</code> (expects files in <code>src/main/resources/flow</code>)
     * <p>
     * Example: Setting <code>workflows</code> expects workflow files in
     * <code>src/main/resources/workflows</code>.
     * <p>
     * Test workflows in <code>src/test/resources/{path}</code> override main workflows
     * with the same relative path when running tests.
     */
    @WithDefault(DEFAULT_FLOW_DIR)
    Optional<String> dir();

    /**
     * Whether workflow definition files should also be discovered inside the application's
     * dependency JARs.
     * <p>
     * When enabled, any dependency containing the configured definitions directory
     * (see <code>quarkus.flow.definitions.dir</code>) contributes its workflow files at
     * build time, exactly as if they were part of the application. This feature is intended
     * for <b>direct</b> dependencies: declare workflow libraries explicitly in the application.
     * Workflows provided by the application always override
     * dependency-provided workflows with the same <code>namespace:name:version</code>
     * identifier. The same identifier provided by two different dependencies fails the build.
     * <p>
     * Set to <code>false</code> to only discover workflows from the application's own resources.
     */
    @WithDefault("true")
    boolean scanDependencies();

    /**
     * Naming strategy to be used when generating {@link Identifier#value()} for {@link io.quarkiverse.flow.Flow} and
     * {@link cloud.openworkflow.sdk.impl.WorkflowDefinition} beans generated from YAML/JSON DSL.
     * <p>
     * Given a workflow definition with namespace (<code>namespace: foo</code>) name (<code>name: bar</code>):
     * <ul>
     * <li>If the naming strategy is <code>class</code>, the generated identifier will be <code>foo.Bar</code>.</li>
     * <li>If the naming strategy is <code>spec</code>, the generated identifier will be <code>foo:bar</code>.</li>
     * </ul>
     */
    @WithDefault("spec")
    NamingStrategy namingStrategy();

    NamespaceConfig namespace();

    @ConfigGroup
    interface NamespaceConfig {

        /**
         * Prefix used to construct the {@link Identifier#value()} when generating
         * {@link io.quarkiverse.flow.Flow} and {@link cloud.openworkflow.sdk.impl.WorkflowDefinition} beans.
         * <p>
         * Must be a valid Java package name.
         * <p>
         * Example:
         * <ul>
         * <li>Workflow Document's name: <code>myWorkflow</code></li>
         * <li>Workflow Document's namespace: <code>flow</code></li>
         * <li>Configuration: <code>quarkus.flow.namespace.prefix=my.company</code></li>
         * </ul>
         * <p>
         * Generated identifiers are:
         * <ul>
         * <li><code>@Identifier("my.company.flow.MyWorkflow")</code></li>
         * <li><code>@Identifier("flow:myWorkflow")</code></li>
         * </ul>
         * <p>
         * If <code>quarkus.flow.definitions.namespace.prefix</code> is not set, the namespace declared
         * inside the workflow definition file is used.
         * <p>
         * Following the previous example, the generated identifiers would be:
         * <p>
         * <code>@Identifier("flow.MyWorkflow")</code> and <code>@Identifier("flow:myWorkflow")</code>.
         */
        Optional<String> prefix();

    }

}
