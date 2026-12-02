package com.openelements.spring.base.services.serverevents;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * What a client sees in the {@code data} of an event, on the stream and in a poll response alike.
 *
 * <p>The field is called {@code id} here, not {@code objectId}: on the wire the stream cursor lives
 * in the SSE {@code id:} field, a different namespace, so there is nothing to disambiguate.
 *
 * @param type the kind of change
 * @param id the id of what changed, omitted when the signal names no single object
 * @param at when the change happened
 * @param delta the payload, omitted when the publisher attached none
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ServerEventPayload(
    String type, @Nullable String id, Instant at, @Nullable JsonNode delta) {

  /** Validates the payload. */
  public ServerEventPayload {
    Objects.requireNonNull(type, "type must not be null");
    Objects.requireNonNull(at, "at must not be null");
  }

  /**
   * The wire form of an event.
   *
   * @param event the event
   * @return the payload
   */
  public static ServerEventPayload of(final ServerEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    return new ServerEventPayload(
        event.type(), event.objectId(), event.occurredAt(), event.delta());
  }
}
