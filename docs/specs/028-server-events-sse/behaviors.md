# Behaviors: Server events transport (SSE)

Throughout: `{path}` is `openelements.server-events.path` (default `/api/events`), `u1`/`u2` are JWT
subjects, and "a connected client" means an authenticated `GET {path}` holding an open
`text/event-stream` response.

## Publishing

### Publish to a user

- **Given** the module is enabled
- **When** the application calls `publish("u1", "recording.updated", "42")`
- **Then** a `ServerEvent` with `sub = "u1"`, `type = "recording.updated"`, `objectId = "42"`, no
  delta and an `occurredAt` from the clock is handed to the `EventBus`

### Publish to everyone

- **Given** the module is enabled
- **When** the application calls `publishToAll("settings.changed", null)`
- **Then** a `ServerEvent` with `sub = null` is handed to the `EventBus`
- **And** `isBroadcast()` is `true`

### Publish with a delta

- **Given** the module is enabled
- **When** the application calls `publish("u1", "recording.updated", "42", delta)` with a `JsonNode`
  serializing to 1 KB
- **Then** the event is handed to the `EventBus` with the delta attached

### Reject a blank type

- **Given** the module is enabled
- **When** the application publishes with a `type` that is `null`, empty or only whitespace
- **Then** an `IllegalArgumentException` is thrown
- **And** nothing reaches the `EventBus`

### Reject the reserved `oe:` prefix

- **Given** the module is enabled
- **When** the application publishes with `type = "oe:config"` (or any `type` starting with `oe:`)
- **Then** an `IllegalArgumentException` is thrown naming the prefix as reserved
- **And** nothing reaches the `EventBus`

### Reject an oversized delta

- **Given** `max-payload` is `4KB`
- **When** the application publishes a delta serializing to 5 KB
- **Then** an `IllegalArgumentException` is thrown naming the limit and the actual size
- **And** nothing reaches the `EventBus`

### A delta of exactly the limit is accepted

- **Given** `max-payload` is `4KB`
- **When** the application publishes a delta serializing to exactly 4096 bytes
- **Then** the event is handed to the `EventBus`

### A null objectId is allowed

- **Given** the module is enabled
- **When** the application calls `publish("u1", "inbox.changed", null)`
- **Then** the event is published and the wire payload carries no `id` field

## EventBus (in-memory)

### Fan-out to every subscriber

- **Given** two consumers are registered via `subscribe(...)`
- **When** an event is published
- **Then** both consumers receive the same event exactly once

### No subscriber

- **Given** no consumer is registered
- **When** an event is published
- **Then** the call returns normally and nothing is thrown

### A failing subscriber does not stop the others

- **Given** two consumers are registered and the first throws
- **When** an event is published
- **Then** the second consumer still receives the event
- **And** the failure is logged

### Single-instance warning at startup

- **Given** the module is enabled and no custom `EventBus` bean exists
- **When** the context starts
- **Then** an `INFO` log states that the in-memory `EventBus` is active and correct for a single
  instance only

### A custom EventBus replaces the shipped one

- **Given** the application declares its own `EventBus` bean
- **When** the context starts
- **Then** `InMemoryEventBus` is not registered
- **And** the startup log names the application's implementation

## Stream — connecting

### Connect without a Last-Event-ID

- **Given** an authenticated JWT request for `u1`
- **When** the client calls `GET {path}`
- **Then** the response is `200` with `Content-Type: text/event-stream`,
  `Cache-Control: no-cache, no-transform` and `X-Accel-Buffering: no`
- **And** the first frames are a `retry:` line and an `oe:config` event
- **And** the `oe:config` event carries the current cursor as its `id:`
- **And** an `oe:reset` event follows, carrying the same cursor

### The oe:config payload reflects the configuration

- **Given** `heartbeat-interval: 20s`, `retry: 3s`, `poll-interval: 10s`, `max-payload: 4KB`
- **When** a client connects
- **Then** the `oe:config` data is
  `{"heartbeatIntervalMs":20000,"retryMs":3000,"maxPayloadBytes":4096,"pollIntervalMs":10000,"epoch":"…"}`

### Two connections for the same user

- **Given** `u1` already holds one connection
- **When** `u1` connects a second time
- **Then** both connections are open and each receives its own `oe:config`

## Stream — replay on reconnect

### Valid cursor replays exactly the missed events

- **Given** events 411, 412 and 413 for `u1` are in the replay buffer
- **And** a client reconnects with `Last-Event-ID: {epoch}-411`
- **When** the stream opens
- **Then** events 412 and 413 are replayed in order
- **And** no `oe:reset` is sent

### Replay is filtered by recipient

- **Given** the buffer holds 411 for `u1`, 412 for `u2` and 413 as a broadcast
- **And** `u1` reconnects with `Last-Event-ID: {epoch}-410`
- **When** the stream opens
- **Then** 411 and 413 are replayed
- **And** 412 is not

