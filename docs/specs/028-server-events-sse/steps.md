# Implementation Steps: Server events transport (SSE)

All code lands in the new module `spring-services-server-events`. Two packages:
`com.openelements.spring.base.serverevents` (auto-configuration only) and
`com.openelements.spring.base.services.serverevents` (the feature).

**Design refinement adopted during planning:** the design sketched a scheduler for heartbeats and
stream expiry. It is not needed — the per-connection writer thread does both with
`queue.poll(heartbeatInterval)`: a timeout means "idle, write a heartbeat comment", and the deadline
is checked on every wake-up. That removes a bean and a dependency, makes the heartbeat idle-based
(strictly better: no heartbeat while events are flowing) and keeps the module at one thread per
connection. Recorded here because it deviates from `design.md`'s component list.

---

## Step 1: Module skeleton

- [ ] Create `spring-services-server-events/pom.xml` — parent `spring-services`, dependency on
      `spring-services-core`, test dependencies as in `spring-services-altcha`
      (`spring-boot-starter-test`, `spring-boot-starter-webmvc-test`, `spring-boot-starter-security-test`)
- [ ] Register the module in the reactor `pom.xml`
- [ ] Add the dependency to `spring-services-all/pom.xml`
- [ ] Add the managed dependency to `spring-services-bom/pom.xml`
- [ ] Create `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`

**Acceptance criteria:**
- [ ] `./mvnw -q -DskipTests install` succeeds for the whole reactor
- [ ] No new third-party dependency appears in `spring-services-server-events`

**Related behaviors:** none directly.

---

## Step 2: Configuration properties and problem types

- [ ] `ServerEventsProperties` — `@ConfigurationProperties(prefix = "openelements.server-events")`
      record with `enabled`, `path`, `heartbeatInterval`, `retry`, `pollInterval`, `maxPayload`
      (`DataSize`), `maxDuration`, `maxConnectionsPerUser`, `maxConnections`, `queueCapacity` and a
      nested `Replay(maxEvents, maxAge)` record, all with `@DefaultValue`
- [ ] `ServerEventsProblemType` — `server-events-unsupported-authentication` (403) and
      `server-events-too-many-connections` (429)

**Acceptance criteria:**
- [ ] `ServerEventsPropertiesTest` asserts every default from the design's configuration block
- [ ] `ServerEventsProblemTypeTest` runs `ProblemType.validate(...)` over every constant
- [ ] Build and tests pass

**Related behaviors:** *The oe:config payload reflects the configuration*, *nextPollMs comes from the server* (defaults).

---

## Step 3: Event model, cursor and stamping

- [ ] `ServerEvent` record (`sub`, `type`, `objectId`, `delta`, `occurredAt`) with the compact
      constructor rejecting a blank `type` and the reserved `oe:` prefix, `isBroadcast()`,
      `isAddressedTo(String sub)` and the four static factories
- [ ] `Cursor` record (`epoch`, `seq`) with `parse(String)` returning `Optional<Cursor>` and a
      `toString()` of `{epoch}-{seq}`
- [ ] `StampedServerEvent` record (`seq`, `event`)

**Acceptance criteria:**
- [ ] `ServerEventTest` — blank/null type, `oe:` prefix (also `oe:anything`), broadcast factory,
      null `objectId`, `isAddressedTo` for addressed/broadcast/foreign subjects
- [ ] `CursorTest` — round-trip, hyphenated epoch is impossible, unparseable inputs return empty
      (`garbage`, `abc-xyz`, `-5`, empty string)
- [ ] Build and tests pass

**Related behaviors:** *Reject a blank type*, *Reject the reserved `oe:` prefix*, *A null objectId is allowed*, *Publish to everyone* (partly).

---

## Step 4: EventBus SPI and in-memory implementation

- [ ] `EventBus` interface with `publish` / `subscribe`, Javadoc stating the implementor contract
      (deliver to every instance including the publisher, at most once, no sequencing)
- [ ] `InMemoryEventBus` — `CopyOnWriteArrayList` of consumers, a failing consumer logged and
      skipped

**Acceptance criteria:**
- [ ] `InMemoryEventBusTest` — fan-out to two subscribers, no subscriber, failing subscriber does
      not stop the others
- [ ] Build and tests pass

