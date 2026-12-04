package io.quarkiverse.flow.oidc.subject;

import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowInstanceData;
import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkus.security.identity.CurrentIdentityAssociation;

/**
 * Finds the subject token for token propagation and token exchange. Sources, in order:
 * <ol>
 * <li>the {@code subject} declared on the authentication policy, already resolved from its expression;</li>
 * <li>the workflow input field named by {@code quarkus.flow.oidc.subject-token.input-key};</li>
 * <li>the caller's token captured when the instance started ({@link SubjectTokenCaptureListener}).</li>
 * </ol>
 * It only reads: a missing token is an empty result, never an error. {@link #explainMissing} says why each source had
 * none, for the caller to report.
 */
@ApplicationScoped
public class SubjectTokenResolver {

    final FlowOidcConfig config;
    final Instance<CurrentIdentityAssociation> identityAssociation;

    @Inject
    public SubjectTokenResolver(FlowOidcConfig config, Instance<CurrentIdentityAssociation> identityAssociation) {
        this.config = config;
        this.identityAssociation = identityAssociation;
    }

    /**
     * @param workflow the running workflow
     * @param declaredSubject the subject token resolved from the policy, or {@code null} when the policy declares none
     * @return the subject token, or empty when no source has one
     */
    public Optional<String> resolve(WorkflowContext workflow, String declaredSubject) {
        if (isPresent(declaredSubject)) {
            return Optional.of(declaredSubject);
        }
        WorkflowInstanceData instance = workflow.instanceData();
        return fromInput(instance).or(() -> instance
                .findMetadata(CapturedSubjectToken.METADATA_KEY, CapturedSubjectToken.class)
                .map(CapturedSubjectToken::token));
    }

    /**
     * What {@link #resolve} found in each source, for example
     * {@code Checked: policy subject: none; input 'subjectToken': missing; caller: anonymous.} Never contains a token
     * value.
     *
     * @param workflow the running workflow
     * @param declaredSubject the subject token resolved from the policy, or {@code null} when the policy declares none
     */
    public String explainMissing(WorkflowContext workflow, String declaredSubject) {
        String inputKey = config.subjectToken().inputKey();
        return "Checked: policy subject: " + (declaredSubject == null ? "none" : "blank")
                + "; " + explainMissingInput(workflow.instanceData(), inputKey)
                + "; caller: " + explainMissingCapture(workflow.instanceData()) + ".";
    }

    private String explainMissingCapture(WorkflowInstanceData instance) {
        if (!config.subjectToken().securityIdentity().enabled()) {
            return "capture disabled (quarkus.flow.oidc.subject-token.security-identity.enabled=false)";
        }
        if (!identityAssociation.isResolvable()) {
            return "no Quarkus Security extension";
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

    private Optional<String> fromInput(WorkflowInstanceData instance) {
        if (instance.input() == null) {
            return Optional.empty();
        }
        String inputKey = config.subjectToken().inputKey();
        return instance.input().asMap()
                .map((Map<String, Object> input) -> input.get(inputKey))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(SubjectTokenResolver::isPresent);
    }

    private static boolean isPresent(String token) {
        return token != null && !token.isBlank();
    }
}