### Cursor at the high-water mark replays nothing

- **Given** the last assigned sequence number is 413
- **And** a client reconnects with `Last-Event-ID: {epoch}-413`
- **When** the stream opens
- **Then** no application events are replayed and no `oe:reset` is sent

### Foreign epoch triggers a reset

- **Given** the instance restarted and now has epoch `b1d02e55`
- **And** a client reconnects with `Last-Event-ID: 7f3c9a21-410`
- **When** the stream opens
- **Then** a single `oe:reset` event is sent, carrying the current cursor as its `id:`
- **And** no events are replayed

### Evicted cursor triggers a reset

- **Given** the oldest retained event has sequence 500
- **And** a client reconnects with `Last-Event-ID: {epoch}-410`
- **When** the stream opens
- **Then** a single `oe:reset` event is sent

### Unparseable cursor triggers a reset

- **Given** a client reconnects with `Last-Event-ID: not-a-cursor`
- **When** the stream opens
- **Then** a single `oe:reset` event is sent
- **And** the response status is still `200`

### A cursor from the future triggers a reset

- **Given** the last assigned sequence number is 413
- **And** a client reconnects with `Last-Event-ID: {epoch}-9999`
- **When** the stream opens
- **Then** a single `oe:reset` event is sent

### Empty buffer, old cursor

- **Given** the replay buffer is empty because every entry aged out
- **And** the last assigned sequence number is 413
- **And** a client reconnects with `Last-Event-ID: {epoch}-410`
- **When** the stream opens
- **Then** a single `oe:reset` event is sent

### No gap between replay and live events

- **Given** a client reconnects with a valid cursor
- **And** an event is published while the replayed events are being written
- **When** the replay finishes
- **Then** the newly published event is delivered afterwards
- **And** it appears exactly once

## Stream — live delivery

### Addressed delivery

- **Given** `u1` and `u2` are each connected
- **When** `publish("u1", "recording.updated", "42")` is called
- **Then** only `u1`'s connection receives the event

### Broadcast delivery

- **Given** `u1` and `u2` are each connected
- **When** `publishToAll("settings.changed", null)` is called
- **Then** both connections receive the event

### Delivery to all connections of one user

- **Given** `u1` holds two connections
- **When** an event for `u1` is published
- **Then** both connections receive it

### No connection for the recipient

- **Given** nobody is connected
- **When** an event for `u1` is published
- **Then** the call returns normally
- **And** the event is in the replay buffer, so a client connecting within the window still gets it

### Wire format of a delivered event

- **Given** `u1` is connected
- **When** `publish("u1", "recording.updated", "42")` is called
- **Then** the frame has `id: {epoch}-{seq}`, `event: recording.updated` and a `data` object with
  `type`, `id` and `at`
- **And** `delta` is present only when the publisher supplied one

### Sequence numbers advance monotonically

- **Given** three events are published in order
- **When** they are delivered
- **Then** their `id:` sequence numbers are strictly increasing

## Stream — lifecycle

### Heartbeat keeps the connection open

- **Given** `heartbeat-interval: 20s` and a connected client
- **When** 20 seconds pass with no event
- **Then** a comment line is written to the stream
- **And** the client's `lastEventId` is unchanged

### Stream closes at the token's expiry

- **Given** a connected client whose JWT expires in 60 seconds
- **When** that moment is reached
- **Then** the stream is completed by the server
- **And** no error body is written

### Stream closes at max-duration without an exp

- **Given** `max-duration: 1h` and a connected client whose JWT carries no `exp`
- **When** one hour passes
- **Then** the stream is completed by the server

### Client disconnect releases the connection

- **Given** a connected client
- **When** the client closes the connection
- **Then** the connection is deregistered, its writer thread ends and its queue is released
- **And** it no longer counts against `max-connections-per-user` or `max-connections`

### A write failure closes the connection

- **Given** a connected client whose socket has died without a close
- **When** the next write fails
- **Then** the connection is deregistered
- **And** publishing continues to work for every other connection

## Backpressure

### Queue overflow resets instead of dropping the connection

- **Given** `queue-capacity: 100` and a client that is not reading
- **When** a 101st event is offered to that connection
- **Then** the queue is cleared and an `oe:reset` is enqueued
- **And** the connection stays open
- **And** a `WARN` is logged

### A slow client does not block the publisher

- **Given** one stalled client and one healthy client
- **When** an event is published to both
- **Then** the healthy client receives it without waiting on the stalled one
- **And** the publishing thread returns immediately

## Connection limits

### Per-user cap

- **Given** `max-connections-per-user: 4` and `u1` holds four connections
- **When** `u1` requests a fifth
- **Then** the response is `429` with the problem type `server-events-too-many-connections`
- **And** a `WARN` is logged
- **And** the four existing connections are unaffected

### Per-user cap is per user

