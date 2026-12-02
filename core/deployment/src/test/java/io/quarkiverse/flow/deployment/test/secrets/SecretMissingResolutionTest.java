package io.quarkiverse.flow.deployment.test.secrets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowException;
import io.quarkiverse.flow.Flow;
import io.quarkus.arc.Arc;
import io.quarkus.credentials.CredentialsProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;

/**
 * Verifies that when a CredentialsProvider returns no credentials for a secret,
 * the SDK surfaces the proper error (our bridge returns an empty map and the
 * SDK handles the error path).
 */
public class SecretMissingResolutionTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClass(MissingSecretFlow.class)
                    .addClass(EmptyCredentialsProvider.class))
            .withConfigurationResource("application-test-random.properties");

    @Test
    public void missing_secret_raises_sdk_error() {
        var handle = Arc.container().instance(
                WorkflowDefinition.class,
                Identifier.Literal.of(MissingSecretFlow.class.getName()));
        assertThat(handle.isAvailable()).as("WorkflowDefinition should be available").isTrue();
        assertThatThrownBy(() -> handle.get().instance(Map.of()).start().join()).hasCauseInstanceOf(WorkflowException.class);
    }

    @ApplicationScoped
    public static class EmptyCredentialsProvider implements CredentialsProvider {
        @Override
        public Map<String, String> getCredentials(String name) {
            return Map.of();
        }
    }

    @ApplicationScoped
    public static class MissingSecretFlow extends Flow {
        @Override
        public Workflow descriptor() {
            return WorkflowBuilder.workflow()
                    .use(u -> u.secrets("myMissingSecret"))
                    .tasks(t -> t.set("${ $secret.myMissingSecret.key }"))
                    .build();
        }
    }
}
