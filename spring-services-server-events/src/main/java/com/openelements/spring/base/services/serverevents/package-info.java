/**
 * One channel from the server to the browser: Server-Sent Events with a polling fallback.
 *
 * <h2>Notify, then fetch</h2>
 *
 * <p>An event carries a signal, not state — {@code {"type":"recording.updated","id":"42"}}. The
 * client reacts by refetching over the application's own REST API, where ETags, compression and
 * above all <em>authorization</em> already work. That is what makes the polling fallback lossless,
 * what keeps this transport out of the application's authorization decisions, and what makes a
 * dropped or reordered signal cost a refetch rather than correctness.
 *
 * <h2>What an application touches</h2>
 *
 * <p>{@link com.openelements.spring.base.services.serverevents.ServerEventPublisher} is the bean to
 * inject. {@link com.openelements.spring.base.services.serverevents.EventBus} is the SPI to replace
 * when the application runs more than one instance. Everything else — the registry, the replay
 * buffer, the connections — is machinery.
 *
 * <h2>Enabling it</h2>
 *
 * <p>Off until {@code openelements.server-events.enabled=true}: the feature opens an HTTP path and
 * holds a thread per connected client, so it must be a deliberate decision rather than something
 * that appears on an upgrade. The endpoints need an authenticated user, which the default filter
 * chain of {@code spring-services-core} already enforces — the module registers no filter chain of
 * its own, and the application must not add these paths to a {@code permitAll()} matcher.
 *
 * <h2>One instance</h2>
 *
 * <p>The shipped {@link com.openelements.spring.base.services.serverevents.InMemoryEventBus} is
 * correct for a <strong>single</strong> instance; the replay buffer and the connection registry are
 * per-instance by nature. With a second instance running and the shipped bus in place, an event
 * published on one of them never reaches the clients connected to the other — which is why the fact
 * is logged at startup. Scaling out means providing an {@code EventBus} over Postgres {@code
 * LISTEN/NOTIFY} or Redis Pub/Sub; cursors stay instance-local, so a client that reconnects
 * elsewhere is simply told to resynchronise.
 *
 * <h2>Personal data</h2>
 *
 * <p>Two things here are personal data, both held <strong>in memory only and never
 * persisted</strong>:
 *
 * <ul>
 *   <li>the subject of every connected user, for the lifetime of the connection. It is what routes
 *       an event to the right person, and there is no less-identifying key available. It is gone
 *       when the connection closes.
 *   <li>the replay buffer, holding subject, type, object id, timestamp and any delta for at most
 *       {@code openelements.server-events.replay.max-age} — five minutes by default — or {@code
 *       replay.max-events} entries, whichever binds first.
 * </ul>
 *
 * <p>The legal basis belongs to the application, not to this library: the signal exists to serve a
 * UI the user is looking at right now, which is also why the retention window is minutes and not
 * configurable to days. A <strong>delta is the one place personal data can accumulate</strong>,
 * because its content comes from the application — minimise what goes in, and note that {@code
 * max-payload} caps the size but says nothing about the sensitivity. There is nothing to erase on a
 * data-subject request: no durable store exists and the longest-lived record expires within the
 * replay window. Nothing about <em>when</em> a user was online is recorded.
 */
@NullMarked
package com.openelements.spring.base.services.serverevents;

import org.jspecify.annotations.NullMarked;
