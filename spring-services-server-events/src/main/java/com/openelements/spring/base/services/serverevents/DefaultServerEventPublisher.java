package com.openelements.spring.base.services.serverevents;

import java.time.Clock;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Builds events, checks what a publisher is allowed to attach, and hands the result to the {@link
 * EventBus}.
 *
 * <p>An oversized delta is an {@link IllegalArgumentException}, not an HTTP error: it is a defect
 * in the application's own code, found where that code runs, long before any client is involved.
 */
public class DefaultServerEventPublisher implements ServerEventPublisher {

  private final EventBus eventBus;

  private final ObjectMapper objectMapper;

  private final Clock clock;

  private final long maxPayloadBytes;

  /**
   * Creates the publisher.
   *
   * @param eventBus the fan-out
   * @param objectMapper measures the serialized size of a delta
   * @param clock stamps {@code occurredAt}
   * @param maxPayloadBytes the largest serialized delta that may be attached
   */
  public DefaultServerEventPublisher(
      final EventBus eventBus,
      final ObjectMapper objectMapper,
      final Clock clock,
      final long maxPayloadBytes) {
    this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    if (maxPayloadBytes < 1) {
      throw new IllegalArgumentException(
          "maxPayloadBytes must be at least 1 but was " + maxPayloadBytes);
    }
    this.maxPayloadBytes = maxPayloadBytes;
  }

  @Override
  public void publish(final String sub, final String type, final @Nullable String id) {
    eventBus.publish(ServerEvent.toUser(sub, type, id, clock.instant()));
  }

  @Override
  public void publish(
      final String sub, final String type, final @Nullable String id, final JsonNode delta) {
    requireWithinLimit(delta);
    eventBus.publish(ServerEvent.toUser(sub, type, id, delta, clock.instant()));
  }

  @Override
  public void publishToAll(final String type, final @Nullable String id) {
    eventBus.publish(ServerEvent.toAll(type, id, clock.instant()));
  }

  @Override
  public void publishToAll(final String type, final @Nullable String id, final JsonNode delta) {
    requireWithinLimit(delta);
    eventBus.publish(ServerEvent.toAll(type, id, delta, clock.instant()));
  }

  private void requireWithinLimit(final JsonNode delta) {
    Objects.requireNonNull(delta, "delta must not be null");
    final int size = objectMapper.writeValueAsBytes(delta).length;
    if (size > maxPayloadBytes) {
      throw new IllegalArgumentException(
          "delta must not exceed "
              + maxPayloadBytes
              + " bytes (openelements.server-events.max-payload) but was "
              + size
              + " bytes");
    }
  }
}
