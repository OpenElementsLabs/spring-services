package com.openelements.spring.base.services.serverevents;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Everything this instance knows about its own stream: the epoch it hands out cursors under, the
 * replay buffer, and which connection belongs to which subject.
 *
 * <h2>Why registration and delivery share one lock</h2>
 *
 * <p>A connection must receive every event exactly once — no duplicate between the replay and the
 * live queue, and no gap between them. Both paths therefore take the same lock for the step that
 * decides the boundary: delivery for "assign a sequence number and snapshot the current
 * connections", registration for "look at the buffer and join the registry". Whichever gets there
 * first, the outcome is unambiguous. If registration wins, the connection is in the snapshot and
 * gets the event live, while the replay it computed ended below it. If delivery wins, the event is
 * already in the buffer and the replay includes it, while the snapshot did not contain the
 * connection. The frames themselves are handed out afterwards, so no socket is written under the
 * lock.
 */
public class ServerEventStream {

  private static final Logger LOG = LoggerFactory.getLogger(ServerEventStream.class);

  private final String epoch;

  private final ReplayBuffer buffer;

  private final int maxConnectionsPerUser;

  private final int maxConnections;

  private final Object lock = new Object();

  private final Map<String, Set<ServerEventConnection>> connectionsBySubject = new HashMap<>();

  private int openConnections;

  /**
   * Creates a stream with a fresh epoch.
   *
   * @param properties the configuration
   * @param clock ages out replay entries
   */
  public ServerEventStream(final ServerEventsProperties properties, final Clock clock) {
    Objects.requireNonNull(properties, "properties must not be null");
    this.epoch = Long.toHexString(ThreadLocalRandom.current().nextLong() >>> 1);
    this.buffer =
        new ReplayBuffer(properties.replay().maxEvents(), properties.replay().maxAge(), clock);
    this.maxConnectionsPerUser = properties.maxConnectionsPerUser();
    this.maxConnections = properties.maxConnections();
  }

  /**
   * The identifier of this instance and run. A cursor from a different epoch cannot be replayed.
   *
   * @return the epoch
   */
  public String epoch() {
    return epoch;
  }

  /**
   * The position a client that is fully up to date holds.
   *
   * @return the current cursor
   */
  public Cursor currentCursor() {
    synchronized (lock) {
      return new Cursor(epoch, buffer.highWater());
    }
  }

  /**
   * Takes an event that arrived at this instance: stamps it, retains it for the replay window and
   * hands it to the connections it is addressed to. Subscribed to the {@link EventBus}.
   *
   * @param event the event
   */
  public void deliver(final ServerEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    final StampedServerEvent stamped;
    final List<ServerEventConnection> targets = new ArrayList<>();
    synchronized (lock) {
      stamped = buffer.append(event);
      if (event.isBroadcast()) {
        connectionsBySubject.values().forEach(targets::addAll);
      } else {
        targets.addAll(connectionsBySubject.getOrDefault(event.sub(), Set.of()));
      }
    }
    if (targets.isEmpty()) {
      return;
    }
    final Frame frame = toFrame(stamped);
    for (final ServerEventConnection connection : targets) {
      connection.enqueue(frame);
    }
  }

  /**
   * Admits a connection and queues what it missed.
   *
   * <p>On success the connection holds either the events since its cursor or a single
   * {@code oe:reset}, and is registered for live delivery.
   *
   * @param connection the connection
   * @param cursor where the client left off, or {@code null} if it did not say
   * @return {@code true} if the connection was admitted, {@code false} if a limit is exhausted
   */
  public boolean register(final ServerEventConnection connection, final @Nullable Cursor cursor) {
    Objects.requireNonNull(connection, "connection must not be null");
    final String subject = connection.subject();
    synchronized (lock) {
      if (openConnections >= maxConnections) {
        LOG.warn(
            "Refused a server-event connection for subject {}: the instance limit of {} is reached",
            subject,
            maxConnections);
        return false;
      }
      final Set<ServerEventConnection> existing = connectionsBySubject.get(subject);
      if (existing != null && existing.size() >= maxConnectionsPerUser) {
        LOG.warn(
            "Refused a server-event connection for subject {}: the per-user limit of {} is reached",
            subject,
            maxConnectionsPerUser);
        return false;
      }
      enqueueBacklog(connection, cursor, subject);
      connectionsBySubject.computeIfAbsent(subject, key -> new HashSet<>()).add(connection);
      openConnections++;
      connection.onClose(() -> deregister(connection));
    }
    return true;
  }

