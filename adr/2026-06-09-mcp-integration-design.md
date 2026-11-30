# MCP access to Quarkus Flow workflows

**Proposed June 6, 2026 · Revised November 30, 2026**

## Context

Quarkus Flow runs definitions based on the Open Workflow Specification, formerly Serverless Workflow, a CNCF Sandbox project. The Runner exposes workflow discovery, version resolution and instance execution over REST. MCP clients need access to the same operations. A client may also submit a generated definition that has never been registered with the Runner. This requires a separate lifecycle for validation, approval and execution. [Project rename](https://open-workflow-specification.org/blog/general/announcing-rename-to-open-workflow-specification/) · [Runner API](https://github.com/quarkiverse/quarkus-flow/blob/c09c124a226c6661ffcaebe8b9eb5ec078c33223/docs/modules/ROOT/pages/runner.adoc)

## Decision

Add an opt-in MCP server for Quarkus Flow. The initial release exposes explicitly published, versioned workflows. A separate opt-in capability accepts agent-authored workflows composed from approved operations.

### Shared execution and discovery

Add the proposed `quarkus-flow-mcp` extension and shared `quarkus-flow-api` module **in this repository**. Reuse Quarkiverse MCP Server for tools, resources, prompts and transports. Keep the shared API independent of REST and MCP. Extract lookup, authorization and execution from the existing Runner as each operation gains a second caller. Reuse the runtime's version comparator and instance lifecycle. The Runner's REST routes and response contracts have existing callers. Cover those contracts when moving the logic. [Quarkiverse MCP Server](https://github.com/quarkiverse/quarkus-mcp-server) · [Runner design](2026-05-05-workflow-runner-rest-api-design.md) · [Runner API issue #52](https://github.com/quarkiverse/quarkus-flow/issues/52)

Check the authenticated caller's access to the namespace, definition and instance in the shared API. The Runner's REST filter reads URI parameters, while MCP passes identifiers as tool arguments. Apply publication and authorization filters before listing definitions, issuing cursors, reading schemas or returning results. Scope downstream credentials to the permitted operations and record the caller's identity.

| MCP surface | Proposed contract |
| --- | --- |
| Tools for discovery | `list_workflows` returns names, resolved versions and short descriptions. Filter by namespace or search text, cap page size and response bytes, and return an opaque continuation cursor tied to the query and visibility scope. Provide a tool to fetch one schema for clients with tool-only support. |
| Tools for execution | `execute_workflow` accepts namespace, name, optional version, input and a caller-generated idempotency key. Resolve the version once. Return an instance ID, resolved workflow coordinates and an owner-aware polling reference as soon as the start is accepted. |
| Tools for follow-up | `get_workflow_instance` polls active state and consumes a cached terminal result on its first authorized retrieval. `list_instances` pages summaries of active and cached terminal instances on the queried Runner. Listing leaves the cache entries available for polling. |
| Resources | Use the `flow://` scheme. Definition lists return the same bounded summaries. Fetch schema and permitted definition detail for one version at `flow://definitions/{namespace}/{name}/{version}`. Offer the supported DSL schema and examples under `flow://spec/`. |
| Prompts | `construct_workflow_input` helps prepare an invocation. `analyze_workflow_input_schema` explains fields and constraints. `analyze_workflow_schema` explains workflow steps, dependencies and effects. `generate_workflow` guides authoring against the supported subset. Prompts are optional client conveniences. |

Start with direct registry lookup. If profiling justifies caching, cache immutable metadata by publication revision and resolved coordinates. Reauthorize on each read and invalidate derived lists or latest-version entries when registration, publication or visibility changes. This also covers definitions added by the Runner's file watcher.

### Asynchronous results and callbacks

The first implementation uses polling and a bounded, per-Runner in-memory cache for completed asynchronous calls. It supports short runs that finish before the caller's first poll. Extend the existing Runner `/q/flow/instances` resource to serve the active registry and this cache. REST and MCP use the same lookup and consumption rules. [Runner terminal cache #1193](https://github.com/quarkiverse/quarkus-flow/issues/1193) · [Runner polling API #1194](https://github.com/quarkiverse/quarkus-flow/issues/1194)

1. **Locate the instance.** The existing REST start response includes the instance ID and `workflowApplicationId`. Include the resolved workflow coordinates and owner in the proposed polling reference. In a replicated deployment, the reference needs a routable, per-replica identity or gateway affinity that lasts through the cache retention window. Outside the Kubernetes lease configuration, replicas can share the same application ID. While the instance is active, `discovery` can resolve its current owner when cluster-wide lookup is available. Once the instance terminates, callers use the owner recorded in the polling reference. [Runner API](https://github.com/quarkiverse/quarkus-flow/blob/c09c124a226c6661ffcaebe8b9eb5ec078c33223/docs/modules/ROOT/pages/runner.adoc) · [Instance discovery design](https://github.com/quarkiverse/quarkus-flow/blob/c09c124a226c6661ffcaebe8b9eb5ec078c33223/adr/2026-11-13-global-instance-lookup-design.md)
2. **Cache completion.** On completion, fault or cancellation, the executing Runner caches a snapshot keyed by resolved workflow coordinates and instance ID. Store terminal status and output or error. Start the configurable TTL at termination and enforce configurable capacity and payload-size limits. Coordinate the transition from active state to cached result so a racing poll cannot report a missing instance between the two.
3. **List instances.** The existing `GET /q/flow/instances` and workflow-scoped variants return summaries of both active instances and terminal instances still in this Runner's cache. The existing `status` filter also accepts `COMPLETED`, `FAULTED` and `CANCELLED`. Listing or filtering returns metadata without consuming output. Callers that use the unfiltered list to count active work, including rebalancers, must exclude terminal statuses.
4. **Poll one instance.** Add a consuming `POST` on the same versioned path, `/q/flow/instances/{namespace}/{name}/{version}?instanceId={id}`. Polling an active instance returns its current state. On the owner, the first authorized terminal poll atomically takes the snapshot and returns its output or error. The instance then disappears from subsequent lists. Concurrent REST and MCP callers can consume that result only once. An unauthorized poll cannot evict it. A lost response after consumption also loses the caller's opportunity to read the cached result.
5. **Handle a cache miss.** After consumption, TTL expiry, capacity eviction or process restart, the Runner can report only that the result is unavailable. A stale owner reference can also miss a result if another replica finished the run after failover. Durable history and repeatable reads require an external repository, such as Logic Data Index, that has independently recorded the execution.

An MCP host can poll with backoff without opening an inbound listener. Optional HTTP completion callbacks for hosts with a reachable receiver are tracked separately in [Runner issue #623](https://github.com/quarkiverse/quarkus-flow/issues/623). Future callback delivery needs its own pending payload or result reference so that consuming the polling entry cannot discard an undelivered callback.

For MCP starts, reserve the idempotency key and instance identity before dispatch. Within the idempotency window, a duplicate request from the same principal in the same namespace returns the original receipt, even after its result has been consumed. Reusing the key for different input returns a conflict. Downstream writes need their own idempotency or reconciliation.

Return structured tool errors with a stable reason, retry guidance and a correlation ID. Distinguish invalid input, unavailable or invisible workflow, policy rejection, unavailable result, conflicting key, execution failure and temporary unavailability. Reserve protocol errors for malformed or unsupported MCP requests. Redact downstream bodies and secrets. A missing active instance alone cannot establish success, failure or expiry.

### Agent-authored workflows

The agent drafts YAML from the published schema, examples and a namespace-scoped operation catalog. A service owner opts an operation into that catalog with a version, input and output schemas, side effects, permitted destinations and data scope. The platform resolves those operations to installed connectors. Installing a CDI bean, LangChain4j tool or community catalog entry is insufficient to publish it.

1. **Propose and inspect.** Validation parses the definition without invoking its tasks. Parse within size and depth limits and check the supported DSL subset, schemas, referenced operations, allowed data paths and execution budget. Return the ordered steps, data destinations, possible effects, diagnostics and a server-issued plan reference bound to immutable content. A preview can disclose conditional steps and unknown outcomes.
2. **Review.** Present the generated definition, resolved operations and inputs for human review. Record the authenticated reviewer's approval against the plan digest, operation versions, inputs, tenant, caller and expiry. If any bound value changes, require a new approval.
3. **Execute the reviewed plan.** The start tool accepts the approved reference. Recheck authorization and policy at admission and at calls to protected operations. Give generated definitions a server-owned identity and an isolated registry. The normal SDK definition factory is also used to register published workflows. Keep the approved bytes and pinned dependencies available for recovery until the run finishes. Expire drafts and results under separate retention policies.
4. **Enforce execution limits.** Initially allow read-only operations and bounded control flow. Reject arbitrary endpoints, scripts, containers and external imports. Run generated workflows in a restricted worker with scoped credentials and network access. Enforce limits on elapsed time, steps, iterations, retries, parallelism, output size and concurrent runs per tenant. Record the initiator, reviewer, plan digest, policy decision, operation versions and outcome. Return access-controlled references for sensitive results.

Approval applies to one run. Publishing a generated definition for reuse follows the existing workflow review, testing and deployment process. Applications with a topology known at build time can use the existing LangChain4j integration. [Build-time generation ADR](2026-05-15-buildtime-agentic-workflow-generation.md)

### Calling CDI functions from YAML

The Java DSL's `call: Java` task carries a live function object. A YAML string cannot supply that object. Introduce a `WorkflowFunctions` registry in the Flow runtime so a YAML definition can reference a published function by identifier. The loader validates the reference against the registry. The executor calls the CDI-managed implementation and maps its return value into workflow data. The Open Workflow Specification defines function calls. Resolving one to a local CDI implementation is a Quarkus Flow extension, and definitions using that binding require a runtime that supplies it. The exact YAML spelling and registration API are tracked in [issue #1192](https://github.com/quarkiverse/quarkus-flow/issues/1192).

The MCP catalog exposes the permitted identifiers and schemas from that same registry. YAML execution also works in applications without MCP. A function must be packaged in the application or custom Runner image that executes the task, including any isolated worker used for generated definitions. Mounting a workflow file supplies the definition alone. [Existing Java DSL binding](https://github.com/quarkiverse/quarkus-flow/blob/c09c124a226c6661ffcaebe8b9eb5ec078c33223/core/runtime/src/main/java/io/quarkiverse/flow/dsl/types/CallJava.java)

### Runner distribution

Publish `quarkus-flow-mcp` as an application extension. An application adds it with a transport to expose its published Quarkus Flow workflows over MCP. It depends on the shared Flow API and can run independently of the Runner REST extension, PostgreSQL and Kafka. The proposed `-messaging-mcp` image packages that same extension in the Runner application with the existing `-messaging` dependencies and Streamable HTTP transport.

| Deployment | Proposed packaging and operating contract |
| --- | --- |
| Local Docker | The MCP client can launch a version-pinned Runner container over stdio. Provide a local build/profile using the minimal Runner's file-backed store and fixture workflows. Keep protocol output on stdout and logs on stderr. The host controls mounts and credentials. A demo that needs Kafka or PostgreSQL supplies those services explicitly. |
| Hosted | Publish a proposed `quay.io/quarkiverse/quarkus-flow-runner:<version>-messaging-mcp` flavour that adds MCP to the messaging dependency set. PostgreSQL/JPA, Kafka and Kubernetes lease coordination support durable, event-driven workflows. Expose Streamable HTTP with authenticated access. Require configured authorization before serving hosted MCP, including protection of co-located REST routes. The shared container profile currently defaults Runner security to `none`. |
| Embedded Quarkus application | Add the extension and chosen transport to an application that already contains workflows. MCP itself has no Kafka dependency. The team selects persistence and publishes the workflows it owns. |

The local and hosted paths share tool contracts. Publish the local launch instructions with a tested image reference and document storage lifetime on container removal. Each build declares the MCP versions and features exercised against supported clients. Manage the Quarkiverse extension version centrally. [Runner image profiles](https://github.com/quarkiverse/quarkus-flow/blob/c09c124a226c6661ffcaebe8b9eb5ec078c33223/runner/app/pom.xml) · [Container defaults](https://github.com/quarkiverse/quarkus-flow/blob/c09c124a226c6661ffcaebe8b9eb5ec078c33223/runner/app/src/main/resources/application-container.properties) · [MCP versioning](https://modelcontextprotocol.io/specification/versioning)

## Delivery and validation

| Phase | Implementation and verification |
| --- | --- |
| 0 · Shared API | Extract the Runner operations and verify REST parity for version resolution, namespace visibility and starts. Reuse the same operations in `WorkflowRPCService` and `ManagementLifecycleRPCService` where contracts match. Dev UI and Dev MCP keep their development-only lifecycle and diagnostics. |
| 1 · Registered workflow tools | Start via local Docker and the hosted flavour. Route a poll to the owner after a short run finishes. Verify that repeated lists and terminal-status filters show a cached instance until a targeted poll consumes it or it expires. Cover active polling, completion racing with a poll, concurrent REST/MCP consumption, and denial without eviction. Test duplicate submission, TTL, capacity and payload limits, and cache loss on restart. |
| 2 · Resources | Verify bounded discovery on a large catalog, detail on demand, and visibility changes between pages and after a cache hit. |
| 3 · Authoring prompts | Verify input assistance and step explanation with supported clients. A draft can enter ordinary Git review at this stage. |
| 4 · Controlled dynamic execution | Test rejection of unpublished operations, inputs changed after approval and workflows that exceed execution limits. Verify that a restarted worker resumes the approved definition. Exercise a YAML call to a published CDI function and reject an unknown identifier before execution. Keep hosted composition opt-in. |

## Alternatives considered

- **Wrap the Runner REST API in an MCP adapter.** This reuses existing HTTP endpoints but adds a network call for embedded deployments and ties MCP to REST response formats. Extracting shared operations gives both transports the same version resolution and authorization checks.
- **Publish all generated definitions through Git.** This uses the existing registration path and works for reusable definitions. Executing a one-off definition then requires publication and subsequent cleanup.
- **Let the MCP client orchestrate individual calls.** The client would own retries, state and recovery across disconnects. Submitting a definition gives the Runner one workflow instance to track and resume.

## Consequences

Polling retains terminal output only within the owning process and the configured cache limits. Deployments that need historical queries can index execution outcomes externally. Generated execution adds an isolated registry, an approval record and a worker that enforces resource limits. Cache size and TTL defaults, the local image publishing strategy and the approval interface remain open implementation decisions.

[ADR issue #620](https://github.com/quarkiverse/quarkus-flow/issues/620) · [MCP epic #619](https://github.com/quarkiverse/quarkus-flow/issues/619) · [PR #621 review](https://github.com/quarkiverse/quarkus-flow/pull/621) · [Quarkus Dev MCP](https://quarkus.io/guides/dev-mcp/)
