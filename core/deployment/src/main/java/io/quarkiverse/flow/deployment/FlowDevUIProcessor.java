package io.quarkiverse.flow.deployment;

import io.quarkiverse.flow.config.FlowDevUIConfig;
import io.quarkiverse.flow.devui.InMemoryWorkflowInstanceStore;
import io.quarkiverse.flow.devui.LifecycleManagementBackendObjectMapperCustomizer;
import io.quarkiverse.flow.devui.ManagementLifecycleListener;
import io.quarkiverse.flow.devui.ManagementLifecycleRPCService;
import io.quarkiverse.flow.devui.RuntimeDevApplicationBuilderCustomizer;
import io.quarkiverse.flow.devui.WorkflowRPCService;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.IsDevelopment;
import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.devjsonrpc.spi.JsonRPCProvidersBuildItem;
import io.quarkus.devui.spi.page.CardPageBuildItem;
import io.quarkus.devui.spi.page.Page;

public class FlowDevUIProcessor {

    @BuildStep(onlyIf = IsDevelopment.class)
    CardPageBuildItem card(FlowDevUIConfig flowDevUIConfig) {
        CardPageBuildItem cardPage = new CardPageBuildItem();
        cardPage.addPage(Page.webComponentPageBuilder()
                .title("Workflows")
                .componentLink("qwc-flow-workflows.js")
                .dynamicLabelJsonRPCMethodName(
                        "getNumbersOfWorkflows")
                .icon("font-awesome-solid:diagram-project"));
        cardPage.addPage(Page.webComponentPageBuilder()
                .title("Instances")
                .componentLink("qwc-flow-instances.js")
                .icon("font-awesome-solid:bars-staggered"));
        cardPage.addBuildTimeData("instanceStorageEnabled", flowDevUIConfig.backend().storage().enabled());
        cardPage.addLibraryVersion("cloud.openworkflow.sdk", "serverlessworkflow-impl-core", "Open Workflow SDK",
                "https://open-workflow-specification.org/");
        cardPage.addLibraryVersion("io.cloudevents", "cloudevents-json-jackson", "CloudEvents SDK",
                "https://cloudevents.github.io/sdk-java/");
        cardPage.addLibraryVersion("net.thisptr", "jackson-jq", "Jackson JQ", "https://github.com/eiiches/jackson-jq");
        return cardPage;
    }

    @BuildStep(onlyIf = IsLocalDevelopment.class)
    void createJsonRPCProviders(BuildProducer<JsonRPCProvidersBuildItem> rpcProviders,
            FlowDevUIConfig flowDevUIConfig) {
        rpcProviders.produce(new JsonRPCProvidersBuildItem(WorkflowRPCService.class));
        if (flowDevUIConfig.backend().storage().enabled()) {
            rpcProviders.produce(new JsonRPCProvidersBuildItem(ManagementLifecycleRPCService.class));
        }
    }

    @BuildStep(onlyIf = IsLocalDevelopment.class)
    AdditionalBeanBuildItem additionalBeans(FlowDevUIConfig flowDevUIConfig) {

        if (!flowDevUIConfig.backend().storage().enabled()) {
            return null;
        }

        return AdditionalBeanBuildItem.builder()
                .addBeanClasses(
                        RuntimeDevApplicationBuilderCustomizer.class,
                        ManagementLifecycleListener.class,
                        ManagementLifecycleRPCService.class,
                        LifecycleManagementBackendObjectMapperCustomizer.class,
                        InMemoryWorkflowInstanceStore.class)
                .setUnremovable()
                .build();
    }
}