**Related behaviors:** *Fan-out to every subscriber*, *No subscriber*, *A failing subscriber does not stop the others*.

---

## Step 5: Publisher

- [ ] `ServerEventPublisher` interface — four methods, Javadoc on delta authorization
- [ ] `DefaultServerEventPublisher` — validates the serialized delta against `maxPayload`, stamps
      `occurredAt` from an injected `Clock`, delegates to the `EventBus`

**Acceptance criteria:**
- [ ] `DefaultServerEventPublisherTest` — the event reaching the bus for each of the four methods,
      oversized delta rejected with the limit and actual size in the message, a delta of exactly the
      limit accepted, nothing published when validation fails
- [ ] Build and tests pass

**Related behaviors:** *Publish to a user*, *Publish to everyone*, *Publish with a delta*, *Reject an oversized delta*, *A delta of exactly the limit is accepted*.

---

## Step 6: Replay buffer

- [ ] `ReplayBuffer` — `append` assigning the next sequence number, eviction by `maxEvents` and by
      `maxAge` (lazy prune against an injected `Clock`), `highWater()`, `lowWater()`,
      `isReplayable(long seq)`, `replaySince(long seq, String sub)` filtered by recipient

**Acceptance criteria:**
- [ ] `ReplayBufferTest` — eviction by count, eviction by age, the tighter bound wins, `lowWater`
      on an empty buffer equals `highWater`, replay filtered by `sub` and including broadcasts,
      replay at the high-water mark is empty, a cursor below `lowWater` and above `highWater` are
      both not replayable
- [ ] Build and tests pass

**Related behaviors:** *Eviction by count*, *Eviction by age*, *The tighter bound wins*, *Replay is filtered by recipient*, *Cursor at the high-water mark replays nothing*, *Evicted cursor triggers a reset* (buffer half), *A cursor from the future triggers a reset* (buffer half), *Empty buffer, old cursor* (buffer half).

---

## Step 7: Frames and the connection

- [ ] `Frame` record (`id`, `event`, `data`, `comment`) with factories for a heartbeat comment, a
      `retry` line, `oe:config`, `oe:reset` and an application event
- [ ] `FrameWriter` functional interface (`write(Frame)`), so the connection never sees a Spring web
      type
- [ ] `ServerEventConnection` — bounded `ArrayBlockingQueue`, `enqueue` clearing the queue and
      enqueuing `oe:reset` on overflow (logged at `WARN`), the writer loop with
      `poll(heartbeatInterval)` for idle heartbeats and the deadline check, `close()`, and a
      completion callback used to deregister

**Acceptance criteria:**
- [ ] `ServerEventConnectionTest` — frames written in order; overflow clears and leaves exactly the
      reset frame, connection still open; idle writes a heartbeat comment; deadline completes the
      stream; an `IOException` from the writer closes the connection and invokes the deregistration
      callback; `close()` ends the writer thread
- [ ] Build and tests pass

**Related behaviors:** *Queue overflow resets instead of dropping the connection*, *Heartbeat keeps the connection open*, *Stream closes at the token's expiry*, *Stream closes at max-duration without an exp*, *A write failure closes the connection*.

---

## Step 8: Stream registry, caps and delivery

- [ ] `ServerEventStream` — owns the epoch, the `ReplayBuffer` and the connection registry;
      `deliver(ServerEvent)` stamps and fans out; `register(sub, cursor, connection)` enforcing
      `maxConnectionsPerUser` and `maxConnections` under one lock and enqueuing replay or
      `oe:reset`; `deregister(connection)`; `currentCursor()`
- [ ] Subscribe `deliver` to the `EventBus`

**Acceptance criteria:**
- [ ] `ServerEventStreamTest` — addressed delivery reaches only the matching connections; broadcast
      reaches all; two connections of one `sub` both receive; delivery with no connection still
      buffers; sequence numbers strictly increase; per-user cap, global cap, and a closed connection
      freeing a slot; registration with a valid cursor enqueues exactly the missed events; a foreign
      epoch enqueues exactly one reset; an event published concurrently with a registration is
      delivered exactly once (no duplicate, no gap)
- [ ] Build and tests pass

