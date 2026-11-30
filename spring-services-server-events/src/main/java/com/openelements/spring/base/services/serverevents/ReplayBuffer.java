package com.openelements.spring.base.services.serverevents;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * The events this instance can still hand to a client that was briefly away.
 *
 * <p>One buffer for all recipients, bounded by a count <em>and</em> an age. A per-subject buffer
 * would guarantee every user the full age window, at the price of an unbounded number of buffers
 * and a second code path for broadcasts; one ring is a fixed memory budget and is what lets the
 * polling fallback serve a user who holds no connection at all. The trade-off is that on a busy
 * instance the effective window is shorter than the configured age — raise the event count to widen
 * it again.
 *
 * <p>Every method is synchronised on the buffer. Operations are O(1) amortised except
 * {@link #replaySince(long, String)}, which walks the retained events once.
 */
public class ReplayBuffer {

  private final int maxEvents;

  private final Duration maxAge;

  private final Clock clock;

  private final Deque<StampedServerEvent> events = new ArrayDeque<>();

  private long highWater;

  /**
   * Creates an empty buffer.
   *
   * @param maxEvents how many events are retained at most
   * @param maxAge how long an event is retained
   * @param clock decides what has aged out
   */
  public ReplayBuffer(final int maxEvents, final Duration maxAge, final Clock clock) {
    if (maxEvents < 1) {
      throw new IllegalArgumentException("maxEvents must be at least 1 but was " + maxEvents);
    }
    this.maxAge = Objects.requireNonNull(maxAge, "maxAge must not be null");
    if (maxAge.isZero() || maxAge.isNegative()) {
      throw new IllegalArgumentException("maxAge must be positive but was " + maxAge);
    }
    this.maxEvents = maxEvents;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /**
   * Assigns the next sequence number and retains the event.
   *
   * @param event the event that arrived at this instance
   * @return the stamped event
   */
  public synchronized StampedServerEvent append(final ServerEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    final StampedServerEvent stamped = new StampedServerEvent(++highWater, event);
    events.addLast(stamped);
    prune();
    return stamped;
  }

  /**
   * The newest sequence number this instance has assigned.
   *
   * @return the sequence number, or {@code 0} before the first event
   */
  public synchronized long highWater() {
    return highWater;
  }

  /**
   * The oldest position a client may resume from: one before the oldest retained event, or the
   * high-water mark while nothing is retained.
   *
   * @return the lowest replayable sequence number
   */
  public synchronized long lowWater() {
    prune();
    final StampedServerEvent oldest = events.peekFirst();
    return oldest == null ? highWater : oldest.seq() - 1;
  }

  /**
   * Whether a client at this position can be brought up to date from the buffer.
   *
   * @param seq the client's position
   * @return {@code true} if everything since that position is still retained
   */
  public synchronized boolean isReplayable(final long seq) {
    return seq >= lowWater() && seq <= highWater;
  }

  /**
   * The retained events a subject missed since its position, oldest first.
   *
   * @param seq the client's position; events are returned for sequence numbers above it
   * @param subject the authenticated subject of the connection
   * @return the events addressed to that subject or broadcast, never {@code null}
   */
  public synchronized List<StampedServerEvent> replaySince(final long seq, final String subject) {
    Objects.requireNonNull(subject, "subject must not be null");
    prune();
    final List<StampedServerEvent> missed = new ArrayList<>();
    for (final StampedServerEvent stamped : events) {
      if (stamped.seq() > seq && stamped.event().isAddressedTo(subject)) {
        missed.add(stamped);
      }
    }
    return List.copyOf(missed);
  }

  private void prune() {
    while (events.size() > maxEvents) {
      events.removeFirst();
    }
    final Instant oldestAllowed = clock.instant().minus(maxAge);
    while (!events.isEmpty() && events.peekFirst().event().occurredAt().isBefore(oldestAllowed)) {
      events.removeFirst();
    }
  }
}
