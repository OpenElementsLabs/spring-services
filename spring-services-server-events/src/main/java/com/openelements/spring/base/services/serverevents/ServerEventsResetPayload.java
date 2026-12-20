package com.openelements.spring.base.services.serverevents;

import java.util.Objects;

/**
 * The {@code oe:reset} event: everything the client holds may be stale, refetch it, and continue
 * from this cursor.
 *
 * @param cursor the position the client is at after the reset
 */
public record ServerEventsResetPayload(String cursor) {

  /** Validates the payload. */
  public ServerEventsResetPayload {
    Objects.requireNonNull(cursor, "cursor must not be null");
  }
}