**Related behaviors:** *Addressed delivery*, *Broadcast delivery*, *Delivery to all connections of one user*, *No connection for the recipient*, *Sequence numbers advance monotonically*, *Valid cursor replays exactly the missed events*, *Foreign epoch triggers a reset*, *No gap between replay and live events*, *Per-user cap*, *Per-user cap is per user*, *Global cap*, *A closed connection frees a slot*, *A slow client does not block the publisher*, *Client disconnect releases the connection*.

---

## Step 9: HTTP endpoint

- [ ] `ServerEventsEndpoint.stream(ServerRequest)` — resolve the subject from `AuthService`, reject
      a non-JWT principal with the 403 problem, compute `min(exp, now + maxDuration)`, enqueue
      `retry` + `oe:config`, register (429 problem when a cap is exhausted), return
      `ServerResponse.sse(...)` wiring the `SseBuilder` to the connection and starting the writer on
      the module executor, deregistering on completion/timeout/error
- [ ] `ServerEventsEndpoint.poll(ServerRequest)` — same subject resolution, cursor handling
      (absent / unparseable / foreign epoch / evicted → `reset: true`), `PollResponse` and
      `EventPayload` records with null fields omitted and `reset` omitted when false

**Acceptance criteria:**
- [ ] `ServerEventsEndpointTest` (MockMvc, async) — connect yields `retry` then `oe:config` carrying
      the current cursor as its `id:`, followed by `oe:reset`; the `oe:config` payload matches the
      configuration; a second connection for the same user works; API-key principal yields the 403
      problem; cap exhaustion yields the 429 problem; the delivered frame has `id:`, `event:` and a
      `data` object with `type`, `id`, `at` and an optional `delta`
- [ ] `ServerEventsPollTest` (MockMvc) — first poll without a cursor, valid cursor, nothing new,
      foreign epoch, evicted cursor, unparseable cursor, `nextPollMs` from configuration, polling
      while at the stream cap
- [ ] Build and tests pass

**Related behaviors:** *Connect without a Last-Event-ID*, *The oe:config payload reflects the configuration*, *Two connections for the same user*, *Wire format of a delivered event*, *Unparseable cursor triggers a reset*, *Evicted cursor triggers a reset*, *A cursor from the future triggers a reset*, *Empty buffer, old cursor*, *API-key authenticated request*, all nine *Polling fallback* scenarios.

---

## Step 10: Auto-configuration

- [ ] `ServerEventsAutoConfiguration` — `@ConditionalOnWebApplication(SERVLET)`,
      `@ConditionalOnProperty(prefix = "openelements.server-events", name = "enabled", havingValue = "true")`,
      `after` the core and security auto-configurations; beans for the clock and executor with
      `defaultCandidate = false`, `InMemoryEventBus` with the single-instance `INFO` log, the stream,
      the publisher, the endpoint and the `RouterFunction`; every bean `@ConditionalOnMissingBean`
- [ ] Register it in the `AutoConfiguration.imports` file

**Acceptance criteria:**
- [ ] `ServerEventsAutoConfigurationTest` (`ApplicationContextRunner`) — absent by default, present
      with the property, absent in a non-servlet application, the configurable path is mapped and
      the default is not, every bean replaceable, the module's `Clock`/`Executor` do not collide
      with application beans of those types, the single-instance log and the custom-bus log
- [ ] Build and tests pass

**Related behaviors:** all seven *Auto-configuration* scenarios, *Single-instance warning at startup*, *A custom EventBus replaces the shipped one*.

---

## Step 11: End-to-end integration tests

- [ ] `ServerEventsIntegrationTest` — `@SpringBootTest(webEnvironment = RANDOM_PORT)` with a real
      HTTP client reading the stream: publish while connected and assert the frames on the wire;
      a broadcast reaching two different subjects; heartbeat on an idle stream; queue overflow
      producing `oe:reset` while the connection stays open; the stream closing at the token's
      expiry; no session cookie; an unauthenticated request yielding the standard 401 problem; a
      problem body carrying `traceId`

**Acceptance criteria:**
- [ ] Every assertion drives the real servlet stack, not MockMvc
- [ ] No `Thread.sleep` in an assertion — reads block on the stream, with short configured intervals
- [ ] Build and tests pass

**Related behaviors:** *Unauthenticated request*, *Problem responses carry a trace id*, *No session is created*, *Polling and streaming agree*, plus wire-level confirmation of the stream scenarios.

---

## Step 12: Documentation