  /**
   * Releases a connection and its slot. Safe to call more than once.
   *
   * @param connection the connection
   */
  public void deregister(final ServerEventConnection connection) {
    Objects.requireNonNull(connection, "connection must not be null");
    synchronized (lock) {
      final Set<ServerEventConnection> existing = connectionsBySubject.get(connection.subject());
      if (existing == null || !existing.remove(connection)) {
        return;
      }
      if (existing.isEmpty()) {
        connectionsBySubject.remove(connection.subject());
      }
      openConnections--;
    }
  }

  /**
   * Answers a poll: the events the subject missed, or the instruction to resynchronise.
   *
   * @param subject the authenticated subject
   * @param cursor where the client left off, or {@code null} if it did not say
   * @return what the client missed and where it now stands
   */
  public PollResult poll(final String subject, final @Nullable Cursor cursor) {
    Objects.requireNonNull(subject, "subject must not be null");
    synchronized (lock) {
      final Cursor position = new Cursor(epoch, buffer.highWater());
      if (!isReplayable(cursor)) {
        return new PollResult(true, List.of(), position);
      }
      final List<ServerEventPayload> missed =
          buffer.replaySince(cursor.seq(), subject).stream()
              .map(stamped -> ServerEventPayload.of(stamped.event()))
              .toList();
      return new PollResult(false, missed, position);
    }
  }

  /**
   * How many connections this instance currently holds.
   *
   * @return the number of open connections
   */
  public int openConnections() {
    synchronized (lock) {
      return openConnections;
    }
  }

  /**
   * The frame that tells a client to discard what it holds, carrying the position it continues
   * from.
   *
   * @return the reset frame
   */
  public Frame resetFrame() {
    final String position = currentCursor().toString();
    return new Frame.Event(position, Frame.RESET_EVENT, new ServerEventsResetPayload(position));
  }

  /** Must be called while holding the lock. */
  private void enqueueBacklog(
      final ServerEventConnection connection, final @Nullable Cursor cursor, final String subject) {
    if (!isReplayable(cursor)) {
      final String position = new Cursor(epoch, buffer.highWater()).toString();
      connection.enqueue(
          new Frame.Event(position, Frame.RESET_EVENT, new ServerEventsResetPayload(position)));
      return;
    }
    for (final StampedServerEvent stamped : buffer.replaySince(cursor.seq(), subject)) {
      connection.enqueue(toFrame(stamped));
    }
  }

  /** Must be called while holding the lock. */
  private boolean isReplayable(final @Nullable Cursor cursor) {
    return cursor != null && cursor.epoch().equals(epoch) && buffer.isReplayable(cursor.seq());
  }

  private Frame toFrame(final StampedServerEvent stamped) {
    return new Frame.Event(
        new Cursor(epoch, stamped.seq()).toString(),
        stamped.event().type(),
        ServerEventPayload.of(stamped.event()));
  }

  /**
   * What a poll found.
   *
   * @param reset whether the client must refetch everything
   * @param events what it missed, empty on a reset
   * @param cursor the position it now holds
   */
  public record PollResult(boolean reset, List<ServerEventPayload> events, Cursor cursor) {

    /** Validates the result. */
    public PollResult {
      Objects.requireNonNull(events, "events must not be null");
      Objects.requireNonNull(cursor, "cursor must not be null");
      events = List.copyOf(events);
    }
  }
}
