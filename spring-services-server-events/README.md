# spring-services-server-events

One channel from the server to the browser: Server-Sent Events with a polling fallback, carrying
signals that the client resolves over the application's own REST API.

- **Configuration and usage:** the [root README](../README.md#optional-sidecar-features-opt-in).
- **Design and behaviour:** [`docs/specs/028-server-events-sse/`](../docs/specs/028-server-events-sse/).
- **Upgrading:** [`docs/releases/upgrade-to-2.1.md`](../docs/releases/upgrade-to-2.1.md).

This document answers one question that comes up every time someone opens the module: *Spring
already supports SSE — why is this not a handful of lines?*

Everything below was checked against the versions this module is built on — **Spring Framework
7.0.10, Spring Boot 4.1.2** — by reading the APIs in those jars, not from memory.

## What Spring provides, and this module uses

Spring MVC's SSE support is `SseEmitter`, and the module builds on it directly. `SseEmitter` gives:

- the **wire format** — `id:`, `event:`, `data:`, `retry:` and comment lines, via
  `SseEmitter.event()`;
- the **async servlet plumbing** — returning an emitter from a controller method puts the request
  into async mode and keeps the response open;
- the **lifecycle callbacks** — `onTimeout`, `onError`, `onCompletion`, plus `complete()` and
  `completeWithError()`.

That is the part nobody should write themselves, and this module does not. Exactly one class knows
these types: [`SseEmitterFrameWriter`](src/main/java/com/openelements/spring/base/services/serverevents/SseEmitterFrameWriter.java),
roughly thirty lines that map a `Frame` onto `SseEmitter.event()`.

Spring Boot contributes **nothing** on top: there is no SSE auto-configuration, and no Boot type
mentions server-sent events at all.

## What Spring does not provide

`SseEmitter` is a primitive for **one** connection. It has no idea that other connections exist. It
does not know:

| Concern | Where it lives here |
| --- | --- |
| Which connections exist, and which authenticated subject each belongs to | `ServerEventStream` |
| Fan-out to a subject, and broadcast to everyone | `ServerEventStream` |
| Backpressure — a client that stopped reading must not stall the publisher | `ServerEventConnection` |
| Heartbeats that keep an idle stream open through proxies | `ServerEventConnection` |
| `Last-Event-ID`, replay, cursors and the instance epoch | `ReplayBuffer`, `Cursor` |
| A polling fallback carrying the same events | `ServerEventsController` |
| Connection limits, per user and per instance | `ServerEventStream` |
| Ending the stream when the token expires | `ServerEventsController`, `ServerEventConnection` |
| The response headers that stop proxies from buffering | `ServerEventsController` |
| Fan-out across more than one instance | the `EventBus` SPI |

That list is the module — under a thousand lines of code, none of it re-implementing what
`SseEmitter` already does.

### Backpressure, in detail

This is the one worth spelling out, because it is the part that is easy to get wrong and expensive
to discover in production.

`ResponseBodyEmitter.send(...)` — the method `SseEmitter` inherits — writes **synchronously** to the
response output stream, and holds a `writeLock` while doing so. A client that has stopped reading
therefore blocks the thread that called `send(...)`, and a second sender to the same emitter blocks
behind the lock.

In the naive design, that thread is the one publishing the event: a service method, inside the HTTP
request of a *different* user. One browser on a stalled mobile connection would slow down everyone
else's requests.

So delivery never touches a socket. Each connection owns a bounded queue and one virtual thread that
drains it; publishing is an `offer` that cannot block. When a client falls far enough behind to fill
its queue, the queue is cleared and the client is told to resynchronise (`oe:reset`) rather than
disconnected — which costs one refetch and loses nothing, because events are signals and the client
refetches anyway.

The same thread also writes the heartbeat (a queue poll that times out means "idle") and enforces the
stream deadline. That is why the module has no scheduler.

### The closest thing Spring does have

Spring *does* ship the machinery above — a registry of who is connected, per-user addressing,
broadcast, even a broker relay — as `SimpMessagingTemplate`, `convertAndSendToUser(...)` and
`@SendToUser`. All of it is STOMP over WebSocket.

[Issue #70](https://github.com/OpenElementsLabs/spring-services/issues/70) rules WebSocket out
deliberately: the architecture routes traffic through a Next.js proxy at `/api/*`, which cannot
handle the upgrade, and SSE passes corporate proxies and firewalls that block WebSocket. For SSE,
Spring has no equivalent of that machinery — which is precisely the gap this module fills.

## Alternatives that were considered and rejected

**`ServerResponse.sse(...)`** (the functional, `RouterFunction`-based style) was the first choice,
because it is the pattern `spring-services-slack` uses for its events endpoint. It was dropped for a
concrete reason: its `SseBuilder` offers no way to set response headers, and
`Cache-Control: no-cache, no-transform` plus `X-Accel-Buffering: no` are not optional for SSE behind
an intermediary. A `@RestController` method receives the `HttpServletResponse` and can set them, and
a `${openelements.server-events.path:…}` placeholder in the mapping keeps the path configurable just
the same.

**WebFlux's `Flux<ServerSentEvent<T>>`** is the more elegant SSE API of the two Spring offers, and it
is not applicable: this reactor is a servlet stack throughout (`spring-boot-starter-webmvc`). Pulling
in a reactive stack for one feature would put a second programming model into every consumer of the
library. With virtual threads, a thread per connection is cheap enough that the trade is not worth
making.

**A third-party library** (Socket.IO, SockJS/STOMP, Mercure, Centrifugo) is excluded by issue #70.
The module adds no third-party dependency at all: `spring-services-core` is its only dependency.

## One boundary worth questioning

[`Frame`](src/main/java/com/openelements/spring/base/services/serverevents/Frame.java) and
[`FrameWriter`](src/main/java/com/openelements/spring/base/services/serverevents/FrameWriter.java)
— together about thirty lines — re-model what `SseEmitter.SseEventBuilder` already expresses. That
is a real duplication, and it is deliberate: it keeps `ServerEventConnection` free of every Spring
web type, so the writer loop, the heartbeat, the deadline and the queue-overflow behaviour are
unit-tested without a servlet container, in milliseconds.

Dropping the indirection and writing to `SseEmitter` directly is defensible; the cost is that around
ten tests then need a real server. The trade was made in favour of the fast tests.
