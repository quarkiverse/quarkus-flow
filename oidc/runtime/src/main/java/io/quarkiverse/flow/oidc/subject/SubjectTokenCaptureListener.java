package io.quarkiverse.flow.oidc.subject;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.impl.WorkflowInstanceData;
import cloud.openworkflow.sdk.impl.WorkflowMutableInstance;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionCompletableListener;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStatusEvent;
import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkus.arc.Arc;
import io.quarkus.security.credential.TokenCredential;
import io.quarkus.security.identity.CurrentIdentityAssociation;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Captures the caller's token when a workflow instance starts and drops it when the instance ends.
 * <p>
 * Tasks run later on other threads, where the caller's {@link SecurityIdentity} is gone, so the token is read on the
 * PENDING to RUNNING status change. With priority {@code 0} this listener runs before any asynchronous listener (the
 * SDK's persistence listener uses the default 1000), on the thread that called {@code start()}. The identity is read with
 * {@link CurrentIdentityAssociation#getDeferredIdentity()}, which doesn't block when proactive authentication is off.
 * <p>
 * Not {@code onWorkflowStarted}: the SDK publishes it only after every listener has handled the status change, so a
 * single listener that handles the status change asynchronously, at any priority, moves {@code onWorkflowStarted} off the
 * caller's thread for everyone (see ADR 2026-12-02 §2.1).
 * <p>
 * The tokens are stored as a {@link CapturedSubjectToken} in the instance metadata. The task that uses them is not known
 * yet, so every source any configuration names is read: the {@code TokenCredential} (unless an attribute is configured
 * globally, which no key can undo) and each attribute set by {@code subject-token.security-identity.attribute}, globally
 * or under any {@code client.<key>}. They are only read, never authenticated: when there is no request or no identity,
 * an {@link UncapturedSubjectToken} records why instead.
 */
@ApplicationScoped
public class SubjectTokenCaptureListener implements WorkflowExecutionCompletableListener {

    private static final Logger LOG = LoggerFactory.getLogger(SubjectTokenCaptureListener.class);

    private final FlowOidcConfig config;
    private final Instance<CurrentIdentityAssociation> identityAssociation;
    private volatile Sources sources;

    @Inject
    public SubjectTokenCaptureListener(FlowOidcConfig config, Instance<CurrentIdentityAssociation> identityAssociation) {
        this.config = config;
        this.identityAssociation = identityAssociation;
    }

    @Override
    public int priority() {
        return 0;
    }

    @Override
    public CompletableFuture<?> onWorkflowStatusChanged(WorkflowStatusEvent ev) {
        // Only the first start: a resume (SUSPENDED -> RUNNING) by another caller must not replace the token
        // Capture turned off or no security extension: nothing to record, SubjectTokenResolver explains both
        if (ev.previousStatus() != WorkflowStatus.PENDING || ev.status() != WorkflowStatus.RUNNING
                || !config.enabled() || !sources().enabled()
                || !identityAssociation.isResolvable()
                || !(ev.workflowContext().instanceData() instanceof WorkflowMutableInstance instance)) {
            return CompletableFuture.completedFuture(null);
        }
        if (!Arc.container().requestContext().isActive()) {
            return store(instance, new UncapturedSubjectToken("not started from a request"));
        }
        try {
            return identityAssociation.get().getDeferredIdentity()
                    .subscribeAsCompletionStage()
                    .handle((identity, error) -> {
                        if (error != null) {
                            LOG.debug("Flow OIDC: no caller identity for instance {}: {}", instance.id(),
                                    error.toString());
                            return store(instance, identityFailure(error));
                        }
                        return store(instance, capture(identity));
                    });
        } catch (RuntimeException e) {
            LOG.debug("Flow OIDC: no caller identity for instance {}: {}", instance.id(), e.toString());
            return store(instance, identityFailure(e));
        }
    }

    @Override
    public CompletableFuture<?> onWorkflowCompleted(WorkflowCompletedEvent ev) {
        return drop(ev.workflowContext().instanceData());
    }

    @Override
    public CompletableFuture<?> onWorkflowFailed(WorkflowFailedEvent ev) {
        return drop(ev.workflowContext().instanceData());
    }

    @Override
    public CompletableFuture<?> onWorkflowCancelled(WorkflowCancelledEvent ev) {
        return drop(ev.workflowContext().instanceData());
    }

    /**
     * The caller's tokens from every configured source, or why the identity has none.
     */
    private Object capture(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            return new UncapturedSubjectToken("anonymous");
        }
        Sources configured = sources();
        String credentialToken = configured.tokenCredential()
                ? text(Optional.ofNullable(identity.getCredential(TokenCredential.class))
                        .map(TokenCredential::getToken)
                        .orElse(null))
                : null;
        Map<String, String> attributeTokens = new HashMap<>();
        for (String attribute : configured.attributes()) {
            String token = text(identity.getAttribute(attribute));
            if (token != null) {
                attributeTokens.put(attribute, token);
            }
        }
        return new CapturedSubjectToken(credentialToken, attributeTokens);
    }

    private static String text(Object value) {
        return value instanceof String token && !token.isBlank() ? token : null;
    }

    /**
     * Read once: the configuration doesn't change at runtime.
     */
    private Sources sources() {
        Sources current = sources;
        if (current == null) {
            current = Sources.of(config);
            sources = current;
        }
        return current;
    }

    /**
     * What to capture, from the global configuration and every {@code client.<key>} entry.
     *
     * @param enabled whether any configuration may use the caller's token
     * @param tokenCredential whether the {@code TokenCredential} is read: only when no attribute is configured globally
     * @param attributes the identity attributes to read
     */
    record Sources(boolean enabled, boolean tokenCredential, Set<String> attributes) {

        static Sources of(FlowOidcConfig config) {
            FlowOidcConfig.SecurityIdentityConfig global = config.subjectToken().securityIdentity();
            boolean enabled = global.enabled();
            Set<String> attributes = new TreeSet<>();
            global.attribute().ifPresent(attributes::add);
            for (FlowOidcConfig.ClientOverrideConfig override : config.client().values()) {
                FlowOidcConfig.SecurityIdentityOverrideConfig identity = override.subjectToken().securityIdentity();
                enabled |= identity.enabled().orElse(false);
                identity.attribute().ifPresent(attributes::add);
            }
            return new Sources(enabled, global.attribute().isEmpty(), Set.copyOf(attributes));
        }
    }

    /**
     * Only the exception type: its message could quote the credentials.
     */
    private static UncapturedSubjectToken identityFailure(Throwable error) {
        return new UncapturedSubjectToken("identity lookup failed ("
                + error.getClass().getSimpleName() + ")");
    }

    private static CompletableFuture<Void> store(WorkflowMutableInstance instance, Object capture) {
        instance.addMetadataIfAbsent(CapturedSubjectToken.METADATA_KEY, () -> capture);
        return CompletableFuture.completedFuture(null);
    }

    private static CompletableFuture<?> drop(WorkflowInstanceData instanceData) {
        if (instanceData instanceof WorkflowMutableInstance instance) {
            instance.removeMetadata(CapturedSubjectToken.METADATA_KEY);
        }
        return CompletableFuture.completedFuture(null);
    }
}
