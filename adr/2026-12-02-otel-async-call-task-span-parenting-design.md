# Parenting HTTP, OpenAPI and gRPC Client Spans Under Their Task Span - Design Specification

**Date:** 2026-12-02
**Status:** Approved
**Issue:** [#1071](https://github.com/quarkiverse/quarkus-flow/issues/1071)
**Follows:** [Trace Context Propagation Across Workflow Tasks and Agentic Topologies](2026-10-07-opentelemetry-agentic-trace-context-propagation.md) ([#1056](https://github.com/quarkiverse/quarkus-flow/issues/1056), [#1065](https://github.com/quarkiverse/quarkus-flow/pull/1065))

## Context

[#1065](https://github.com/quarkiverse/quarkus-flow/pull/1065) added `OTelTaskSpanProxy`. It makes the `task.execute` span current around a task's `apply` call, but only for `call: Java` tasks. HTTP, OpenAPI and gRPC call tasks were excluded, because in testing their client spans got inconsistent parents: usually the incoming request's span, sometimes their own task, and sometimes a *different* task. This was recorded as a known limitation and tracked in #1071.

Goal: the outgoing client span of an HTTP, OpenAPI or gRPC call task is always a child of that task's `task.execute` span, and no task span leaks into unrelated work.

Spikes were run before this design (Quarkus 3.40.2, Serverless Workflow SDK 7.35.4.Final). They used temporary test-only probes in `opentelemetry/integration-tests` and `grpc/integration-tests`, and ran each workflow 20 times per configuration unless noted. The findings below are what the design is based on.

### Finding 1: Flow's HTTP client spans come from the Vert.x HTTP client tracer

- `HttpClientProvider` builds plain JAX-RS clients with `ClientBuilder.newBuilder()`.
  - Quarkus's `OpenTelemetryClientFilter` is not registered on them.
  - Global `@Provider` client filters are not applied either; Quarkus only auto-registers those for MicroProfile REST clients. A probe `@Provider` filter never ran.
- The `POST` client spans are created by Quarkus's Vert.x HTTP client tracer.
  - It takes the parent from the OTel context stored in the **Vert.x context that is current when the request is sent**.
  - The request is sent on a worker thread: `AbstractRequestExecutor` runs it through `thenApplyAsync` on the workflow's `ManagedExecutor`.
  - Each submission gets a fresh duplicated Vert.x context (60/60 unique in the spike), so state written there is private to that request.
- Writing the task context into the REST client's per-request context (`__context`) was not enough: only about 50% of client spans were parented correctly.

### Finding 2: making the task span current around `apply` does not reach the HTTP client span

The task span is current while `apply` builds the request, but the request is sent later on a worker. With HTTP tasks added to the proxy and nothing else changed, most client spans stayed on the incoming request's span, and some were attached to a sibling task. This matches what #1065 saw.

### Finding 3: the existing `call: Java` proxy leaks the task span into later tasks (existing bug)

The workflow was `java1 → http2 → java3 → http4`, with HTTP tasks *not* in the proxy.

| `call: Java` form | Where the body runs | http2 / http4 client span parents |
|---|---|---|
| `function(name, fn, InputClass)` | inline in `apply` | 40/40 incoming request span (no leak) |
| `function(name, fn)` (types inferred; also used for agents) | `supplyAsync` on `ManagedExecutor` | **~50% attached to the previous Java task** (same with 0 ms and 50 ms bodies) |

How it happens:
1. The body is submitted from inside the proxy's scope, so its worker gets a fresh duplicated Vert.x context that holds the task span.
2. When the body finishes, MicroProfile Context Propagation "restores" that context's previous value, which is also the task span.
3. The task's future completes on that worker, and the workflow continues synchronously in the same Vert.x context.
4. The next task's work (for example the next HTTP request's submission) inherits the previous task's span.

The same leak affects gRPC more severely. Today, **40/40** gRPC client spans in `java1 → greet1 → java3 → greet2` are children of the previous Java task, because the gRPC tracing interceptor reads `Context.current()` synchronously inside `apply`.

### Finding 4: gRPC starts its call inside `apply`

`GrpcExecutor` calls `channel.newCall(..)` and starts the call synchronously inside `apply`. Quarkus's `GrpcTracingClientInterceptor` reads `Context.current()` at that point. With `CallGRPC` added to the proxy, 40/40 gRPC client spans were children of their own task, with or without the leak fix.

## Decision

### 1. Fix the leak in `OTelTaskSpanProxy` (all accepted task types)

When the proxy wraps a task, it also remembers the context that was current *before* it made the task span current (the "entry context").
- If the task's future is already done when `apply` returns, nothing changes: the proxy's scope has already restored the caller's context.
- Otherwise the proxy returns a new future. When the task's future completes, the completing thread re-attaches the entry context first and then completes the returned future. As a result, the workflow continues with the context it had before the task, not with the task span.
- The re-attach is deliberately **not** undone afterwards. The completing Vert.x context is the task's own worker context. Restoring the task span there, which is what a normal try-with-resources scope would do, put the leak back in 1–30% of runs. Leaving the entry context in place gave 100/100 clean runs. If the future completes on the caller's context instead, the entry context is exactly what was there before the task, so this matches the proxy's own scope close.

This also fixes the existing `call: Java` leak, independently of #1071.

### 2. Hand the task context to each HTTP/OpenAPI request explicitly

- **Decorator hook (`quarkus-flow`, core).** Open Workflow SDK 8 takes a single list of request decorators, which `WorkflowApplicationCreator` supplies with `MetadataPropagationRequestDecorator`. A new small core SPI, `FlowHttpRequestDecorator` (discovered with `ServiceLoader`, no OTel types), lets integrations add decorators to that list. With SDK 7 this used the SDK's `HttpRequestDecorator` `ServiceLoader` SPI, which SDK 8 removed.
- **Decorator (`quarkus-flow-opentelemetry`).** A `FlowHttpRequestDecorator` adds the task's span context to the request as a request property.
  - The decorator resolves it from `WorkflowInstrumentationContext` using the task position, iteration and retry attempt.
  - It does nothing when the task-span-current switch is off or there is no instrumentation context.
- **Client filter hook (`quarkus-flow`, core).** `HttpClientProvider` registers `ClientRequestFilter`s supplied through a new small core SPI when it builds each client. The SPI has no OTel types, like `FlowContextPropagator`. It is needed because `@Provider` filters are not applied to these clients (Finding 1).
- **Filter (`quarkus-flow-opentelemetry`).** It runs on the worker that sends the request. It reads the request property and attaches the task context to the **current** Vert.x context, only if that context is a duplicated one. Finding 1 shows that context is private to the request.
  - It also attaches it to the REST client's per-request duplicated context (`__context`), and keeps it in a local of that context.
  - A request customizer hook on the same SPI attaches the kept context again just before the request headers are written (see Implementation notes).

OpenAPI tasks use the same SDK HTTP executor, client provider and decorators, so they are covered by the same mechanism.

### 3. Add HTTP, OpenAPI and gRPC to `OTelTaskSpanProxy.accept`

- **HTTP and OpenAPI.** With the leak fixed, including them is safe. Work done inside `apply` then runs under the task span: request decorators, auth providers that start a token call, and log correlation. Every supported call type then behaves the same. The handoff in (2) is still required for the client span itself.
- **gRPC.** The proxy alone is enough (Finding 4); no channel interceptor is needed.
- **Still excluded.** A2A, AsyncAPI and MCP have no Quarkus Flow integration and stay excluded. `call: <function>` referring to a catalog or inline function also stays excluded.

### Spike results for the combined design

Combined means the leak fix, HTTP in the proxy and the handoff, applied to the sequential and fork HTTP workflows plus `java1 → http2 → java3 → http4`:

| Configuration | Client span parents |
|---|---|
| Combined | **140/140 own task** |
| Leak fix + HTTP in proxy, no handoff | No sibling-task parents, but about 75% still on the incoming request span. This confirms the handoff is required. |
| gRPC in proxy (± leak fix) | 40/40 own task |

## Alternatives Considered

- **Handoff only; keep HTTP and OpenAPI out of the proxy.** Lowest risk for HTTP, and it was the agreed fallback. Rejected once Finding 3 showed the leak has to be fixed anyway. After that, including HTTP and OpenAPI costs nothing and makes every supported call type consistent.
- **Global `@Provider` client filter plus the request's `__context`.** Not applied to Flow's clients, and attaching to `__context` alone gave about 50% correct parents (Finding 1).
- **Wrap the workflow `ManagedExecutor` to scope OTel propagation per submission.** This was the original plan for the leak. Rejected because the leak is not in the submission: it comes from the workflow *continuing* in the previous task's worker context (Finding 3). Fixing it at the proxy targets exactly the tasks that make a span current, and does not change context propagation for every executor submission (including CDI request context).
- **gRPC channel interceptor that makes the task context current.** Not needed (Finding 4). It stays a fallback if ITs show otherwise.
- **Upstream Quarkus fix only.** The behaviors involved (per-task duplicated contexts, the tracer reading the sending context) are Quarkus design choices rather than clear bugs, and the leak is triggered by Flow's proxy. No upstream dependency is needed. An upstream issue may still be filed to discuss honoring the REST client's per-request `__context` in the Vert.x client tracer.
- **Keep the exclusion (status quo).** Leaves #1071 open, and leaves the existing `call: Java` leak and the 40/40 misparented gRPC spans in place.

## Consequences

### Positive

- HTTP, OpenAPI and gRPC client spans are children of their own `task.execute` span. This holds whether the workflow is started from a request, a fork branch, or after Java tasks.
- Fixes an existing bug: a task span from a `call: Java` task no longer leaks into later tasks' client spans.
- Every supported call type (Java, HTTP, OpenAPI, gRPC) runs `apply` with the task span current.
- Core stays OTel-free: the new filter SPI, like `FlowContextPropagator`, has no OTel types.

### Negative / Risks

- **Quarkus internals.** The design relies on:
  - the Vert.x HTTP client tracer taking its parent from the Vert.x context that is current at send time;
  - `QuarkusContextStorage` storing the OTel context in duplicated Vert.x contexts;
  - `AbstractRequestExecutor` sending on a fresh worker submission.

  Repeated-run ITs guard these across upgrades.
- **Sticky entry-context reset.** This is a deliberate non-closed attach on the completing context. It is safe on per-task worker contexts and equivalent to a scope close on the caller's context. The ITs must cover completion on both. It is documented in code. A third kind of completing context exists: one owned by someone else, when a Java function returns a future that application code completes. The attach must not stay there (see Implementation notes).
- **Auth-chained requests.** When an `AuthProvider` is configured, the request is still sent with `thenApplyAsync` on the executor. However, the submission happens when the auth future completes, which may be on another thread. The filter still only writes to a duplicated *current* context. Whether that context is private to the request on this path needs IT coverage.
- **Behavior change.** For HTTP, OpenAPI and gRPC tasks, `Span.current()` inside `apply` (decorators, auth providers) is now the task span. The existing `quarkus.flow.otel.task-span-current=false` opt-out covers this and also disables the handoff.
- **Applications that replace Flow's HTTP client** (by overriding the client provider object through a `WorkflowApplicationBuilderCustomizer`) don't get the filter. This will be documented.

## Verification

- **Unit tests:**
  - **`OTelTaskSpanProxyTest`:**
    - accepted types now include `CallHTTP`, `CallOpenAPI` and `CallGRPC`;
    - the entry context is re-attached on asynchronous completion;
    - a completing context owned by application code is restored after completion;
    - completion that is already done is unchanged;
    - the disabled switch is honored.
  - **Decorator:** the property is set for the right task, iteration and retry attempt. It is a no-op when the switch is off or there is no instrumentation context.
  - **Filter:** it attaches only to a duplicated current context and is a no-op without the property.
  - **Core SPI:** `HttpClientProvider` registers supplied filters, and works with none.
- **Integration tests (repeated runs):**
  - **`HttpCallTaskSpanIT`:** the assertion flips. Every client span's parent is now its own `task.execute` span, for the sequential and fork workflows. A direct-start case (`flow.instance(..).start()`) is added.
  - **New leak IT:** a `function(name, fn)` Java task followed by HTTP tasks. The HTTP client spans are never parented to the Java task.
  - **New OpenAPI IT:** an OpenAPI document served by the IT application.
  - **New gRPC OTel IT** (`opentelemetry/integration-tests-grpc`): a Java task followed by gRPC tasks; each gRPC client span's parent is its own task. This is tested both from a request and with a direct start.
  - **Negative control:** with `quarkus.flow.otel.task-span-current=false` the old behavior returns.
  - `AgenticTraceContextIT` stays green.

## Implementation notes

Differences from the design above that showed up while implementing it:

- **Request customizer re-attach.** When the workflow is started outside a request, the worker that runs the filters is not a Vert.x thread. Before sending, the REST client switches to its per-request context and restores there the OTel context of that worker (MicroProfile Context Propagation), which is often `Context.root()`. This replaced the task context in the first HTTP call of each workflow instance, giving root client spans. The core SPI therefore also has a `customizeRequest(HttpClientRequest)` default method, registered as a Vert.x request customizer on Quarkus-built clients. It runs on the per-request context after that restore and before the headers are written. The OTel filter uses it to attach the task context kept in the per-request context again. With it, the direct-start ITs pass in every run.
- **Sticky reset limited to the leaked context.** A `call: Java` function can return a `CompletableFuture` (or a `Uni`) that application code completes on its own thread pool, the common pool or a Vert.x event loop. A never-closed attach there would overwrite a context Quarkus Flow doesn't own, and later unrelated code on that thread would inherit the workflow's trace. The entry context therefore stays attached only when the completing context still carries this task's `FlowTaskSpanRef`, which is the leak the reset exists for. On any other context, it is attached only while the task's future completes (so the workflow still continues under it), and the completing thread's own context is then restored.
- **SPI loading.** The SPI is loaded with the thread context class loader, falling back to the interface's class loader, once per `HttpClientProvider`. Unlike `FlowContextPropagator`, the interface's class loader alone does not see the application's services in Quarkus test and dev modes.
- **Builder branches.** The filters are registered for both the Quarkus and the fallback `ClientBuilder`. The request customizer is only available on the Quarkus builder.
- **Separate gRPC IT module.** The gRPC OTel ITs live in `opentelemetry/integration-tests-grpc`. This keeps gRPC, protobuf codegen and a second server out of the HTTP OTel IT module. The gRPC server and client use random test ports.
  - The module needs an injection point for the `flowGrpc` client (`@GrpcClient("flowGrpc")`); otherwise Quarkus does not create the channel.
  - Its negative control asserts that client spans are never children of task spans. With the opt-out, a gRPC call after a Java task starts a new trace, which is the behavior reported in #1071.

## Known limitations

- **A2A, AsyncAPI and MCP call tasks** are still excluded (no Quarkus Flow integration).
- **gRPC with the SDK's default channel.** When no Quarkus gRPC client is configured for the target, the SDK builds a plain `ManagedChannel` without OTel instrumentation, so no gRPC client span is produced at all.
- **Asynchronous Java functions** that return a `CompletableFuture` and make non-blocking client calls: those calls' spans are only about 50% parented to the task in the spike. The future is completed outside the task body, which is the same class of problem as HTTP but in user code. Out of scope.

## Related

- [2026-10-07 Trace Context Propagation Across Workflow Tasks and Agentic Topologies](2026-10-07-opentelemetry-agentic-trace-context-propagation.md): its "Known limitations" entry for asynchronous call tasks is resolved by this ADR, except for A2A, AsyncAPI and MCP.
- [2026-08-28 OpenTelemetry Trace Propagation Design](2026-08-28-opentelemetry-trace-propagation-design.md)

## References

- [#1071](https://github.com/quarkiverse/quarkus-flow/issues/1071), [#1065](https://github.com/quarkiverse/quarkus-flow/pull/1065)
- Serverless Workflow SDK 7.35.4.Final: `HttpRequestDecorator`, `AbstractRequestExecutor`, `GrpcExecutor`, `CallableTaskProxyBuilder`
- Open Workflow SDK 8.0.0-CR2: `JakartaTransportFactory.HTTP_REQUEST_DECORATOR`, `JakartaHttpRequestDecorator`, `JakartaHttpTransport`
- Quarkus 3.40.2: `InstrumenterVertxTracer.sendRequest`, `QuarkusContextStorage`, `OpenTelemetryMpContextPropagationProvider`, `GrpcTracingClientInterceptor`
