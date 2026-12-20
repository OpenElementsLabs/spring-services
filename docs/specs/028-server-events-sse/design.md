# Design: Server events transport (SSE)

## Summary

A new optional module `spring-services-server-events` gives an application one channel from server to
browser: Server-Sent Events on `GET /api/events`, with a polling fallback on `GET /api/events/poll`
carrying exactly the same events. Events are **signals, not state** — `{"type":"recording.updated","id":"42"}`
— and the client refetches over the application's own REST API. Fan-out goes through a replaceable
`EventBus` SPI that ships **in-memory only** (single instance); addressing is per JWT `sub` plus
broadcast. Presence, the Postgres/Redis implementations and the whole browser side are deliberately
**not** in this spec.

## GitHub Issue

[#70 — Server → Client Messaging in the Open Elements Base](https://github.com/OpenElementsLabs/spring-services/issues/70)

Issue #70 spans two repositories and three phases. This spec implements **phase 1 (Core), backend
half only** — issue sections 3, 4 (minus the lease endpoints), 7 and 11. See
[Deferred work](#deferred-work) for everything that was split out and why.

## Goals

- One **SSE endpoint** per authenticated user that survives corporate proxies: heartbeats, an
  explicit `retry`, a connect-time `oe:config` event, and a replay window on reconnect.
- A **polling fallback** that carries the same events for clients that cannot hold a stream, so the
  feature degrades rather than disappears.
- A **publisher API** an application calls from its services —
  `ServerEventPublisher.publish(sub, type, id)` — with no knowledge of transports or connections.
- An **`EventBus` SPI** so an application running more than one instance can replace the fan-out
  without touching the transport, plus an in-memory implementation that is honest about being
  single-instance.
- Bounded resource use: caps on connections, a bounded per-connection queue, a bounded replay buffer.
- Fit the module conventions of this reactor (opt-in property, own auto-configuration, RFC 9457
  errors, replaceable beans).

## Non-goals

- **Presence** — leases, `PresenceService`, `PresenceStore`, the lease endpoints and the three
  contract test suites (issue §8, §9). Own spec; see [Deferred work](#deferred-work).
- **Postgres / Redis `EventBus` implementations** — documentation-only guide (issue §10). Own spec.
- **Everything in the browser** — `ServerEventsProvider`, `useServerEvent`, Web Locks leader
  election, `BroadcastChannel`, the HTTP/2 warning, the Next.js proxy requirements and the Playwright
  test (issue §4 client hook, §5, §6). A different repository: this one is a Java library with no
  frontend.
- **Conflation** (issue §3) — see [Deviations from the issue](#deviations-from-the-issue).
- **WebSocket** — issue §11 states the cases where SSE is the wrong tool; in those cases the
  application opens its own ingress path. This library does not help with it.
- **Rate limiting** of the polling endpoint, and **authorization of event content** — an event is a
  signal; the authorization that matters happens when the client refetches from the application.
- **Durable delivery.** Events live in memory for a bounded window. A client that is away longer
  than the window is told to resynchronise, not fed history.

## Technical approach

### Module

A new optional module, structured exactly like `spring-services-slack`'s events feature:

```
spring-services-server-events
└── com.openelements.spring.base
    ├── serverevents/                         — ServerEventsAutoConfiguration
    └── services.serverevents/                — the feature itself
        ├── ServerEvent, ServerEventPublisher — the API an application calls
        ├── EventBus, InMemoryEventBus        — the SPI an application replaces
        ├── Cursor, StampedServerEvent        — a client's position, and a numbered event
        ├── ServerEventStream                 — sequencing, replay buffer, connection registry
        ├── ReplayBuffer                      — the bounded ring behind it
        ├── ServerEventConnection             — one client, one bounded queue, one writer
        ├── Frame, FrameWriter                — what goes on the wire, and where
        ├── SseEmitterFrameWriter             — the one class that knows Spring's SSE types
        ├── ServerEventsController            — the two HTTP endpoints
        ├── ServerEventsProperties
        └── ServerEventsProblemType
```

Dependencies: `spring-services-core` only. It already brings `spring-boot-starter-webmvc` and
`spring-boot-starter-security`, so the module adds **no third-party dependency at all** — consistent
with the "no third-party libraries" decision in issue §1.

Registered in the reactor, in `spring-services-all` and in `spring-services-bom`, like every other
module (spec 014).

**Rationale for a module rather than core:** `spring-services-core` ships no HTTP endpoint today —
every controller and route in the reactor lives in an optional module (`slack`, `altcha`, `scim`,
`mcp`). An always-present SSE endpoint would also force the per-connection thread and buffer cost on
every consumer of the library.

### Component overview

```mermaid
flowchart LR
    App["Application service"] -->|publish| Pub[ServerEventPublisher]
    Pub -->|ServerEvent| Bus[EventBus]
    Bus -.->|"subscribe(localDelivery)"| Stream[ServerEventStream]
    Stream -->|"stamp seq, append"| Buf[(Replay buffer)]
    Stream -->|offer| C1[ServerEventConnection]
    Stream -->|offer| C2[ServerEventConnection]
    C1 -->|"text/event-stream"| B1[Browser A]
    C2 -->|"text/event-stream"| B2[Browser B]
    Buf -->|"cursor → events"| Poll[GET /api/events/poll]
    Poll --> B3[Browser C]
```

`EventBus` is the seam between "an event happened somewhere in the cluster" and "deliver it on this
instance". An in-memory bus calls `localDelivery` straight away; a Postgres bus would `NOTIFY` and
call `localDelivery` from its `LISTEN` loop.

### Sequencing and the instance epoch

**Sequence numbers are assigned by the receiving instance, not by the publisher.** When an event
arrives at `ServerEventStream.deliver(...)` — whether it was published here or by another instance —
the stream stamps it with the next value of a local `AtomicLong` and appends it to the local replay
buffer. The SSE `id:` line is then `{epoch}-{seq}`, where `epoch` is a random identifier generated
once when the bean is created.

**Rationale:** this keeps the `EventBus` SPI free of any sequencing contract — an implementor only
has to deliver events, not number them — and it makes `Last-Event-ID` self-validating. A client that
reconnects to a *different* instance (or to the same one after a restart) presents an id with a
foreign epoch; the server cannot replay it, says `oe:reset`, and the client resynchronises. That is
the correct outcome, reached without any coordination.

The cost is that each instance's cursor is meaningful only to itself. For a single-instance
deployment — the only one the shipped `EventBus` supports — that is no cost at all, and for a
multi-instance deployment it degrades to "an extra resync on reconnect", which the notify-then-fetch
pattern already makes cheap.

### Replay buffer

One **global** ring buffer per instance, bounded by both `replay.max-events` (default 100) and
`replay.max-age` (default 5m), holding stamped events for all recipients. A reconnecting or polling
client gets the retained events with `seq > cursor` that are addressed to it (its `sub`) or are
broadcasts.

Cursor validity, with `highWater` = last assigned seq and `lowWater` = (seq of the oldest retained
event − 1), or `highWater` when the buffer is empty:

| Condition | Result |
| --- | --- |
| epoch differs from the current epoch | `oe:reset` |
| `lowWater <= seq <= highWater` | replay the matching retained events |
| anything else (evicted, unparseable, from the future) | `oe:reset` |

**Rationale for one global buffer rather than one per `sub`:** per-`sub` buffers would guarantee each
user the full 5-minute window, at the price of unbounded buffer count, per-user eviction timers and a
second code path for broadcasts. A global ring is a fixed memory budget and serves the polling
endpoint for users who hold no connection at all. The trade-off is real and gets documented: on a
busy instance the effective window is shorter than `max-age`, and the cure is to raise
`replay.max-events`.

### Connections and backpressure

Each SSE connection owns an `ArrayBlockingQueue` of `queue-capacity` (default 100) and one virtual
thread that drains it onto the response. Delivery from the bus never writes to a socket directly, so
a stalled client cannot block the publishing thread.

That one thread also does the two things an earlier draft of this design gave a scheduler: it waits
on the queue for at most the heartbeat interval, so a timeout means "idle, write a comment", and it
re-checks the deadline on every wake-up, so the stream ends when the token does. No scheduler bean
exists. Besides being less machinery, this makes the heartbeat idle-based — suppressed while events
are flowing, which is what a heartbeat is for.

If the queue is full, the connection **clears it, enqueues `oe:reset` and stays open**. The client
refetches everything and carries on — which is exactly what the notify-then-fetch pattern makes
possible, and strictly better than dropping the connection. Logged at `WARN`.

### Endpoint registration and security

Both endpoints live on a `@RestController` that the auto-configuration declares as an explicit
`@Bean` — the ALTCHA pattern, including the `${openelements.server-events.path:…}` placeholder in the
mapping that keeps the path configurable. Nothing is component-scanned, so the controller cannot be
registered into the application context twice.

**Rationale over a `RouterFunction`** (the Slack-events pattern, which this design first chose):
`ServerResponse.sse(...)` offers no way to set response headers, and surviving intermediaries is
this feature's whole point — `Cache-Control: no-cache, no-transform` and `X-Accel-Buffering: no` are
not optional. A controller method receives the `HttpServletResponse` and can set them.

**The module registers no `SecurityFilterChain`.** Unlike `slack` and `altcha`, which open
*anonymous* paths and therefore need their own chain ahead of the default one, these endpoints need
an *authenticated* user — and the default chain in `SecurityConfig` already ends in
`anyRequest().authenticated()`. The path under `/api/**` is covered by it as-is. The module
documents that the application must not add the path to a `permitAll()` matcher.

Spring Security's `WebAsyncManagerIntegrationFilter` propagates the `SecurityContext` into the async
dispatch, so the `sub` is resolved in the handler, on the request thread, before the stream is handed
off — never from the writer thread.

## Public API

### `ServerEvent`

```java
public record ServerEvent(
    @Nullable String sub,       // null = broadcast to every connected user
    String type,                // e.g. "recording.updated"
    @Nullable String objectId,  // the id of the thing that changed
    @Nullable JsonNode delta,   // optional small payload, ≤ max-payload
    Instant occurredAt) {

  public boolean isBroadcast();

  public static ServerEvent toUser(String sub, String type, @Nullable String objectId, Instant occurredAt);
  public static ServerEvent toUser(String sub, String type, @Nullable String objectId, JsonNode delta, Instant occurredAt);
  public static ServerEvent toAll(String type, @Nullable String objectId, Instant occurredAt);
  public static ServerEvent toAll(String type, @Nullable String objectId, JsonNode delta, Instant occurredAt);
}
```

The compact constructor rejects a blank `type` and any `type` starting with `oe:` — that prefix is
reserved for events the transport itself sends (`oe:config`, `oe:reset`), so an application event can
never collide with one (issue appendix).

The factories take `occurredAt` rather than reading a clock, so the record stays a value: the
`Clock` lives in `DefaultServerEventPublisher`, which is also what makes its tests deterministic.

`objectId` rather than `id`: in Java the word `id` next to a stamped stream cursor reads as "the id of
this event", which it is not. On the wire the field stays `id`, because that is the client contract in
issue §3. `JsonNode` is `tools.jackson.databind.JsonNode` — Jackson 3, per spec 025.

### `ServerEventPublisher`

```java
public interface ServerEventPublisher {
  void publish(String sub, String type, @Nullable String id);
  void publish(String sub, String type, @Nullable String id, JsonNode delta);
  void publishToAll(String type, @Nullable String id);
  void publishToAll(String type, @Nullable String id, JsonNode delta);
}
```

The bean an application injects. The default implementation validates the serialized size of `delta`
against `max-payload` and throws `IllegalArgumentException` above it — a programming error, caught in
the application's own code, not an HTTP concern.

**Rationale for broadcast:** `publishToAll` covers the genuinely global signal (a settings change, a
new release) that would otherwise force the application to enumerate every connected user — something
it cannot do without the presence feature this spec defers. Modelled as a nullable `sub` with an
`isBroadcast()` accessor rather than a sealed recipient hierarchy, in line with the JSpecify style
used across the reactor.

**No per-role addressing.** Roles are read from the JWT at connect time and go stale on an open
stream — a role revoked mid-stream would keep receiving. That needs its own design and is out of
scope.

### `EventBus`

```java
public interface EventBus {
  void publish(ServerEvent event);
  void subscribe(Consumer<ServerEvent> localDelivery);
}
```

`InMemoryEventBus` ships as the default (`@ConditionalOnMissingBean`): `publish` hands the event to
every registered consumer on the calling thread. At startup the auto-configuration logs at `INFO`
which implementation is active, and the in-memory one logs that it is **correct for a single instance
only** — an application that scales out and never notices would silently lose events to other
instances.

Contract for an implementor, documented on the interface:

- `publish` must deliver the event to the `localDelivery` consumer of **every** instance, including
  the publishing one; each instance then decides whether it holds a matching connection.
- Delivery is at-most-once and unordered across instances. Events are signals; the client refetches.
- Sequencing and replay are **not** the bus's concern.

## Transport

### `GET {path}` — the stream

Request: an authenticated JWT request. Optional `Last-Event-ID` header (the browser sends it
automatically on reconnect).

Response: `200 text/event-stream` with `Cache-Control: no-cache, no-transform`,
`X-Accel-Buffering: no`, `Connection: keep-alive`.

On connect, in order:

1. `retry: {retry in ms}`
2. an `oe:config` event, carrying the current cursor as its `id:` so the browser's `lastEventId` is
   seeded even if no application event ever arrives:

   ```
   id: 7f3c9a21-412
   event: oe:config
   data: {"heartbeatIntervalMs":20000,"retryMs":3000,"maxPayloadBytes":4096,"pollIntervalMs":10000,"epoch":"7f3c9a21"}
   ```
3. either the replayed events (valid `Last-Event-ID`) or a single `oe:reset` event, again carrying the
   current cursor as its `id:`.

Then, for every delivered event:

```
id: 7f3c9a21-413
event: recording.updated
data: {"type":"recording.updated","id":"42","at":"2026-11-29T10:15:30Z"}
```

with `"delta"` added when the publisher supplied one. Every `heartbeat-interval` the connection writes
a comment line (`: ping`), which keeps proxies from idling the connection out and does not disturb
`lastEventId`.

The stream is closed at `min(JWT exp, now + max-duration)`. The client reconnects with a fresh token —
`max-duration` (default 1h) only ever applies to a token without an `exp`, so there is no unbounded
stream.

### `GET {path}/poll` — the fallback

Request: `?cursor={id}`, optional. Same authentication.

```jsonc
// cursor valid
{ "events": [ { "type": "recording.updated", "id": "42", "at": "…" } ],
  "cursor": "7f3c9a21-413", "nextPollMs": 10000 }

// no cursor, unknown epoch, or evicted
{ "reset": true, "events": [], "cursor": "7f3c9a21-413", "nextPollMs": 10000 }
```

`nextPollMs` comes from `poll-interval`, so the interval is a **server** setting, not a second one in
the frontend (issue appendix). A first poll without a cursor answers `reset: true` plus the current
cursor: the client does one full fetch and is then synchronised — the same contract as `oe:reset` on
the stream.

An unparseable cursor is answered with `reset: true`, not an error. A garbled cursor is recoverable by
resynchronising, and the client has no better move than the one the server would tell it to make.

### Error responses

RFC 9457 problems (spec 024), from a new `ServerEventsProblemType`:

| Slug | Status | When |
| --- | --- | --- |
| `server-events-unsupported-authentication` | `403` | the request is authenticated, but not by a JWT — an API-key principal has no `sub` to address |
| `server-events-too-many-connections` | `429` | `max-connections-per-user` or `max-connections` is exhausted; logged at `WARN` |

An unauthenticated request is answered by the existing default chain with the standard `401` problem.

## Configuration

```yaml
openelements:
  server-events:
    enabled: false                 # opt-in; the feature opens an endpoint
    path: /api/events
    heartbeat-interval: 20s
    retry: 3s
    poll-interval: 10s
    max-payload: 4KB
    max-duration: 1h
    max-connections-per-user: 4
    max-connections: 1000
    queue-capacity: 100
    replay:
      max-events: 100
      max-age: 5m
```

`ServerEventsProperties` is a `@ConfigurationProperties` record with `@DefaultValue`, as everywhere
else in the reactor.

**Deviation from the issue:** the prefix is `openelements.server-events`, not `oe.server-events`.
This reactor uses `openelements.*` for nine property groups and `open-elements.*` for three
(Slack, email); `oe.*` exists nowhere, and a third spelling would be the worst of the three options.

**Opt-in rather than self-activating**, like Slack events and ALTCHA: the module opens an HTTP path
and holds threads, so it must be a deliberate decision — `spring-services-all` consumers must not get
an SSE endpoint by upgrading.

`max-payload` is kept at 4 KB even though nothing shipped here has a `NOTIFY` limit: it is the budget
a Postgres `EventBus` will have to live inside, and letting applications exceed it now would make that
implementation a breaking change later.

## Key flows

### Publish and deliver

```mermaid
sequenceDiagram
    participant S as Application service
    participant P as ServerEventPublisher
    participant B as EventBus (in-memory)
    participant T as ServerEventStream
    participant C as Connection (sub=u1)
    participant Br as Browser

    S->>P: publish("u1", "recording.updated", "42")
    P->>P: validate type + delta size
    P->>B: publish(ServerEvent)
    B->>T: localDelivery(event)
    T->>T: seq = 413; append to replay buffer
    T->>C: offer(stamped)
    Note over C: writer thread drains the queue
    C->>Br: id: 7f3c9a21-413 / event: recording.updated
    Br->>S: GET /api/recordings/42 (ETag)
```

### Reconnect with a replay window

```mermaid
sequenceDiagram
    participant Br as Browser
    participant E as ServerEventsController
    participant T as ServerEventStream

    Br->>E: GET /api/events (Last-Event-ID: 7f3c9a21-410)
    E->>T: register(sub=u1) → captures highWater=413
    E->>Br: retry + oe:config (id: 7f3c9a21-413)
    T-->>E: events 411..413 for u1 or broadcast
    E->>Br: replayed events
    Note over E,Br: live events (seq > 413) follow from the queue
```

Registering **before** computing the replay slice is what makes this gapless: a sequence number is
assigned at delivery, so anything published during the replay write necessarily has `seq > 413` and
arrives through the queue — no duplicate, no gap.

### Epoch mismatch after a restart

```mermaid
sequenceDiagram
    participant Br as Browser
    participant E as ServerEventsController

    Note over E: instance restarted, new epoch "b1d02e55"
    Br->>E: GET /api/events (Last-Event-ID: 7f3c9a21-410)
    E->>Br: retry + oe:config (id: b1d02e55-0)
    E->>Br: event: oe:reset (id: b1d02e55-0)
    Br->>Br: full refetch, continue from b1d02e55-0
```

## Deviations from the issue

| Issue says | This spec | Why |
| --- | --- | --- |
| Conflation — "latest wins, stale dropped" (§3) | **Not implemented.** Strict FIFO per connection; on overflow the queue is cleared and `oe:reset` is sent | Conflation needs a key (by `type`+`id`? never for deltas?) and makes queue behaviour harder to reason about for a gain that only shows under a slow client — where the reset already recovers correctly and losslessly. Deferred as a TODO rather than guessed at |
| `oe.server-events.*` (§8) | `openelements.server-events.*` | No `oe.*` prefix exists in this reactor |
| `publish(String sub, …)` only (§7) | plus `publishToAll(…)` | A global signal otherwise needs user enumeration, which needs presence — deferred here |
| `/api/events` fixed (§4) | configurable `path`, default `/api/events` | Every endpoint-shipping module in this reactor has a configurable path |
| `id` as the publisher parameter (§7) | `objectId` on the record, `id` on the wire | In Java it sits next to the stream cursor and would read as the event's own id |

## Security considerations

- **Addressing is authorization-relevant.** A connection only ever receives events whose `sub`
  matches the authenticated subject of *that* request, or broadcasts. The `sub` is taken from the
  validated JWT via `AuthService.getUserInformation()` — never from a query parameter or header.
- **Broadcasts reach every connected user.** `publishToAll` is documented as carrying nothing that
  is not safe for every authenticated user of the application to see. The notify-then-fetch pattern
  keeps this honest: a signal names a type and an id; the refetch is authorized by the application.
- **Deltas bypass that check.** A `delta` is delivered as published, so whatever it contains is seen
  by the addressed user without a further authorization step. Documented on `ServerEventPublisher`:
  a delta must contain only what the recipient is already allowed to read.
- **Resource exhaustion** is bounded in three places: `max-connections-per-user` (default 4 — the
  no-Web-Locks fallback is one connection per tab), `max-connections` for the instance, and
  `queue-capacity` per connection. Exceeding the first two yields `429`.
- **Token lifetime is respected.** The stream closes at the token's `exp`, so a revoked or expired
  token cannot keep receiving through a connection that was authorized minutes ago. This is the one
  property an SSE stream can easily get wrong, and it is why `max-duration` exists for tokens without
  an `exp`.
- **No session is created** — the endpoints are stateless, like the rest of the library.

## GDPR / data protection

The module processes personal data in two shapes, both **in memory only and never persisted**:

- **The `sub` of connected users**, for the lifetime of a connection. Required to route an event to
  the right person; there is no less-identifying key available. Deleted when the connection closes.
- **The replay buffer**, holding `sub`, `type`, `objectId`, `occurredAt` and any `delta` for at most
  `replay.max-age` (default 5 minutes) or `replay.max-events` entries, whichever binds first. Erased
  on shutdown with the process.

Consequences for the application, documented in the module's `package-info.java`:

- The legal basis is the application's, not the library's: the signal exists to serve a UI the user
  is actively looking at (contract / legitimate interest), which is also why the retention window is
  minutes rather than configurable to days.
- **A `delta` is the one place personal data can accumulate**, because its content is the
  application's. Data minimisation is the application's responsibility, and the `max-payload` ceiling
  caps the damage.
- There is nothing to erase on a data-subject request: no durable store, and the longest-lived record
  expires within `replay.max-age`.
- **No presence, no `lastSeen`, nothing about when a user was online** is recorded by this spec — the
  feature that would (issue §8) is deferred and is opt-in precisely because it is personal data.

## Testing

- **Unit** — `ServerEvent` validation (blank type, reserved `oe:` prefix, broadcast factory);
  cursor parsing and the `lowWater`/`highWater` decision table; replay filtering by `sub` and
  broadcast; ring-buffer eviction by count and by age; `InMemoryEventBus` fan-out to several
  subscribers; delta size rejection.
- **Slice (`@WebMvcTest`-style, MockMvc async)** — connect yields `retry` + `oe:config`; reserved
  prefix never reaches the wire; `Last-Event-ID` with a foreign epoch yields `oe:reset`; valid
  cursor replays exactly the matching events; API-key principal yields the `403` problem;
  unauthenticated yields `401`; caps yield `429`; poll without cursor yields `reset: true`; poll with
  cursor yields events and an advanced cursor.
- **Integration (`@SpringBootTest`, random port, real `RestClient`)** — an end-to-end stream: publish
  while connected, assert the frames; heartbeat arrives within the interval; queue overflow produces
  `oe:reset` and keeps the connection; two connections for the same `sub` both receive; a broadcast
  reaches both subs; the stream closes at `exp`.
- **Auto-configuration** — absent without the property, present with it, every bean replaceable by a
  consumer-declared bean of the same type/name, and no `Clock`/`Executor` bean leaking into the
  application's autowiring (the `defaultCandidate = false` guarantee that spec 026 established).
- Determinism: an injected `Clock` and an injected scheduler, no `Thread.sleep` in assertions —
  heartbeat and expiry tests drive the scheduler, not the wall clock.

## Dependencies

None added. `spring-services-core` (and through it `spring-boot-starter-webmvc`, Spring Security and
Jackson 3) is the whole dependency set. Java 25 virtual threads carry the per-connection writers.

## Documentation

- `package-info.java` for both packages — the transport contract, the `EventBus` contract for
  implementors, the single-instance caveat, and the GDPR notes above.
- README: a `Features` entry, the module in `Project Layout`, and a short configuration section.
- An entry in the upgrade guide for the release that ships it (new opt-in module, no breaking change).

## Open questions

1. **Does any current application need `publishToAll`, or is it speculative?** It is cheap here and
   expensive to add to `ServerEvent` later, which is why it is in — but if no consumer wants it, the
   two methods are dead public API.
2. **Is `max-connections: 1000` a sane default for the deployments this library targets?** It is a
   guess at the point where an instance should start refusing rather than degrade.

## Deferred work

Split out of issue #70; follow-up issues drafted for the user to create:

| What | Where |
| --- | --- |
| Presence: leases, `PresenceService`, `PresenceStore` + in-memory impl, `PUT`/`DELETE {path}/lease/{leaseId}`, contract tests A1–A9 / M1–M3 | own spec, this repo |
| Guide: Postgres (`LISTEN/NOTIFY`, `presence_lease` `UNLOGGED` table, advisory locks) and Redis (Pub/Sub, Lua) implementations | own spec, this repo, documentation only |
| `ServerEventsProvider`, `useServerEvent`/`useServerEventsStatus`/`useServerEventsReconnected`, Web Locks leader election, `BroadcastChannel`, HTTP/2 warning, Next.js proxy requirements, Playwright lease-worker test | frontend repository |
| Conflation of pending events | `docs/TODO.md` |