- **Given** `max-connections-per-user: 4` and `u1` holds four connections
- **When** `u2` connects
- **Then** the stream opens normally

### Global cap

- **Given** `max-connections: 1000` is reached across all users
- **When** any user requests a new stream
- **Then** the response is `429` with the problem type `server-events-too-many-connections`

### A closed connection frees a slot

- **Given** `u1` is at the per-user cap
- **When** one of its connections closes and `u1` reconnects
- **Then** the stream opens normally

## Polling fallback

### First poll without a cursor

- **Given** an authenticated JWT request for `u1`
- **When** the client calls `GET {path}/poll`
- **Then** the response is `200` with `{"reset": true, "events": [], "cursor": "{epoch}-{highWater}", "nextPollMs": 10000}`

### Poll with a valid cursor

- **Given** events 412 (for `u1`), 413 (for `u2`) and 414 (broadcast) are buffered
- **When** `u1` calls `GET {path}/poll?cursor={epoch}-411`
- **Then** the response carries events 412 and 414, in order, and no `reset` flag
- **And** `cursor` is `{epoch}-414`

### Poll with nothing new

- **Given** `u1` polls with the current high-water cursor
- **When** no event has been published since
- **Then** the response carries an empty `events` array and the unchanged cursor

### Poll with a foreign epoch

- **Given** `u1` polls with a cursor from a previous instance epoch
- **When** the request is handled
- **Then** the response is `{"reset": true, …}` with the current cursor

### Poll with an evicted cursor

- **Given** the oldest retained event has sequence 500
- **When** `u1` polls with `cursor={epoch}-410`
- **Then** the response is `{"reset": true, …}` with the current cursor

### Poll with an unparseable cursor

- **Given** `u1` polls with `cursor=garbage`
- **When** the request is handled
- **Then** the response is `200` with `{"reset": true, …}`, not an error

### nextPollMs comes from the server

- **Given** `poll-interval: 30s`
- **When** any poll is answered
- **Then** `nextPollMs` is `30000`

### Polling and streaming agree

- **Given** `u1` holds a stream and another `u1` client polls
- **When** an event for `u1` is published
- **Then** both see the same event with the same cursor value

### Polling does not count against the connection caps

- **Given** `u1` is at `max-connections-per-user` on the stream
- **When** `u1` polls
- **Then** the response is `200`

## Authentication and errors

### Unauthenticated request

- **Given** no credentials
- **When** the client calls `GET {path}` or `GET {path}/poll`
- **Then** the response is `401` as an RFC 9457 problem with a `WWW-Authenticate: Bearer` header,
  produced by the existing default filter chain

### API-key authenticated request

- **Given** a request authenticated by `X-API-Key` on a chain that reaches the endpoint
- **When** the client calls `GET {path}`
- **Then** the response is `403` with the problem type `server-events-unsupported-authentication`
- **And** the body explains that the endpoint needs a JWT-authenticated user

### Problem responses carry a trace id

- **Given** any of the problem responses above
- **When** the body is inspected
- **Then** it contains a `traceId`, as every other problem in the library does

## Auto-configuration

### Disabled by default

- **Given** no `openelements.server-events.*` property is set
- **When** the context starts
- **Then** no `ServerEventPublisher`, `EventBus` or route exists
- **And** `GET /api/events` is not mapped

### Enabled by property

- **Given** `openelements.server-events.enabled=true`
- **When** the context starts
- **Then** `ServerEventPublisher`, `EventBus`, `ServerEventStream` and the route bean exist

### Not a servlet application

- **Given** `enabled=true` but the application is not a servlet web application
- **When** the context starts
- **Then** the context starts without the endpoint and without failing

### Configurable path

- **Given** `openelements.server-events.path=/api/push`
- **When** the context starts
- **Then** the stream is served at `/api/push` and the fallback at `/api/push/poll`
- **And** `/api/events` is not mapped

### Every bean is replaceable

- **Given** the application declares its own `ServerEventPublisher`, `EventBus` or route bean
- **When** the context starts
- **Then** the application's bean is used and the shipped one backs off

### The module's clock and executor stay out of the way

- **Given** `enabled=true` and an application that injects a `Clock` and an `Executor` by type
- **When** the context starts
- **Then** the application still gets its own beans
- **And** no "two candidates" failure occurs

### No session is created

- **Given** a connected client
- **When** the response is inspected
- **Then** no `Set-Cookie` session cookie is present

## Replay buffer

### Eviction by count

- **Given** `replay.max-events: 100`
- **When** the 101st event is delivered
- **Then** the oldest is evicted and a cursor pointing at it now resets

### Eviction by age

- **Given** `replay.max-age: 5m`
- **When** six minutes pass without new events
- **Then** the buffer is empty
- **And** a cursor from before resets

### The tighter bound wins

- **Given** `replay.max-events: 100` and `replay.max-age: 5m`
- **When** 500 events are delivered within one minute
- **Then** only the newest 100 are retained
