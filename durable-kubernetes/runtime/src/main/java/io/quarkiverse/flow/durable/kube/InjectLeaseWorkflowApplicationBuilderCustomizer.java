package io.quarkiverse.flow.durable.kube;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import io.quarkiverse.flow.durable.kube.config.FlowDurableKubeConfig;
import io.quarkiverse.flow.recorders.WorkflowApplicationBuilderCustomizer;
import io.quarkus.runtime.Quarkus;

@ApplicationScoped
public class InjectLeaseWorkflowApplicationBuilderCustomizer implements WorkflowApplicationBuilderCustomizer {

    private static final Logger LOG = LoggerFactory.getLogger(InjectLeaseWorkflowApplicationBuilderCustomizer.class);

    @Inject
    MemberLeaseCoordinator memberLeaseCoordinator;

    @Inject
    FlowDurableKubeConfig config;

    @Inject
    LocalStrategy localStrategy;

    @Inject
    Event<LeaseStartupEvent> leaseStartupEvent;

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public void customize(WorkflowApplication.Builder builder) {
        if (!config.lease().member().enabled()) {
            return;
        }

        if (localStrategy.enabled()) {
            LOG.info("Flow: Local Mode detected. Bypassing Kubernetes Lease acquisition for instant startup.");
            // Return early. The WorkflowApplication will fallback to a default/local UUID.
            return;
        }

        LOG.info("Flow: Binding Kubernetes Lease to Workflow Application ID");

        LOG.debug("Flow: Firing LeaseStartupEvent to initialize Kubernetes polling...");
        leaseStartupEvent.fire(new LeaseStartupEvent());

        try {
            final String lease = memberLeaseCoordinator.awaitLease(config.lease().member().acquireTimeout());
            builder.withId(lease);
            LOG.info("Flow: Kubernetes Lease to Workflow Application ID is {}", lease);
        } catch (LeaseAcquisitionException e) {
            Quarkus.asyncExit(1, e);
        }
    }
}
