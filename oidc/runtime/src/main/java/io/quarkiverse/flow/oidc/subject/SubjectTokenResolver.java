package io.quarkiverse.flow.oidc.subject;

import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowInstanceData;
import io.quarkiverse.flow.oidc.registry.OidcConfigResolver;
import io.quarkus.security.identity.CurrentIdentityAssociation;

/**
 * Finds the subject token for token propagation and token exchange. Sources, in order:
 * <ol>
 * <li>the {@code subject} declared on the authentication policy, already resolved from its expression;</li>
 * <li>the workflow input field named by {@code subject-token.input-key};</li>
 * <li>the caller's token captured when the instance started ({@link SubjectTokenCaptureListener}), from the source named
 * by {@code subject-token.security-identity.attribute}, when {@code subject-token.security-identity.enabled}.</li>
 * </ol>
 * Each {@code subject-token.*} value is resolved for the running task through the {@code client.<key>} cascade (task,
 * workflow, named authentication policy), then {@code quarkus.flow.oidc.subject-token.*}.
 * <p>
 * It only reads: a missing token is an empty result, never an error. {@link #explainMissing} says why each source had
 * none, for the caller to report.
 */
@ApplicationScoped
public class SubjectTokenResolver {

    final OidcConfigResolver configResolver;
    final Instance<CurrentIdentityAssociation> identityAssociation;

    @Inject
    public SubjectTokenResolver(OidcConfigResolver configResolver,
            Instance<CurrentIdentityAssociation> identityAssociation) {
        this.configResolver = configResolver;
        this.identityAssociation = identityAssociation;
    }

    /**
     * @param workflow the running workflow
     * @param taskName the running task (maybe {@code null})
     * @param authPolicyName the named authentication policy (maybe {@code null})
     * @param declaredSubject the subject token resolved from the policy, or {@code null} when the policy declares none
     * @return the subject token, or empty when no source has one
     */
    public Optional<String> resolve(WorkflowContext workflow, String taskName, String authPolicyName,
            String declaredSubject) {
        if (isPresent(declaredSubject)) {
            return Optional.of(declaredSubject);
        }
        Settings settings = settings(workflow, taskName, authPolicyName);
        WorkflowInstanceData instance = workflow.instanceData();
        return fromInput(instance, settings.inputKey()).or(() -> settings.identityEnabled()
                ? instance.findMetadata(CapturedSubjectToken.METADATA_KEY, CapturedSubjectToken.class)
                        .flatMap(captured -> captured.token(settings.attribute()))
                : Optional.empty());
    }

    /**
     * What {@link #resolve} found in each source, for example
     * {@code Checked: policy subject: none; input 'subjectToken': missing; caller: anonymous.} Never contains a token
     * value.
     *
     * @param workflow the running workflow
     * @param taskName the running task (maybe {@code null})
     * @param authPolicyName the named authentication policy (maybe {@code null})
     * @param declaredSubject the subject token resolved from the policy, or {@code null} when the policy declares none
     */
    public String explainMissing(WorkflowContext workflow, String taskName, String authPolicyName,
            String declaredSubject) {
        Settings settings = settings(workflow, taskName, authPolicyName);
        return "Checked: policy subject: " + (declaredSubject == null ? "none" : "blank")
                + "; " + explainMissingInput(workflow.instanceData(), settings.inputKey())
                + "; caller: " + explainMissingCapture(workflow.instanceData(), settings) + ".";
    }

    private Settings settings(WorkflowContext workflow, String taskName, String authPolicyName) {
        WorkflowDefinitionId workflowId = workflow.definition().id();
        return new Settings(
                configResolver.resolveSubjectInputKey(workflowId, taskName, authPolicyName),
                configResolver.resolveSecurityIdentityEnabled(workflowId, taskName, authPolicyName),
                configResolver.resolveSecurityIdentityAttribute(workflowId, taskName, authPolicyName));
    }

    private String explainMissingCapture(WorkflowInstanceData instance, Settings settings) {
        if (!settings.identityEnabled()) {
            return "use disabled (subject-token.security-identity.enabled=false)";
        }
        if (!identityAssociation.isResolvable()) {
            return "no Quarkus Security extension";
        }
        Optional<CapturedSubjectToken> captured = instance.findMetadata(CapturedSubjectToken.METADATA_KEY,
                CapturedSubjectToken.class);
        if (captured.isPresent()) {
            // Captured, but not from the source this task reads
            return settings.attribute()
                    .map(name -> "no text attribute '" + name + "' (subject-token.security-identity.attribute)")
                    .orElse("no token credential");
        }
        return instance.findMetadata(CapturedSubjectToken.METADATA_KEY, UncapturedSubjectToken.class)
                .map(UncapturedSubjectToken::reason)
                // Captured tokens and reasons are not persisted
                .orElse("none held (instance restored after a restart?)");
    }

    private static String explainMissingInput(WorkflowInstanceData instance, String inputKey) {
        Optional<Map<String, Object>> input = instance.input() == null ? Optional.empty() : instance.input().asMap();
        if (input.isEmpty()) {
            return "input: not an object";
        }
        Object value = input.get().get(inputKey);
        final String state;
        if (value == null) {
            state = "missing";
        } else if (value instanceof String v && v.isBlank()) {
            state = "blank";
        } else {
            state = "not text";
        }
        return "input '" + inputKey + "': " + state;
    }

    private static Optional<String> fromInput(WorkflowInstanceData instance, String inputKey) {
        if (instance.input() == null) {
            return Optional.empty();
        }
        return instance.input().asMap()
                .map((Map<String, Object> input) -> input.get(inputKey))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(SubjectTokenResolver::isPresent);
    }

    private static boolean isPresent(String token) {
        return token != null && !token.isBlank();
    }

    /**
     * The {@code subject-token.*} values resolved for one task.
     */
    private record Settings(String inputKey, boolean identityEnabled, Optional<String> attribute) {
    }
}
