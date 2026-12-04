package io.quarkiverse.flow.runner.resources;

import java.util.stream.Stream;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import io.quarkiverse.flow.runner.model.ActiveInstancesResponse;
import io.quarkiverse.flow.runner.model.InstanceSnapshot;
import io.quarkiverse.flow.runner.security.AuthzConsts;
import io.quarkiverse.flow.runner.security.FlowRunnerEndpoint;

/**
 * REST endpoint that exposes the in-memory active workflow instances tracked by this runner.
 *
 * <p>
 * Example:
 *
 * <pre>
 * GET /q/flow/instances
 * GET /q/flow/instances?status=RUNNING
 * GET /q/flow/instances/{namespace}/{name}
 * GET /q/flow/instances/{namespace}/{name}?status=RUNNING
 * GET /q/flow/instances/{namespace}/{name}/{version}
 * GET /q/flow/instances/{namespace}/{name}/{version}?status=RUNNING
 * </pre>
 */
@FlowRunnerEndpoint
@Path("/q/flow")
@Tag(name = "Workflow Instances", description = "Query in-memory active workflow instances on this runner")
@SecurityRequirement(name = "BearerAuth")
public class InstancesResource {

    @Inject
    WorkflowApplication application;

    @Inject
    WorkflowDefinitionLookup definitionLookup;

