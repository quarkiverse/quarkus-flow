# OIDC Phase 1: Token Propagation, Token Cache and Proactive Refresh - Design Specification

**Date:** 2026-12-02
**Status:** Proposed
**Issue:** [#671](https://github.com/quarkiverse/quarkus-flow/issues/671) (epic [#606](https://github.com/quarkiverse/quarkus-flow/issues/606), follows Phase 0 [#633](https://github.com/quarkiverse/quarkus-flow/issues/633))
**Supersedes:** §2, §3, §4, §5, §7, §8, §9, §10 and the Phase 1 module/issue breakdown of [2026-06-03 token propagation and exchange](2026-06-03-token-propagation-exchange-design.md) for Phase 1
**Related:** [2026-07-06 OIDC client delegation](2026-07-06-oidc-client-delegation.md), [2026-07-07 unified client naming](2026-07-07-unified-client-naming-pattern.md)

## Context

`quarkus-flow-oidc` owns OAuth2/OIDC through the SDK `AuthProviderFactory` seam:

- `FlowOidcAuthCustomizer` installs `OidcAuthProviderFactory` (a `DefaultAuthProviderFactory` subclass).
- The factory builds one `OidcClientAuthProvider` per OAuth2/OIDC policy, once per workflow definition.
- `OidcClientAuthProvider.content(...)` runs per HTTP call. It resolves an `OidcClient` (named override through `OidcConfigResolver`, else `OidcClientRegistry`, else a client registered at runtime), resolves the token-exchange subject/actor from DSL expressions, and calls `client.getTokens(...)`.

The 2026-06-03 ADR describes Phase 1 on top of an `HttpRequestDecorator`/`AuthenticationRegistry` design that was never built. This ADR restates Phase 1 on top of the code that exists.

Three facts from the current code drive the design:

1. **There is no token cache.** `OidcClient.getTokens()` calls the token endpoint every time, so every HTTP task, client credentials included, does one token request.
2. **`AuthProvider.content(...)` is asynchronous** (`CompletableFuture<String>`) since SDK 7.35, and it runs on whatever thread the SDK uses for the task. `SecurityIdentity` isn't reliably available there (sdk-java#1481).
3. **Instance metadata is persisted, except `@MetaTransient` values.** The JPA, Redis and MVStore (big-map) stores write instance metadata through `PersistenceMetaUtils.durableMetadataAsStream`, which skips values whose class is annotated with `@MetaTransient`. `quarkus-flow-opentelemetry` already keeps its per-instance context this way (`WorkflowInstrumentationContext`). A raw subject token can live in metadata only inside a `@MetaTransient` holder.

The factory only runs for tasks that declare an [authentication policy](https://github.com/open-workflow-specification/specification/blob/main/dsl-reference.md#authentication). A task without one never reaches the extension. This ADR keeps that limit: propagation applies to tasks whose policy is OAuth2/OIDC.

## Decision

### 1. Decision flow inside `OidcClientAuthProvider`

Everything happens in `content(...)`, which already knows the workflow id, the task name and the policy name. That is the input to the configuration cascade.

```
content(workflow, task, model, uri):
  mode = configResolver.resolveMode(workflowId, taskName, policyName)   # cascade, see §5
  subject = subjectTokenResolver.resolve(workflow, task, model, policy)  # see §2

  if mode == PROPAGATE:
      if subject is empty: fail          # authentication error, the call is not sent (§1.1)
      return subject
  if grant == TOKEN_EXCHANGE:
      if subject is empty: fail          # authentication error, nothing is requested (§1.1)
      key = (clientId, sha256(subject), audience, scopes)
  else if grant == CLIENT_CREDENTIALS:
      key = (clientId, "", audience, scopes)
  else:                                  # password (deprecated grant), refresh: never cached
      return negotiate()

  token = tokenCache.getOrAcquire(key, instanceId, () -> negotiate(subject))
  return token.accessToken
```

Propagation wins over exchange when both are configured, as the issue requires. The policy's own endpoint, client and grant are then ignored for that task.

#### 1.2 No client at startup for a propagated policy

Review pointed out that clients are also created before any call. Two paths do it: the clients generated at build time as `quarkus.oidc-client.<policy>.*` (YAML/JSON workflows), and `OidcClientWorkflowRegistrar.registerStaticOidcClientsFor`, which runs while the workflow definition is built at startup and creates the clients not generated at build time (Java DSL workflows). A workflow that only propagates uses neither client, but creating them can still fail.

Checked against `quarkus-oidc-client` 4.0.1 (`OidcClientRecorder.createOidcClientUni`) and with a unit test:

- A failed or slow discovery becomes a `DeferredOidcClient` with a warning, retried on first use. An invalid URL becomes a `DisabledOidcClient`. Only a `ConfigurationException` fails, and the generated keys (id, URL, client id, secret, grant, scopes) can't cause one. So the build-time clients delay startup by at most the connection timeout per unreachable issuer, but don't fail it.
- The registrar wraps every error in an `IllegalStateException` that fails startup. `OidcClientConfigFactory` throws for `PRIVATE_KEY_JWT` and for an invalid authority before any request.

Decision: the registrar doesn't create a client when `resolveTokenPropagation(workflowId, taskName, policyName)` is `true`. A client that already exists (generated or configured by the user) is still mapped to the policy's endpoint, so tasks that don't propagate keep using it and the user's `quarkus.oidc-client.<policy>.*` settings. The registrar doesn't see task-level keys for a named policy. That is safe: a task that turns propagation off finds no client and creates it on its first call (`registerDynamicOidcClientFor`), the same path used for policies with expressions; a task that turns it on just leaves an unused client, as before.

The build-time clients stay: `token-propagation.enabled` is runtime configuration, so the build can't know it. The docs show `quarkus.oidc-client.<policy>.client-enabled=false` for a client that no call uses.

| Option | Pros | Cons |
|---|---|---|
| **Skip creation in the registrar for propagated policies (chosen)** | Small change; removes the startup failures that exist; tasks that don't propagate still work | A task that doesn't propagate, under a policy that does by default, sees a client configuration error on its first call instead of at startup |
| Make any eager registration failure non-fatal | Covers every case | Loses fail-fast for misconfigured workflows that don't propagate |
| Stop generating clients at build time and create them all in the registrar | One path, propagation applies to all | Breaks users who override `quarkus.oidc-client.<policy>.*`; out of scope |
| Docs only | No risk | The Java DSL startup failure stays |

#### 1.1 Missing subject token: fail the task

Spike result (2026-12-02, SDK 7.35.4.Final, `EmptyAuthContentSpikeTest`): `AbstractRequestExecutor.addAuthHeader` always sets the header with `String.format("%s %s", scheme, content)`.

| `content(...)` completes with | Header received downstream |
|---|---|
| `null` | `Authorization: Bearer null` |
| `""` | `Authorization: Bearer ` |

The SDK has no way to say "no header", so the issue's requirement ("missing subject token ⇒ no `Authorization` header") can't be met from the extension alone.

Spike result (2026-12-03, same SDK): when `content(...)` completes exceptionally, the request is not sent. A `WorkflowException` reaches the workflow unchanged (type, status, title, details), and a `try`/`catch` on its error type catches it. Any other exception reaches the workflow as is, with no `WorkflowError`, so it can't be caught by type.

| Option | Behaviour | Trade-off |
|---|---|---|
| A. Upstream change: skip the header when `content` is `null` or blank | Exactly what the issue asks | Rejected 2026-12-03: the SDK won't make this change ([sdk-java#1898](https://github.com/open-workflow-specification/sdk-java/issues/1898)) |
| B. Return `""` | Downstream gets `Bearer ` and answers 401 | A malformed header; some gateways log it as an attack. The 401 says nothing about the cause |
| **C. Fail the task with the spec's authentication error** (chosen) | `errors/authentication`, status 401, before anything is sent | Goes against the letter of the issue (downstream owns the 401), but it is the only option that sends no bogus header, explains the cause and can be caught by type |

Phase 1 uses C. Without the SDK change, "no header" was never available: the real alternative to failing is sending `Bearer null`.

The error's `title` names the purpose (`No subject token for token propagation` / `... token exchange`). Its `details` name the task, workflow and policy, then list what each source had, for example `Checked: policy subject: none; input 'subjectToken': missing; caller: anonymous.`, and never contain a token. The capture listener records why it captured nothing (anonymous caller, no request context, no token credential, missing attribute) in a `@MetaTransient` `UncapturedSubjectToken` under the same metadata key, so the reason is available when the call fails. When capture is turned off or no Quarkus Security extension is present, nothing is recorded: the resolver finds that out by itself (configuration, bean lookup), so instances pay nothing for it. Only the per-instance reasons, which can't be known later, are recorded. An instance that holds neither record was restored after a restart.

The core HTTP resilience retries this error and counts it towards opening the circuit breaker, like any other `RuntimeException` (verified 2026-12-03 with retry and circuit breaker on): one call without a token opened the breaker, a later caller with a token got `CircuitBreakerOpenException`, and the authentication error was replaced by that exception. The fix belongs in core: [#1213](https://github.com/quarkiverse/quarkus-flow/issues/1213) (don't retry or count 4xx errors). Until then the docs tell users to turn retry and the circuit breaker off, or provide a `TypedGuard`, for the calls that use propagation or exchange.

#### 1.3 Named clients don't evaluate the policy's endpoint

Review found that `content()` evaluated the policy's authority, client ID and secret on every call, before checking the routing to a named client: it needs the grant to choose between exchange and client credentials, and scopes and audiences for the cache key. On `main` those expressions were evaluated only for a client built from the policy. A call routed to a named client then failed when an expression it doesn't use couldn't be evaluated, for example a `${ $secret.* }` with no value in that environment (confirmed with a unit test, 2026-12-09: an expression error, status 400). The factory now passes the policy's static `EndpointKey` (grant, scopes and audiences hold no expressions) beside the resolver, and `content()` resolves the client name first and evaluates the endpoint only when there is no named client. The authority can't hold an expression (`EndpointKey.from` reads only a literal URI), so only the credentials were affected.

| Option | Pros | Cons |
|---|---|---|
| **Static policy key, endpoint resolved only without a named client (chosen)** | Same behaviour as `main` for named clients; small change | One more constructor parameter on the internal provider |
| Evaluate always, ignore the failure when there is a named client | Smallest diff | Hides errors; evaluates expressions for nothing on every call |
| A memoized supplier for the endpoint | Lazy without a new parameter | Still needs the static grant to choose the path; harder to follow |

### 2. Subject token resolution

`SubjectTokenResolver` (application-scoped bean) returns `Optional<String>` in this order:

1. **DSL expression** on the policy (`subject.token`), when declared. This already works today and keeps precedence.
2. **Workflow input** under `subject-token.input-key` (default `subjectToken`).
3. **Inbound token captured at start** (`SecurityIdentity`), when `subject-token.security-identity.enabled=true` (default `true`), from the source named by `subject-token.security-identity.attribute`.

Each `subject-token.*` value is resolved for the running task through the `client.<key>` cascade (task → workflow → named policy), then the global `quarkus.flow.oidc.subject-token.*` (§5).

It only reads. It never authenticates the caller, and a missing token never throws.

The policy's `subject.token` is resolved whatever the grant. Review found it was read only for token exchange, inside the grant parameters: a propagating `client_credentials` or `password` policy that declared one forwarded the input or caller token instead (confirmed with a unit test, 2026-12-09). `OidcAuthProviderFactory` now builds a resolver for the declared subject on its own, and the provider uses it for propagation and exchange. The grant parameters keep only what goes to the token endpoint (subject token type, actor, username and password), so a declared subject is never sent with a `client_credentials` or `password` request.

| Option | Pros | Cons |
|---|---|---|
| **A resolver for the declared subject, apart from the grant parameters (chosen)** | Keeps the documented order for every grant; the subject can't leak into other grant requests; the expression is evaluated once | Adds a constructor parameter to the internal `OidcClientAuthProvider` |
| Resolve the subject into the grant parameters for every grant and strip it before negotiating | Smaller diff | Easy to leak `subject_token` later; mixes what is forwarded with what is sent to the token endpoint |
| Support it for token exchange only, warn at startup otherwise | No behaviour change | Contradicts the documented order; the wrong token is still forwarded to whoever misses the warning |

#### 2.1 Capturing the inbound token

The token has to be read while the instance is still on the caller's thread, because tasks run later on other threads. The candidates:

| Option | How | Pros | Cons |
|---|---|---|---|
| **A. Highest-priority `WorkflowExecutionCompletableListener` on the PENDING→RUNNING status change** (recommended) | `LifecycleEventsUtils.publishEvent` chains listener groups with `thenCompose` starting from a completed future, so the first group runs synchronously on the thread that called `start()` | Stays inside `oidc/`; no core change; works for `Flow.startInstance`, runner, messaging, scheduler | Relies on SDK ordering behaviour. The identity integration tests fail if an SDK upgrade changes it |
| B. `onWorkflowStarted` listener | Same SPI, later event | Simplest code | Runs after the status-change listeners. With persistence on, that is often a completion thread, so `SecurityIdentity` is gone |
| C. New core SPI around `Flow.instance(...)` | Core hook called before `start()` | Explicit contract | Touches core; misses instances created through `WorkflowDefinition.instance(...)` directly |
| D. Lazy capture in `content(...)` | Read `SecurityIdentity` on first HTTP task | No lifecycle code | Fails exactly in the case it targets (sdk-java#1481) |

Spike result (2026-12-02, `ListenerStartThreadSpikeTest`): a listener with priority below 1000 sees both the PENDING→RUNNING status change and `onWorkflowStarted` on the thread that called `start()`, even with an asynchronous listener at 1000 (the SDK's `WorkflowPersistenceListener` uses the default 1000). A listener at 2000 gets `onWorkflowStarted` on the async listener's thread. `Flow.startInstance(...)` calls `start()` eagerly, so that is the caller's thread. The capture listener therefore uses priority `0` and the PENDING→RUNNING status change, which the persistence listener doesn't handle.

Why not `onWorkflowStarted`: the SDK publishes it only after every listener has handled the status change. One listener that handles the status change asynchronously, at any priority (an application `WorkflowExecutionCompletableListener` bean is enough, since Quarkus Flow registers them all), moves `onWorkflowStarted` off the caller's thread for every listener, priority 0 included. Today no listener in the SDK or Quarkus Flow does that, so `onWorkflowStarted` would work, but silently stop capturing the day one does. The status change only breaks if an asynchronous listener runs at a priority below 0. Shown by `ListenerStartThreadSpikeTest.an_async_status_listener_moves_on_workflow_started_off_the_starting_thread_for_everyone` (removed after recording the result, see step 0). The cost is filtering on PENDING→RUNNING, which also keeps a resume (SUSPENDED→RUNNING) by another caller from replacing the token.

The listener resolves `SecurityIdentity` through `CurrentIdentityAssociation` / Arc (the bean may be absent when no security extension is present), takes the raw tokens from every source a task could ask for (§2.4), and stores them in the instance metadata wrapped in `CapturedSubjectToken`, a holder class annotated with `@MetaTransient` (fact 3). The holder's `toString()` masks the value, since metadata can end up in logs.

| Option | Pros | Cons |
|---|---|---|
| **A. `@MetaTransient` holder in instance metadata** (recommended) | Lives and dies with the instance, so nothing leaks if a terminal event is missed; same pattern as the OpenTelemetry module; no extra map | Any future code that reads the raw `metadata()` (not the durable view) sees the token. A unit test pins that the persistence filter drops it |
| B. Separate `Map<instanceId, String>` bean | Token never touches instance state | Must be cleaned on every terminal path; an instance that disappears without an event (eviction, crash in a listener) leaks an entry |

#### 2.2 Does the listener see the `SecurityIdentity`?

Spike result (2026-12-02, `oidc/integration-tests`, profiles `spike-security-identity` (`quarkus-oidc`) and `spike-security-identity-jwt` (`quarkus-smallrye-jwt`), same tests `IdentityCaptureSpikeTest` and `IdentityCaptureLazyAuthSpikeTest`). A priority-0 listener on PENDING→RUNNING, with each mechanism verifying a real bearer token, saw the same results for both:

| Caller of `start()` | Thread | Proactive auth (default) | `quarkus.http.auth.proactive=false` |
|---|---|---|---|
| REST method, non-reactive return type | worker | `getIdentity()` and `getDeferredIdentity()`: identity + `TokenCredential` | Same |
| REST method returning `Uni` | event loop | Both: identity + `TokenCredential` | `getIdentity()` throws `BlockingOperationNotAllowedException`; `getDeferredIdentity()` works |
| User code that starts the instance on another thread (`supplyAsync`) | common pool | `ContextNotActiveException` (no request context) | Same |

Decisions:

- The listener always uses `getDeferredIdentity()` and returns its future. It completes at once when the identity is already resolved, and doesn't block the event loop when it isn't. Because the listener has priority 0, later listener groups (persistence included) wait for it.
- A request context that isn't active means "no inbound token", not an error.
- The raw token is read from the identity's `TokenCredential`. It is the shared superclass of `quarkus-oidc`'s `AccessTokenCredential` and `smallrye-jwt`'s `JsonWebTokenCredential` (`MpJwtValidator` adds the request's token as a credential), so **both mechanisms are supported in Phase 1**, each covered by a test profile.
- Other mechanisms (custom `HttpAuthenticationMechanism`s without a `TokenCredential`) are supported through `quarkus.flow.oidc.subject-token.security-identity.attribute`: the application's own `SecurityIdentityAugmentor` puts the raw token in that attribute, and the listener reads it (§2.3). The spike verified that an augmentor's attribute is visible through `getDeferredIdentity()` in every case of the table above.
- Docs: the instance must be started inside the request (`Flow.startInstance(...)`, `instance(...).start()` in the endpoint). Offloading the start to another thread loses the identity; pass `subjectToken` in the input instead.

#### 2.3 Quarkus Security extension points considered

Could a Quarkus Security SPI ([security architecture](https://quarkus.io/guides/security-architecture/)) capture or store the inbound token instead of the listener reading `SecurityIdentity`? Checked against Quarkus 3.40.1.1. The main finding: Quarkus Security is request-scoped by design, so these SPIs can change **where** the token is captured, but none of them keeps it for a workflow instance after the request. The only one that stores tokens, `TokenStateManager`, is bound to a browser session.

| Option | What it would do | Pros | Cons | Verdict |
|---|---|---|---|---|
| **Start listener + `getDeferredIdentity()`** (§2.1, §2.2) | Read the identity's `TokenCredential` (or a configured attribute) when the instance starts | Uses the token Quarkus already authenticated; no extra work per request; verified with `quarkus-oidc` and `smallrye-jwt` | Needs a mechanism that exposes the raw token as a `TokenCredential` or an attribute; only inside the request | **Chosen** |
| Request filter (`@ServerRequestFilter` or Vert.x `@RouteFilter`) | Copy the `Authorization` header into a request-scoped holder; the listener links it to the instance | Works without any security extension, e.g. behind an API gateway that already validated the JWT; independent of the auth mechanism | Forwards a header the application never authenticated, bypassing its own security config (wrong tenant/audience accepted); runs on every request; still request-bound, so no help after a restart | Rejected as the default. Possible later as an opt-in source for gateway setups |
| `SecurityIdentityAugmentor` shipped by Quarkus Flow | After authentication, add a `quarkus.flow.subject-token` attribute with the raw token | One attribute for the listener to read, whatever the mechanism | Re-evaluated with a spike (`TokenAttributeSpikeAugmentor`): with proactive auth it ran on **every** authenticated request (2 of 2), workflow or not. It copies the raw token into an identity attribute on all those requests, where it is more exposed than a credential (applications log and serialize attributes). It normalizes nothing that matters: `TokenCredential` already covers `quarkus-oidc` and `smallrye-jwt`. With lazy auth it ran 0 times when nothing resolved the identity, and the deferred lookup triggers it anyway | Rejected |
| Augmentor written by the application + `subject-token.security-identity.attribute` | The application, if its mechanism has no `TokenCredential`, exposes the token as an attribute; Quarkus Flow only reads the configured attribute | No cost for applications that don't need it; uses the standard Quarkus extension point; the spike verified the attribute reaches the listener in every case | Application code to write; documented as the path for custom mechanisms | **Chosen** as the extension point for other mechanisms |
| `AuthenticationSuccessEvent` observer | Observe the CDI security event and stash the token in request scope | Decoupled from the endpoint | Fired per authentication, not per instance; with lazy auth it may fire after `start()`, so ordering isn't guaranteed; adds nothing over the deferred lookup | Rejected |
| `TokenStateManager` (+ `quarkus-oidc-db-token-state-manager` / `-redis-`) | Quarkus' interface for storing tokens | The only SPI that persists tokens, including refresh tokens | Only for `web-app` (authorization code flow); keyed by the session cookie through `RoutingContext`. A resumed workflow has no request and no cookie, so it can't read the tokens back. Doesn't apply to bearer (`service`) applications | Rejected. Relevant prior art for Phase 2 option B (refresh-token storage) |
| `quarkus-rest-client-oidc-token-propagation` | Quarkus' own propagation, with optional exchange, for MicroProfile REST clients | Mature; same semantics as our propagation | Hooks into MP REST client filters; the SDK's HTTP executor uses a plain JAX-RS client, so it never applies. Request-scoped too | Not applicable. Prior art for config naming and exchange behaviour |
| Custom MicroProfile Context Propagation `ThreadContextProvider` | Carry the identity to SDK threads so `content(...)` could read it lazily | Would remove the need to capture at start | Depends on the SDK running every stage on the managed executor (sdk-java#1481, open); no help after a restart | Rejected while sdk-java#1481 is open |

Consequences to document:
- After a restart, a resumed persisted instance has no captured token. Propagation and exchange then fail with the missing subject token error (§1.1), whose details say so. Phase 2 (encrypted storage) fixes that.
- The `subjectToken` input key is part of the workflow input, so persistence stores it in plaintext like any other input. The docs must say so and point to `SecurityIdentity` sourcing when that matters.

#### 2.4 Which sources are captured

The identity only exists on the thread that starts the instance, and at that point no task has run, so the listener can't know which `attribute` each task will resolve. It captures every source any configuration names:

- the `TokenCredential`, unless `quarkus.flow.oidc.subject-token.security-identity.attribute` is set globally (an override can't unset it, so no task would read the credential);
- each attribute named by the global `attribute` or by any `client.<key>.subject-token.security-identity.attribute`.

Capture runs when the global `enabled` or any `client.<key>` `enabled` is `true`; whether a task uses the captured token is its own resolved `enabled`. `CapturedSubjectToken` holds the credential token and a map of attribute name to token; each task reads only its resolved source, with no fallback to another one.

| Option | Pros | Cons |
|---|---|---|
| **A. Every attribute configured anywhere** (chosen) | Computed once from configuration; no key matching | An instance can hold tokens of attributes only other workflows use (usually one or two attributes in total) |
| B. Only the keys that match the starting workflow | Holds only what the workflow may use | A short workflow key (`name`) and a named policy key look the same; knowing the workflow's policies means walking its definition |
| C. Attribute only at workflow-level keys | One token per instance | `attribute` on a task or policy key would be ignored, which review asked to avoid |

### 3. Token cache

#### 3.1 Abstraction

`TokenCacheRepository` (public SPI) with a `CaffeineTokenCacheRepository` default bean (`@Reserve`), so Phase 2 can plug persistent stores. Tokens live in the `quarkus-cache` Caffeine cache `quarkus-flow-oidc-tokens` (§3.2); coordination per key (the acquisition in progress and the linked instances) lives in a map beside it. Operations:

- `getOrAcquire(key, instanceId, supplier)`: returns the cached token unless it expires within the refresh window. On a miss, the supplier runs **once per key** (single flight: concurrent callers share one `CompletableFuture`). It also links the instance to the key.
- `unlinkInstance(instanceId)`: removes the links and evicts keys that are left with no instance.
- `evictNearingExpiry(window)`: used by the monitor (§4).
- `evict(key)`.

Every change for a key runs inside `ConcurrentHashMap.compute` on that key, so lookups, renewals and evictions of one key don't interleave; the token request runs outside that lock. Links don't live in the cache: when Caffeine expires a token on its own, the instances keep their links and the renewed token is linked to them too.

`TokenCacheKey` = (OIDC client identity, SHA-256 hex of the subject token or empty, audience, sorted scopes). The client identity is the resolved client name, or the `EndpointKey` for clients registered at runtime. `CachedToken` = access token, `expiresAt`, `createdAt`. The subject token is never a field of either.

Expiry comes from `Tokens.getAccessTokenExpiresAt()` (`expires_in`). When the server sends none, the token **is not cached**. Guessing a TTL (or parsing the JWT `exp`) would hide misconfigured servers. A cached token expires in Caffeine at `expiresAt` (per-item expiration, which the extension turns on by default for its cache); the refresh window is checked on every lookup, and the monitor (§4) evicts tokens inside it.

#### 3.2 Cache vs. Quarkus' own token handling

| Option | Pros | Cons |
|---|---|---|
| A. Own `TokenCacheRepository` over a `ConcurrentHashMap` | No dependency; full control of single flight and expiry | Storage, expiry and eviction are custom code to own; not a well-known Quarkus component |
| B. Quarkus `Tokens`/`TokensHelper` per `OidcClient` | Existing code, handles refresh tokens | One token per client: can't key on the subject, so it can't cache exchanged tokens; no instance linking; no SPI |
| **C. `TokenCacheRepository` over the `quarkus-cache` Caffeine cache** (chosen) | Well-known Quarkus component; storage, per-token expiry (`put(key, value, ttl)`) and eviction handled by Caffeine; size and expiry tunable through `quarkus.cache.caffeine."quarkus-flow-oidc-tokens".*`; keeps the Phase 2 SPI | Adds `quarkus-cache`. Its API has no conditional remove and takes the TTL before the value is known, so single flight and linking stay in our map, and tokens are put once obtained. Depends on the Caffeine backend (`CaffeineCache`): with `quarkus.cache.enabled=false` or another backend, tokens are not stored (a warning is logged), though concurrent callers still share one request |

Option A was the first implementation; review asked for a well-known Quarkus cache instead of a plain map, which C provides.

#### 3.3 Instance linking and client-credentials tokens

Phase 1 follows the issue: **every cached token**, exchanged or client credentials, is linked to the instances that used it and evicted when the last one ends.

Known cost: client-credentials tokens don't belong to a user, so short instances that never overlap fetch a new one each time. Concurrent instances still share it. Phase 2 makes this configurable:

| Option (Phase 2) | Behaviour | Trade-off |
|---|---|---|
| Linked (Phase 1 behaviour) | Evicted with the last instance | Fewer tokens in memory; refetch for non-overlapping instances |
| Not linked | Evicted only by expiry/refresh window | Matches Quarkus' `OidcClientRequestFilter`; token lives while the app runs |

The password grant is deprecated (OAuth 2.0 Security BCP) and is never cached.

#### 3.4 Lifecycle

`TokenLifecycleListener` (the listener from §2.1) handles `onWorkflowCompleted`, `onWorkflowFailed` and `onWorkflowCancelled`: it calls `unlinkInstance` and removes the `CapturedSubjectToken` metadata entry, so the token doesn't outlive the run even if the instance object stays referenced. Suspended instances keep both.

Review found that an instance can be linked after it was unlinked. Cancelling (`WorkflowMutableInstance.internalCancel`) sets `CANCELLED`, notifies the listeners and cancels pending futures, but doesn't wait for a task that is running; a branch failing a fork does the same with `onWorkflowFailed`. A task already in `content()` then calls `getOrAcquire` after the unlink, and the instance keeps the token and its two link entries forever. A spike confirmed it: after `unlinkInstance(A)`, a call for `A` and one for `B`, ending `B` evicted nothing (2026-12-09). A second race lost links even without a late call: the instance's side of the link was added outside any lock, so it could go into the set `unlinkInstance` had just removed.

Decision:

- `getOrAcquire` adds both sides of a link inside the key's `compute`, the instance side inside `instanceLinks.compute`. `unlinkInstance` either finds the key or runs before the link exists. Lock order is always key, then instance; `unlinkInstance` never holds both.
- After each cached call, the provider reads the instance status. If it is `COMPLETED`, `FAULTED` or `CANCELLED`, it calls `unlinkInstance` again. The SDK sets the final status before it notifies listeners (`status(...)`, then `publishEvent(...)`, for the three outcomes), so a call that links after the listener's unlink always sees the final status. In the normal case this second unlink finds nothing.

| Option | Pros | Cons |
|---|---|---|
| **Atomic link and a status check in the provider (chosen)** | Covers both races; no extra state or timeout; the `TokenCacheRepository` SPI doesn't change | Relies on the SDK setting the status before notifying listeners |
| Tombstones for unlinked instances in the repository | Self-contained, independent of the SDK | The tombstone lifetime is arbitrary (too short leaks, too long costs memory); every SPI implementation must repeat it |
| Pass an "instance ended" check to `getOrAcquire` | Atomic where the link is made | Changes the public SPI |
| Atomic link only | Smallest change | Misses the late call, which is the common case in the spike |

Review also found that a token could outlive its last instance when that instance was unlinked during the acquisition. `unlinkInstance` kept a key whose acquisition was pending, so its callers could still find it; when the acquisition completed, it stored the token and dropped the now idle key, leaving a token with no link. It stayed until its time to live, or forever for a renewable token whose refresh token has no known expiry; the token being renewed stayed too. Confirmed with a unit test (2026-12-09).

Decision: when its last instance is unlinked, the key and its stored token go even if an acquisition is pending. The callers waiting on it hold its future and still get the token. When it completes, the acquisition finds no key, or a newer acquisition, and stores nothing (the existing `state.pending != created` check). Keys acquired only without an instance id have no instances and are not affected.

| Option | Pros | Cons |
|---|---|---|
| **Drop the key on the last unlink, even while pending (chosen)** | One condition; reuses the completion check; also drops the token being renewed | An instance that starts in that short window doesn't join the acquisition in flight and requests a second token |
| Mark the key orphaned and keep the pending acquisition; store on completion only if an instance joined | Keeps the single flight for that window | More state and branches in `KeyState` for a rare case |
| Leave it to the time to live | No change | A renewable token without a known refresh expiry never leaves |

### 4. Proactive refresh

Correctness doesn't depend on the monitor. `getOrAcquire` already treats a token that expires within the window as a miss, so the next task gets a new one. The monitor removes those entries in the background so expired tokens don't stay in memory, and an exchanged token isn't kept past its life when the instance is idle.

Re-exchange without a task is out of scope: it needs the subject token, which is never stored (Phase 2, Open Question 1 of the 2026-06-03 ADR).

| Option for the timer | Pros | Cons |
|---|---|---|
| **A. `Vertx.setPeriodic`** (recommended) | Vert.x is already there through `quarkus-oidc-client`; cancelled on shutdown | Callback must not block (eviction is in-memory, so fine) |
| B. `quarkus-scheduler` `@Scheduled` | Declarative | New dependency for one timer |
| C. Own `ScheduledExecutorService` | No framework coupling | Thread lifecycle to manage by hand |

The monitor only starts when the cache is enabled and the rate is positive. A renewable token (§4.1) is evicted when its refresh token nears expiry, not its access token.

#### 4.1 A task that runs after the subject token expired

"The next task gets a new token" holds for client credentials only. When an instance waits (a `listen`, a `wait`, a slow task) longer than the caller's access token lives (usually 5 to 15 minutes), the next task can't act for the caller, even without a restart:

| Case | Next task | Result |
|---|---|---|
| Client credentials | Requests a new token with the client's credentials | Works |
| Token exchange | The exchanged token expired; exchanging again needs the captured subject token, which expired too | The authorization server rejects it |
| Propagation | Forwards the captured token as is | The downstream service rejects it (401) |

Spike (2026-12-09, Keycloak 26.4.7, Standard Token Exchange V2, access tokens of 60s; scripts outside the repository):

| # | Scenario | Result |
|---|---|---|
| 1 | Exchange, nothing else requested | Access token only, no refresh token (`refresh_expires_in: 0`) |
| 2 | `requested_token_type=urn:ietf:params:oauth:token-type:refresh_token`, client not configured | `invalid_request`, `requested_token_type unsupported` |
| 3 | Same, with the requesting client's `standard.token.exchange.enableRefreshRequestedTokenType=SAME_SESSION` | Access token and refresh token; the refresh token lives as long as the caller's session (idle 30 min by default) |
| 4 | After the caller's token expired: exchange it again | `invalid_request`, `Invalid token` |
| 5 | After the caller's token expired: refresh grant with the exchanged refresh token | New access token, same user and session |
| 6 | Caller's session ended (logout), then refresh | `invalid_grant`, `Session not active` |
| 7 | Exchange with `scope=offline_access` | `Scope offline_access not allowed for token exchange` |

Decision: **A1 + C**.

- **A1, renew the exchanged token with a refresh token (opt-in).** With `client.<key>.token-exchange.refresh-token.enabled`, the exchange sends `requested_token_type=...:refresh_token` and the cache keeps the refresh token with the exchanged token (`CachedToken.refreshToken`, masked in `toString`). The entry stays in the cache until the refresh token expires (`refresh_expires_in`, otherwise the refresh token's `exp` when it is a JWT, otherwise until its instances end). When the exchanged token enters the refresh window, `getOrAcquire` hands it to the acquirer, which calls `OidcClient.refreshTokens(...)`; if that fails (session ended), it exchanges the subject token again. The parameter is only sent with the cache on, since the refresh token lives there. It is opt-in because an authorization server that doesn't allow it rejects the exchange (scenario 2).
- **C, a clear error for an expired subject token.** Before propagating, and before an exchange (after the renewal is tried), a subject token that is a JWT past its `exp` fails the task with the spec's authentication error, titled `Subject token expired for token propagation` / `... token exchange`, instead of a rejection downstream or by the token endpoint. The signature isn't checked and opaque tokens are sent as before.

| Option | Covers | Pros | Cons |
|---|---|---|---|
| **A1. Refresh token from the exchange, renewed on demand** (chosen) | Exchange | What Kogito does; one parameter and the refresh grant `OidcClient` already has | Needs the authorization server to allow it (Keycloak: `SAME_SESSION`); bound to the caller's session, so a wait longer than its idle timeout, or a logout, still fails; lost on restart |
| A2. A1 plus a background refresh by the monitor | Exchange | Could keep the session alive during a long wait, if a refresh counts as session activity (not verified) | Requests tokens nobody may use; bound by the session's maximum lifespan anyway |
| B. Exchange for a refresh token at instance start | Exchange, and propagation if it sent a derived token | Works even when the first exchange happens late | One more request per instance; propagation would no longer forward the caller's own token |
| C. Clear error for an expired subject token (chosen, with A1) | Diagnosis | Tells the user what happened | Doesn't keep the call working |
| D. Suspend until a new token arrives | All | Works for any wait | Needs interaction; fits only some flows |

Propagation has no fix in Phase 1: it forwards the caller's own token, which can't be renewed without the caller's refresh token. Workflows that wait should use token exchange with A1. Waits longer than the caller's session, and restarts, stay in the Phase 2 direction below.

### 5. Configuration

New keys under `quarkus.flow.oidc`, final names to be settled in the PR:

| Key | Default | Purpose |
|---|---|---|
| `client.<key>.token-propagation.enabled` | (unset, means `false`) | Forward the subject token as is. Uses the existing cascade (task → workflow → named policy); an entry that doesn't set it falls through to a less specific key |
| `subject-token.input-key` and `client.<key>.subject-token.input-key` | `subjectToken` | Workflow input field holding the subject token |
| `subject-token.security-identity.enabled` and `client.<key>.subject-token.security-identity.enabled` | `true` | Use the inbound token captured at instance start. Captured when any of them is `true` (§2.4) |
| `subject-token.security-identity.attribute` and `client.<key>.subject-token.security-identity.attribute` | (unset) | Identity attribute holding the raw token, for mechanisms without a `TokenCredential`. Unset means read the `TokenCredential`; once set at a less specific level, a key can't go back to it |
| `client.<key>.token-exchange.refresh-token.enabled` | (unset, means `false`) | Ask the exchange for a refresh token and renew the exchanged token with it once it expires (§4.1). Needs the token cache and the authorization server's consent |
| `token-cache.enabled` | `true` | Cache exchanged and client-credentials tokens |
| `token-cache.refresh-window` | `30s` | Tokens expiring within this window count as expired |
| `token-cache.monitor-interval` | `60s` | Rate of the background eviction |

`token-propagation.enabled` and `subject-token.*` go into the existing `ClientOverrideConfig` and are resolved by `OidcConfigResolver` like `name` and the timeouts, so there is one cascade to learn. `ClientConfigCascade` is reused unchanged. The `client.<key>` values are optional: an entry that doesn't set one falls through to a less specific key, then to the global `subject-token.*` value. The global keys stay as defaults; review asked for the per-key form since workflows in one application can differ (for example, the input field holding the token).

### 6. Metrics

Basic metrics are in Phase 1. They follow `MicrometerExecutionListener` in core: `MicrometerFlowOidcMetrics` is registered by `FlowOidcProcessor` only when the Micrometer metrics capability is present. Names use the same prefix (`FlowMetricsConfig.prefix()`, default `quarkus.flow`) and the `.total` suffix core uses for counters.

`quarkus.flow.metrics.enabled=false` turns them off, as it does the core metrics. Review found they were still published: nothing read the flag. Like the core listener, `MicrometerFlowOidcMetrics` carries `@LookupUnlessProperty(name = "quarkus.flow.metrics.enabled", stringValue = "false", lookupIfMissing = true)`. That condition only applies to lookups through `Instance`, so the beans that record (`FlowOidcAuthCustomizer`, `TokenCacheMonitor`, `TokenCacheLifecycleListener`) inject `Instance<FlowOidcMetrics>` and call `FlowOidcMetrics.select`, which falls back to `NoopFlowOidcMetrics.INSTANCE` (the interface methods are no-op defaults). `NoopFlowOidcMetrics` is no longer a `@DefaultBean`: ArC drops a default bean at build time when the Micrometer bean exists, so with metrics disabled the lookup finds nothing (verified 2026-12-09 with a `QuarkusExtensionTest`: with the flag off, `Instance<FlowOidcMetrics>` was not resolvable). A hidden bean is never created, so its gauge is never registered.

| Option | Pros | Cons |
|---|---|---|
| **`@LookupUnlessProperty` and `Instance` lookups, as in core (chosen)** | Same mechanism as the core metrics listener; a disabled bean is never created | Three injection points change to `Instance`; needs an explicit fallback, since the default bean is dropped |
| Check `enabled()` inside `MicrometerFlowOidcMetrics` (as `FaultToleranceProvider` does) | Local change, easy to test | The bean is still created and checks the flag on every call |
| A producer method choosing the no-op or Micrometer metrics | One decision point | Changes how the beans are wired (default bean, processor registration) |

| Meter | Type | Tags | Recorded by |
|---|---|---|---|
| `<prefix>.oidc.token.requests.total` | counter | `grant`, `outcome` (`success`/`failure`) | provider, per token request |
| `<prefix>.oidc.token.cache.lookups.total` | counter | `result` (`hit`/`miss`) | provider, so it holds for any `TokenCacheRepository`; joining an acquisition in progress counts as a hit |
| `<prefix>.oidc.token.evictions.total` | counter | `reason` (`orphan`/`near-expiry`) | lifecycle listener and monitor; `unlinkInstance` returns the evicted count for this |
| `<prefix>.oidc.token.cache.size` | gauge | none | `TokenCacheRepository.size()` |
| `<prefix>.oidc.token.propagations.total` | counter | `outcome` (`forwarded`/`missing`) | provider |

Tags never carry the client secret, a token or a subject hash. The OIDC client name isn't a tag either: clients registered at runtime would give unbounded cardinality. Detailed metrics (per client, latency) stay in Phase 2.

### 7. Errors and logging

- No subject token where one is needed: the call fails with `errors/authentication` (401) before anything is sent (§1.1), with a `DEBUG` log of the same details. Workflow setup never fails.
- Exchange or client-credentials failure: the task fails with the OIDC error, and the workflow's retry policy applies. No hidden retry in the provider (the 2026-06-03 ADR proposed one; it would double the load on a failing token endpoint).
- Tokens and their hashes are never logged.

## Consequences

### Positive

- One token request per (client, user, audience) instead of one per HTTP call.
- Propagation and exchange work without changing the workflow definition: the subject comes from input or `SecurityIdentity`.
- Phase 2 gets a cache SPI and a single place where instances are linked to tokens.

### Negative

- Inbound-token capture depends on how the SDK orders listeners (the identity integration tests fail if it changes).
- Captured tokens are lost on restart; persisted instances that resume run without them until Phase 2.
- A task that runs after the caller's token expired can't act for the caller, unless it uses token exchange with a refresh token (§4.1), and then only while the caller's session lasts. Propagation can't be renewed.
- Propagation still needs an OAuth2/OIDC policy on the task. Tasks without a policy can't use it.
- With the core HTTP retry and circuit breaker on, a missing subject token is retried and can open the circuit breaker for every instance of the task, until [#1213](https://github.com/quarkiverse/quarkus-flow/issues/1213) is fixed.

## Alternatives considered

- **`HttpRequestDecorator` + `AuthenticationRegistry`** (2026-06-03 ADR §1-§3): reached tasks without a policy, but caused a second token request and blocking on the event loop (Phase 0, Q1/Q5). Superseded.
- **Store the subject token encrypted so the monitor can re-exchange**: deferred to Phase 2. Phase 1 stores no subject token outside memory.
- **Keep the captured token in instance metadata as a plain `String`**: the persistence stores would write it in plaintext (fact 3). The `@MetaTransient` holder of §2.1 avoids that.

## Comparison with Kogito / SonataFlow

Source: `kogito-runtimes` `quarkus/addons/token-exchange` (`OpenApiCustomCredentialProvider`, `TokenEvictionHandler`, `TokenPolicyManager`, `CacheUtils`), `quarkus/addons/openapi` (`OpenApiWorkItemHandler`), the JDBC token persistence extension, and `quarkus-openapi-generator` (`AbstractAuthProvider`).

| Aspect | Kogito / SonataFlow | This ADR |
|---|---|---|
| Hook | `quarkus-openapi-generator` `CredentialsProvider` (`@Alternative`). Only OpenAPI function calls | SDK `AuthProviderFactory`. Any HTTP/OpenAPI call with an OAuth2/OIDC policy |
| Where the subject token comes from | The process instance keeps the **headers of the request that started it** (`ProcessInstance.getHeaders()`). `OpenApiWorkItemHandler` copies them onto every outgoing request, and the provider reads `Authorization` (or the configured `header-name`) back from there | DSL expression → input key → `SecurityIdentity` captured at start, kept in memory |
| After a restart | Only with `kogito.persistence.headers.enabled=true` (default `false`). The headers, raw `Authorization` included, are then stored in plaintext in the instance protobuf. The token has usually expired by then anyway | Lost (Phase 2) |
| Propagation | `quarkus.openapi-generator.<spec>.auth.<scheme>.token-propagation=true` | `quarkus.flow.oidc.client.<key>.token-propagation.enabled=true` |
| Cache key | `processInstanceId:authName`. One token per instance and auth; never shared between instances | (client, SHA-256 of subject, audience, scopes), linked to instances. Shared across instances of the same user |
| Cache implementation | Caffeine, per-entry expiry = `expiresAt - proactive-refresh-seconds` | `quarkus-cache` Caffeine, per-entry expiry = `expiresAt`; refresh window checked on lookup; single flight and links in a map beside it |
| Proactive refresh | When the entry expires, a background pool (10 threads) uses the **refresh token** returned by the exchange and stores the new tokens | Evicts; the next task gets a new token. With `token-exchange.refresh-token.enabled`, an expired exchanged token is renewed with its refresh token when a task needs it, not in the background (§4.1) |
| Persistence | `TokenCacheRepository` SPI. The default in-memory one is a no-op. The JDBC extension stores the access and refresh tokens **in plaintext**, keyed by (instance, auth) | Phase 2 |
| Cleanup when the instance ends | None. Entries leave on expiry; JDBC rows stay until a read finds them expired | Unlinked on completed/failed/cancelled, orphans evicted |
| Missing subject token | `ConfigurationException`, the call fails | The call fails with the spec's authentication error, with the cause in its details (§1.1) |
| Exchange fails | Logs the error and **returns the original subject token**, which is then sent downstream | The task fails; the workflow's retry policy applies |
| Blocking | `getTokens(...).await().indefinitely()`, no timeout | Asynchronous, with the resolved connection timeout |
| Configuration | `sonataflow.security.auth.<authName>.token-exchange.enabled`, `.proactive-refresh-seconds` (default 300). `monitor-rate-seconds` is read by nothing | §5 |

What we take from it, and what we don't:

- **Taken in Phase 1 (§4.1), on demand:** using the refresh token from the exchange response, the only way Kogito keeps a user token alive without the subject token. The background refresh is not taken (option A2 of §4.1).
- **Don't take:** falling back to the subject token when the exchange fails. The user's token would leak to a service that was meant to receive an exchanged one.
- **Don't take:** persisting raw request headers to recover the subject token. It stores bearer tokens in plaintext and usually doesn't work, because they have expired.
- **Trade-off we accept:** Kogito's per-instance key is simpler and never shares a token between instances, at the cost of one exchange per instance. We share per subject, which is why linking and orphan eviction are needed.

## Phase 2 direction: subject token after a restart or for event-started instances (not decided)

Phase 1 keeps the captured subject token in memory only. After a restart, a resumed instance has none, unless it came in the input (persisted with the instance). Storing the subject token isn't enough by itself: access tokens usually live 5 to 15 minutes, so after a long pause the stored token has expired and the IdP rejects the exchange.

| Option | How | Survives a long restart? | Cost |
|---|---|---|---|
| A. Store the subject token encrypted in instance metadata | Encrypt with a key from config/Vault, remove on termination | Only while the token is still valid | Simple, but fails for the long-running workflows it targets |
| B. Exchange early for a refresh token (offline) and store it encrypted | At start, RFC 8693 exchange with `requested_token_type=refresh_token`. Later tasks, including after a restart, use the refresh grant | Yes, while the offline session is valid (IdP policy, days or weeks) | IdP support (Keycloak has it); user consent for `offline_access`; a long-lived secret in the store, so encryption and revocation on termination are required |
| C. Don't act for the user after a restart | Fall back to client credentials (service identity), or fail | Yes, without the user's identity | Changes authorization semantics downstream |
| D. Ask the caller for a new token | The instance suspends until an event/request brings a new token | Yes | Needs interaction; only fits some flows |

Events are two different cases:

- **An instance waiting on `listen` and resumed by an event** is the same instance. Without a restart, its captured token is still in memory, but it may have expired: token exchange with a refresh token renews the exchanged token, otherwise the task fails with a clear error (§4.1). With a restart, the table above applies.
- **An instance started by an event** (Kafka, CloudEvent, `schedule.on`) has no user and no `SecurityIdentity`. Either the event carries the token (a Kafka header or a CloudEvent extension, mapped to the `subjectToken` input) or the call uses client credentials. Whether an event producer may act for a user is a security decision to make explicitly, not a default.

### Pluggable encryption of stored tokens (not decided)

Options A and B above, and any persistent `TokenCacheRepository`, put tokens outside the JVM. Proposal: let the application provide how tokens are encrypted and where the key comes from, instead of fixing one scheme.

- **Token encryption SPI** (e.g. `TokenCipher`: encrypt/decrypt a token for storage), with a default AES-GCM implementation.
- **Key source SPI** (e.g. `TokenKeyProvider`), with a default reading a key from configuration. Applications can plug Vault, a KMS or a Quarkus `CredentialsProvider`, and rotate keys (each stored value records the key id it was encrypted with).
- **Cache key hashing**: Phase 1 uses plain SHA-256 of the subject token. Access tokens are high-entropy, so this is enough in memory; a persistent store could switch to an HMAC with a secret from the same key source, so a leaked store can't be matched against known tokens.

Phase 1 needs none of this: tokens never leave memory, and the subject token is only hashed.

## Implementation plan

Each step ends with green tests and is a checkpoint.

0. **Spikes (tests only)**. The spike tests were removed on 2026-12-03, once their results were recorded in this ADR: the integration tests cover the behaviour the product relies on.
   - ~~What the SDK sends when `content(...)` returns `null`/empty.~~ Done: always sends the header (§1.1). Issue opened: [sdk-java#1898](https://github.com/open-workflow-specification/sdk-java/issues/1898); PR pending.
   - ~~That the first listener group runs on the thread calling `start()`.~~ Done: true for priority < 1000 (§2.1). The integration tests in step 6 confirm it with a real persistence module and `SecurityIdentity`.
   - ~~Whether the start listener sees the caller's `SecurityIdentity`.~~ Done (§2.2): yes inside the request, through `getDeferredIdentity()`; no when the start is offloaded to another thread. Same result with `quarkus-oidc` and `smallrye-jwt`, both read through `TokenCredential`.
   - ~~Whether Quarkus Flow should ship a `SecurityIdentityAugmentor`.~~ Done (§2.3): no. It ran on every authenticated request; an application augmentor plus the `attribute` property covers custom mechanisms.
   - ~~Whether a token-exchange policy without `subject` passes SDK validation.~~ Done (`TokenExchangeWithoutSubjectSpikeTest`): the workflow is accepted, and today the extension calls `OidcClient.getTokens()` with no `subject_token`. A real IdP rejects that request, so the task fails. Step 4 must skip the exchange when no subject resolves (§1).
1. **Configuration**: add `token-propagation`, `subject-token.*`, `token-cache.*` to `FlowOidcConfig`; `OidcConfigResolver.resolveTokenPropagation(...)`. Unit tests for the cascade. Done 2026-12-02: `token-propagation` is a group with `Optional<Boolean> enabled()`, which leaves room for more propagation options later. `enabled` has no default, so an entry that doesn't set it (e.g. a task entry with only `name`) falls through to a less specific key. Revised 2026-12-09 after review: `subject-token.*` is also under `client.<key>` (`SubjectTokenOverrideConfig`, all values optional), resolved by `OidcConfigResolver.resolveSubjectInputKey`, `resolveSecurityIdentityEnabled` and `resolveSecurityIdentityAttribute`.
2. **Token cache**: `TokenCacheKey`, `CachedToken`, `TokenCacheRepository`, `InMemoryTokenCacheRepository`. Unit tests: concurrent `getOrAcquire` (single flight), linking, orphan eviction, near-expiry miss, no-expiry not cached, key hashing. Done 2026-12-02 in `io.quarkiverse.flow.oidc.cache`. The acquirer runs outside the map's lock; a renewed token keeps the links of the one it replaces. Revised 2026-12-09 after review: renamed `CaffeineTokenCacheRepository` and moved token storage to the `quarkus-cache` Caffeine cache (§3.2, option C). `FlowOidcProcessor` registers the cache name (`AdditionalCacheNameBuildItem`) and defaults its `per-item-expiration` to `true`. Links now survive a token Caffeine expires on its own. Known limit: if an instance is unlinked while its token is still being acquired, the token is cached with no links and leaves only when it expires or enters the refresh window (background monitor or the next lookup).
3. **Subject token**: `CapturedSubjectToken` (`@MetaTransient`), `SubjectTokenResolver`, capture listener. Unit tests for the resolution order, the missing-token case, and that `PersistenceMetaUtils.durableMetadata` drops the holder. Done 2026-12-02 in `io.quarkiverse.flow.oidc.subject` (`SubjectTokenCaptureListener` also drops the holder on completed/failed/cancelled). Revised 2026-12-09: the listener captures every configured source (§2.4) into one `CapturedSubjectToken`, and `SubjectTokenResolver` takes the task and policy to resolve its settings. `oidc/runtime` now depends on `openworkflow-persistence-api` for `@MetaTransient`, like `opentelemetry/runtime`. The listener needs the container (request context, identity), so it is covered by the step 6 integration tests rather than unit tests.
4. **Provider wiring**: decision flow of §1 in `OidcClientAuthProvider`; pass the cache and resolver in through `FlowOidcAuthCustomizer`/`OidcAuthProviderFactory`. Done 2026-12-02. The grant comes from the resolved `EndpointKey` (default client credentials). The cache key's client identity is the named client, or authority + token path + client id for a client built from the policy, never the secret. A subject from input or identity gets `subject_token_type=urn:ietf:params:oauth:token-type:access_token` unless the policy declares a type. The new beans are registered in `FlowOidcProcessor` (the runtime jar isn't indexed).
5. **Lifecycle + monitor**: unlink on terminal events; `Vertx.setPeriodic` monitor. Done 2026-12-02: `TokenCacheLifecycleListener` is a separate, synchronous `WorkflowExecutionListener` (unlinking is in memory and the SPI is synchronous), so it runs even when identity capture is off. `TokenCacheMonitor` starts on `StartupEvent`, runs each eviction through `executeBlocking` (a persistent repository may block) and cancels its timer on `ShutdownEvent`.
5a. **Renewal after the subject token expired** (§4.1). Done 2026-12-09 after review: `token-exchange.refresh-token.enabled` (`OidcConfigResolver.resolveExchangeRefreshToken`), `CachedToken.refreshToken`/`refreshExpiresAt`, `TokenCacheRepository.getOrAcquire` hands the replaced token to the acquirer, `OidcClientAuthProvider` renews with `OidcClient.refreshTokens` before exchanging again, and `SubjectTokenExpiry` reads a JWT's `exp` for the expired-subject error. Covered by unit tests and `RenewableExchangeTest` (WireMock).
5b. **Metrics** (§6), with unit tests against a `SimpleMeterRegistry`. Done 2026-12-02. The Micrometer path is only covered by unit tests; the step 6 integration tests run without Micrometer (no-op path).
6. **Integration tests** (`oidc/integration-tests`, WireMock OIDC and downstream, no fixed ports):
   - propagation from input and from `SecurityIdentity`, with `quarkus-oidc` and with `smallrye-jwt` (one test profile per mechanism, as in the spike), and from an application-provided attribute;
   - exchange without a DSL subject, reused from cache;
   - same subject across two instances shares one exchange, different subjects don't;
   - client credentials: N calls, one token request;
   - orphan eviction on completion, failure and cancellation;
   - missing subject: authentication error, nothing sent, workflow setup succeeds;
   - near-expiry token evicted by the monitor and fetched again.

   Done 2026-12-02. CI doesn't activate Maven profiles, so the `SecurityIdentity` tests live in two modules instead:
   `oidc/test-common` holds the workflows, endpoints and abstract `*TestBase` tests, and
   `oidc/integration-tests-quarkus-oidc` and `oidc/integration-tests-smallrye-jwt` run them through empty `@QuarkusTest`
   subclasses, each with its own mechanism (a test class that lives in the shared jar would make it the application
   root and index its flows twice); a per-run RSA key pair replaces an OIDC server. Covered there: propagation from
   blocking and reactive endpoints, exchange with the caller's token, lazy authentication, the configured attribute, and
   the sad paths (anonymous request, start offloaded to another thread, invalid token rejected by the application).
   `oidc/integration-tests` covers input-sourced propagation/exchange, cache sharing and isolation, orphan eviction on
   completion, client credentials, the monitor, and the sad paths (missing subject, exchange rejected by the IdP and not
   cached, token without `expires_in`). Eviction on failure/cancellation is covered by unit tests only. The tests turn
   off the core HTTP retry and circuit breaker: with them on, a missing subject token is retried three times and
   counts towards opening the circuit breaker ([#1213](https://github.com/quarkiverse/quarkus-flow/issues/1213)).
   Updated 2026-12-03 for §1.1: the sad paths check the error's title and details, and that the service got no
   request. Propagation through an OpenAPI call is covered too.
7. **Docs**: extend `docs/modules/ROOT/pages/oauth2-oidc-authentication.adoc` (propagation, subject-token sources, cache and lifecycle, refresh, new keys, the plaintext-input caveat). ~~Mark the superseded sections in the 2026-06-03 ADR.~~ Done 2026-12-02. Docs done 2026-12-02: sections 11 (token propagation) and 12 (subject token sources), "Take the subject token from the caller" under section 6, and "Token caching" (with metrics) under "Client caching and lifecycle"; the statements that tokens are never cached were removed. The configuration includes were regenerated by the build.

## Resolved questions

1. Client-credentials tokens are linked to instances in Phase 1, as the issue says. Making it configurable is Phase 2 (§3.3).
2. The password grant is deprecated and is not cached.
3. Basic metrics are in Phase 1 (§6).
4. A missing subject token fails the task with the spec's authentication error (§1.1, option C). The SDK won't skip the header for empty content ([sdk-java#1898](https://github.com/open-workflow-specification/sdk-java/issues/1898)), so "no header" is not available.
