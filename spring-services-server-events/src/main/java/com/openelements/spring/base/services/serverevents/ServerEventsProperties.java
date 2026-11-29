package com.openelements.spring.base.services.serverevents;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Configuration of the server-events transport, bound from {@code openelements.server-events.*}.
 *
 * <p>The feature is off until {@link #enabled()} is set. It opens an HTTP path and holds one thread
 * per connected client, so it must be a deliberate decision of the application rather than something
 * that appears on an upgrade of {@code spring-services-all}.
 *
 * @param enabled whether the transport is active at all
 * @param path the path of the stream; the polling fallback is served at {@code path + "/poll"}
 * @param heartbeatInterval how long a stream may stay idle before a comment line is written to keep
 *     proxies from closing it
 * @param retry the reconnect delay handed to the browser in the {@code retry:} field
 * @param pollInterval the delay the polling fallback reports as {@code nextPollMs}; the server
 *     dictates it so the interval is not configured twice
 * @param maxPayload the largest serialized delta a publisher may attach. Kept at 4 KB even though
 *     nothing shipped here has that limit: it is the budget a Postgres {@code NOTIFY}-based event
 *     bus has to live inside, and allowing more now would make that implementation a breaking change
 * @param maxDuration the longest a stream may stay open when its token carries no {@code exp}; a
 *     token with an expiry closes the stream earlier
 * @param maxConnectionsPerUser how many concurrent streams one subject may hold. The default of 4
 *     covers the browser fallback that opens one connection per tab
 * @param maxConnections how many concurrent streams this instance serves in total
 * @param queueCapacity how many frames may wait for one client before its queue is cleared and the
 *     client is told to resynchronise
 * @param replay the bounds of the replay buffer
 */
@ConfigurationProperties(prefix = "openelements.server-events")
public record ServerEventsProperties(
    @DefaultValue("false") boolean enabled,
    @DefaultValue(DEFAULT_PATH) String path,
    @DefaultValue("20s") Duration heartbeatInterval,
    @DefaultValue("3s") Duration retry,
    @DefaultValue("10s") Duration pollInterval,
    @DefaultValue("4KB") DataSize maxPayload,
    @DefaultValue("1h") Duration maxDuration,
    @DefaultValue("4") int maxConnectionsPerUser,
    @DefaultValue("1000") int maxConnections,
    @DefaultValue("100") int queueCapacity,
    @DefaultValue Replay replay) {

  /** The path of the stream when {@code openelements.server-events.path} is unset. */
  public static final String DEFAULT_PATH = "/api/events";

  /** Rejects values that would make the transport behave in ways it cannot explain to a client. */
  public ServerEventsProperties {
    requirePositive(heartbeatInterval, "heartbeat-interval");
    requirePositive(retry, "retry");
    requirePositive(pollInterval, "poll-interval");
    requirePositive(maxDuration, "max-duration");
    requireAtLeastOne(maxConnectionsPerUser, "max-connections-per-user");
    requireAtLeastOne(maxConnections, "max-connections");
    requireAtLeastOne(queueCapacity, "queue-capacity");
    if (maxPayload.toBytes() <= 0) {
      throw new IllegalArgumentException("openelements.server-events.max-payload must be positive");
    }
  }

  /**
   * The path of the polling fallback.
   *
   * @return {@link #path()} with {@code /poll} appended
   */
  public String pollPath() {
    return path + "/poll";
  }

  private static void requirePositive(final Duration value, final String name) {
    if (value.isZero() || value.isNegative()) {
      throw new IllegalArgumentException("openelements.server-events." + name + " must be positive");
    }
  }

  private static void requireAtLeastOne(final int value, final String name) {
    if (value < 1) {
      throw new IllegalArgumentException("openelements.server-events." + name + " must be at least 1");
    }
  }

  /**
   * Bounds of the in-memory replay buffer. Whichever bound binds first wins, so on a busy instance
   * the effective window is shorter than {@link #maxAge()} — the cure is a larger
   * {@link #maxEvents()}.
   *
   * @param maxEvents how many events are retained across all recipients
   * @param maxAge how long an event is retained
   */
  public record Replay(@DefaultValue("100") int maxEvents, @DefaultValue("5m") Duration maxAge) {

    /** Rejects bounds that would make the buffer useless or unbounded. */
    public Replay {
      requireAtLeastOne(maxEvents, "replay.max-events");
      requirePositive(maxAge, "replay.max-age");
    }
  }
}