- [ ] `package-info.java` for both packages — transport contract, the `EventBus` implementor
      contract, the single-instance caveat, the GDPR notes from the design
- [ ] `README.md` — a `Features` entry, the module in `Project Layout`, a configuration section
- [ ] `docs/releases/upgrade-to-2.1.md` — the new opt-in module (no breaking change)
- [ ] `CLAUDE.md` — no Project Context section exists in this repository; confirm nothing else needs
      updating

**Acceptance criteria:**
- [ ] Every configuration property in the design appears in the README with its default
- [ ] Build passes and Javadoc generation produces no warnings

**Related behaviors:** none directly.

---

## Behavior Coverage

Every scenario is backend-only — this repository has no frontend.

| Scenario | Layer | Covered in Step |
|----------|-------|-----------------|
| Publish to a user | Backend | 5 |
| Publish to everyone | Backend | 3, 5 |
| Publish with a delta | Backend | 5 |
| Reject a blank type | Backend | 3 |
| Reject the reserved `oe:` prefix | Backend | 3 |
| Reject an oversized delta | Backend | 5 |
| A delta of exactly the limit is accepted | Backend | 5 |
| A null objectId is allowed | Backend | 3 |
| Fan-out to every subscriber | Backend | 4 |
| No subscriber | Backend | 4 |
| A failing subscriber does not stop the others | Backend | 4 |
| Single-instance warning at startup | Backend | 10 |
| A custom EventBus replaces the shipped one | Backend | 10 |
| Connect without a Last-Event-ID | Backend | 9 |
| The oe:config payload reflects the configuration | Backend | 9 |
| Two connections for the same user | Backend | 9 |
| Valid cursor replays exactly the missed events | Backend | 8 |
| Replay is filtered by recipient | Backend | 6 |
| Cursor at the high-water mark replays nothing | Backend | 6 |
| Foreign epoch triggers a reset | Backend | 8 |
| Evicted cursor triggers a reset | Backend | 6, 9 |
| Unparseable cursor triggers a reset | Backend | 9 |
| A cursor from the future triggers a reset | Backend | 6, 9 |
| Empty buffer, old cursor | Backend | 6, 9 |
| No gap between replay and live events | Backend | 8 |
| Addressed delivery | Backend | 8 |
| Broadcast delivery | Backend | 8, 11 |
| Delivery to all connections of one user | Backend | 8 |
| No connection for the recipient | Backend | 8 |
| Wire format of a delivered event | Backend | 9, 11 |
| Sequence numbers advance monotonically | Backend | 8 |
| Heartbeat keeps the connection open | Backend | 7, 11 |
| Stream closes at the token's expiry | Backend | 7, 11 |
| Stream closes at max-duration without an exp | Backend | 7 |
| Client disconnect releases the connection | Backend | 8 |
| A write failure closes the connection | Backend | 7 |
| Queue overflow resets instead of dropping the connection | Backend | 7, 11 |
| A slow client does not block the publisher | Backend | 8 |
| Per-user cap | Backend | 8, 9 |
| Per-user cap is per user | Backend | 8 |
| Global cap | Backend | 8 |
| A closed connection frees a slot | Backend | 8 |
| First poll without a cursor | Backend | 9 |
| Poll with a valid cursor | Backend | 9 |
| Poll with nothing new | Backend | 9 |
| Poll with a foreign epoch | Backend | 9 |
| Poll with an evicted cursor | Backend | 9 |
| Poll with an unparseable cursor | Backend | 9 |
| nextPollMs comes from the server | Backend | 9 |
| Polling and streaming agree | Backend | 11 |
| Polling does not count against the connection caps | Backend | 9 |
| Unauthenticated request | Backend | 11 |
| API-key authenticated request | Backend | 9 |
| Problem responses carry a trace id | Backend | 11 |
| Disabled by default | Backend | 10 |
| Enabled by property | Backend | 10 |
| Not a servlet application | Backend | 10 |
| Configurable path | Backend | 10 |
| Every bean is replaceable | Backend | 10 |
| The module's clock and executor stay out of the way | Backend | 10 |
| No session is created | Backend | 11 |
| Eviction by count | Backend | 6 |
| Eviction by age | Backend | 6 |
| The tighter bound wins | Backend | 6 |

64 scenarios, no gaps.
