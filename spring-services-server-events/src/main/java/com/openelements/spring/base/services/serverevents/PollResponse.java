package com.openelements.spring.base.services.serverevents;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/**
 * The answer of the polling fallback.
 *
 * <p>{@code reset} is present only when it is {@code true}, so the common answer stays the shape an
 * ordinary client expects: events, a cursor, and when to come back.
 *
 * @param reset whether the client must discard what it holds and refetch
 * @param events what the client missed, oldest first
 * @param cursor the position to send on the next poll
 * @param nextPollMs how long to wait before polling again — the server decides
 */
public record PollResponse(
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean reset,
    List<ServerEventPayload> events,
    String cursor,
    long nextPollMs) {

  /** Validates the response. */
  public PollResponse {
    Objects.requireNonNull(events, "events must not be null");
    Objects.requireNonNull(cursor, "cursor must not be null");
    events = List.copyOf(events);
  }
}
