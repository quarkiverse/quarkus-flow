package io.quarkiverse.flow.oidc;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import io.quarkiverse.flow.oidc.cache.TokenCacheRepository;
import io.quarkiverse.flow.oidc.impl.OidcAuthProviderFactory;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics;
import io.quarkiverse.flow.oidc.registry.OidcClientRegistry;
import io.quarkiverse.flow.oidc.registry.OidcClientWorkflowRegistrar;
import io.quarkiverse.flow.oidc.registry.OidcConfigResolver;
import io.quarkiverse.flow.oidc.subject.SubjectTokenResolver;
import io.quarkiverse.flow.recorders.WorkflowApplicationBuilderCustomizer;

/**
 * Plugs the {@link OidcAuthProviderFactory} into the workflow application so OAuth2/OIDC token negotiation is delegated to
 * {@code quarkus-oidc-client}.
 */
@ApplicationScoped
public class FlowOidcAuthCustomizer implements WorkflowApplicationBuilderCustomizer {

    private static final Logger LOG = LoggerFactory.getLogger(FlowOidcAuthCustomizer.class);

    @Inject
    FlowOidcConfig flowOidcConfig;

    @Inject
    OidcClientRegistry clientRegistry;

    @Inject
    OidcClientWorkflowRegistrar workflowRegistrar;

    @Inject
    OidcConfigResolver configResolver;

    @Inject
    SubjectTokenResolver subjectTokenResolver;

    @Inject
    TokenCacheRepository tokenCache;

    @Inject
    Instance<FlowOidcMetrics> metrics;

    @Override
    public void customize(WorkflowApplication.Builder builder) {
        if (!flowOidcConfig.enabled()) {
            LOG.info("Flow OIDC: disabled; SDK default OAuth2/OIDC token negotiation in effect.");
            return;
        }
        OidcAuthProviderFactory factory = new OidcAuthProviderFactory(clientRegistry, workflowRegistrar,
                configResolver, subjectTokenResolver, tokenCache, flowOidcConfig.tokenCache().enabled(),
                FlowOidcMetrics.select(metrics));
        LOG.info("Flow OIDC: Registering OidcAuthProviderFactory: {}", factory);
        builder.withAuthProviderFactory(factory);
        LOG.info("Flow OIDC: OAuth2/OIDC token negotiation delegated to quarkus-oidc-client.");
    }
}