    @GET
    @Path("/instances")
    @RolesAllowed({ AuthzConsts.ROLE_ADMIN, AuthzConsts.ROLE_INVOKER, AuthzConsts.ROLE_SERVICE_READER })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "List active in-memory workflow instances", description = "Returns the workflow instances currently tracked in this runner's in-memory active instance registry, "
            + "across every registered workflow definition. "
            + "Only non-terminal instances (not yet COMPLETED, FAULTED, or CANCELLED) are included. "
            + "The response also includes the applicationId of this runner. When the durable-kubernetes module is "
            + "active, this corresponds to the Kubernetes Lease holder identity used for durable sharding; otherwise "
            + "it defaults to the application name and is not guaranteed to be unique per pod. "
            + "This endpoint enables a rebalancer service to distinguish between instances actively being processed "
            + "on this pod vs. instances persisted in the DB but not running on any pod.")
    @APIResponse(responseCode = "200", description = "Active in-memory workflow instances on this runner", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ActiveInstancesResponse.class)))
    @APIResponse(responseCode = "400", description = "Invalid status filter — terminal statuses (COMPLETED, FAULTED, CANCELLED) and unknown values are not allowed")
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied")
    public Response listActiveInstances(
            @Parameter(description = "Filter by workflow status (optional). Only non-terminal values accepted: PENDING, RUNNING, WAITING, SUSPENDED") @QueryParam("status") @ActiveStatus WorkflowStatus status) {
        return Response.ok(new ActiveInstancesResponse(application.id(), definitionLookup.definitions().stream()
                .flatMap(e -> filterByStatus(e.id(), e.activeInstances().stream(), status)).toList())).build();
    }

    @GET
    @Path("/instances/{namespace}/{name}")
    @RolesAllowed({ AuthzConsts.ROLE_ADMIN, AuthzConsts.ROLE_INVOKER, AuthzConsts.ROLE_SERVICE_READER })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "List active in-memory workflow instances (latest version)", description = "Returns the workflow instances currently tracked in this runner's in-memory active instance "
            + "registry for the latest version of the given namespace/name. Only non-terminal instances (not yet "
            + "COMPLETED, FAULTED, or CANCELLED) are included. Namespace access is validated when namespace "
            + "authorization is enabled.")
    @APIResponse(responseCode = "200", description = "Active in-memory workflow instances for the requested workflow on this runner", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ActiveInstancesResponse.class)))
    @APIResponse(responseCode = "400", description = "Invalid status filter — terminal statuses (COMPLETED, FAULTED, CANCELLED) and unknown values are not allowed")
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied to requested namespace")
    @APIResponse(responseCode = "404", description = "Workflow definition not found")
    public Response listActiveInstancesForWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Filter by workflow status (optional). Only non-terminal values accepted: PENDING, RUNNING, WAITING, SUSPENDED") @QueryParam("status") @ActiveStatus WorkflowStatus status) {

        return listActiveInstancesForDefinition(
                new WorkflowDefinitionId(namespace, name, WorkflowDefinitionLookup.LATEST), status);
    }

    @GET
    @Path("/instances/{namespace}/{name}/{version}")
    @RolesAllowed({ AuthzConsts.ROLE_ADMIN, AuthzConsts.ROLE_INVOKER, AuthzConsts.ROLE_SERVICE_READER })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "List active in-memory workflow instances for a specific version", description = "Returns the workflow instances currently tracked in this runner's in-memory active instance "
            + "registry for the given namespace, name, and version. Only non-terminal instances (not yet "
            + "COMPLETED, FAULTED, or CANCELLED) are included. Namespace access is validated when namespace "
            + "authorization is enabled.")
    @APIResponse(responseCode = "200", description = "Active in-memory workflow instances for the requested workflow on this runner", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ActiveInstancesResponse.class)))
    @APIResponse(responseCode = "400", description = "Invalid status filter — terminal statuses (COMPLETED, FAULTED, CANCELLED) and unknown values are not allowed")
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied to requested namespace")
    @APIResponse(responseCode = "404", description = "Workflow definition not found")
    public Response listActiveInstancesForWorkflowVersion(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow version", required = true) @PathParam("version") String version,
            @Parameter(description = "Filter by workflow status (optional). Only non-terminal values accepted: PENDING, RUNNING, WAITING, SUSPENDED") @QueryParam("status") @ActiveStatus WorkflowStatus status) {

        return listActiveInstancesForDefinition(new WorkflowDefinitionId(namespace, name, version), status);
    }

    /**
     * @deprecated use {@code GET /q/flow/instances/{namespace}/{name}} instead.
     */
    @GET
    @Path("/{namespace}/{name}/instances")
    @RolesAllowed({ AuthzConsts.ROLE_ADMIN, AuthzConsts.ROLE_INVOKER, AuthzConsts.ROLE_SERVICE_READER })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "List active in-memory workflow instances (latest version) - deprecated", description = "Deprecated: use GET /q/flow/instances/{namespace}/{name} instead.")
    @APIResponse(responseCode = "200", description = "Active in-memory workflow instances for the requested workflow on this runner", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ActiveInstancesResponse.class)))
    @APIResponse(responseCode = "400", description = "Invalid status filter — terminal statuses (COMPLETED, FAULTED, CANCELLED) and unknown values are not allowed")
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied to requested namespace")
    @APIResponse(responseCode = "404", description = "Workflow definition not found")
    @Deprecated(forRemoval = true)
    public Response deprecatedListActiveInstancesForWorkflow(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Filter by workflow status (optional). Only non-terminal values accepted: PENDING, RUNNING, WAITING, SUSPENDED") @QueryParam("status") @ActiveStatus WorkflowStatus status) {

        return listActiveInstancesForWorkflow(namespace, name, status);
    }

    /**
     * @deprecated use {@code GET /q/flow/instances/{namespace}/{name}/{version}} instead.
     */
    @GET
    @Path("/{namespace}/{name}/{version}/instances")
    @RolesAllowed({ AuthzConsts.ROLE_ADMIN, AuthzConsts.ROLE_INVOKER, AuthzConsts.ROLE_SERVICE_READER })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "List active in-memory workflow instances for a specific version - deprecated", description = "Deprecated: use GET /q/flow/instances/{namespace}/{name}/{version} instead.")
    @APIResponse(responseCode = "200", description = "Active in-memory workflow instances for the requested workflow on this runner", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ActiveInstancesResponse.class)))
    @APIResponse(responseCode = "400", description = "Invalid status filter — terminal statuses (COMPLETED, FAULTED, CANCELLED) and unknown values are not allowed")
    @APIResponse(responseCode = "401", description = "Authentication required - missing or invalid credentials")
    @APIResponse(responseCode = "403", description = "Access denied to requested namespace")
    @APIResponse(responseCode = "404", description = "Workflow definition not found")
    @Deprecated(forRemoval = true)
    public Response deprecatedListActiveInstancesForWorkflowVersion(
            @Parameter(description = "Workflow namespace (access validated if namespace authorization enabled)", required = true) @PathParam("namespace") String namespace,
            @Parameter(description = "Workflow name", required = true) @PathParam("name") String name,
            @Parameter(description = "Workflow version", required = true) @PathParam("version") String version,
            @Parameter(description = "Filter by workflow status (optional). Only non-terminal values accepted: PENDING, RUNNING, WAITING, SUSPENDED") @QueryParam("status") @ActiveStatus WorkflowStatus status) {

        return listActiveInstancesForWorkflowVersion(namespace, name, version, status);
    }

    private Response listActiveInstancesForDefinition(WorkflowDefinitionId id, WorkflowStatus status) {
        WorkflowDefinition definition = definitionLookup.find(id);
        return definition == null ? Response.status(Response.Status.NOT_FOUND)
                .entity("Workflow '" + id + "' not found")
                .build()
                : Response.ok(new ActiveInstancesResponse(application.id(),
                        filterByStatus(id, definition.activeInstances().stream(), status).toList())).build();
    }

    private static Stream<InstanceSnapshot> filterByStatus(WorkflowDefinitionId definitionId,
            Stream<WorkflowInstance> instances, WorkflowStatus status) {
        if (status != null) {
            instances = instances.filter(instance -> instance.status() == status);
        }
        return instances.map(instance -> InstanceSnapshot.from(definitionId, instance));
    }
}
