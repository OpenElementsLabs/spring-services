package com.openelements.spring.base.services.serverevents;

import java.util.Objects;
import java.util.Optional;

/**
 * A client's position in the stream of one instance: {@code {epoch}-{seq}}.
 *
 * <p>The epoch identifies the instance <em>and</em> the run — it is generated when the stream bean
 * is created. A cursor therefore validates itself: a client that reconnects to another instance, or
 * to the same one after a restart, presents a foreign epoch, the server cannot replay it and
 * answers with a reset. No coordination between instances is needed for that to be correct.
 *
 * @param epoch the instance epoch, hexadecimal and free of hyphens
 * @param seq the sequence number assigned by that instance
 */
public record Cursor(String epoch, long seq) {

  /**
   * Validates the epoch so that {@link #parse(String)} is the exact inverse of {@link #toString()}.
   */
  public Cursor {
    Objects.requireNonNull(epoch, "epoch must not be null");
    if (epoch.isBlank() || epoch.indexOf('-') >= 0) {
      throw new IllegalArgumentException(
          "epoch must not be blank or contain '-' but was '" + epoch + "'");
    }
    if (seq < 0) {
      throw new IllegalArgumentException("seq must not be negative but was " + seq);
    }
  }

  /**
   * Parses a cursor as sent in {@code Last-Event-ID} or the {@code cursor} query parameter.
   *
   * <p>Anything unparseable yields an empty result rather than an error: the caller's answer to a
   * garbled cursor is the same as to an expired one — tell the client to resynchronise.
   *
   * @param value the raw value, may be {@code null}
   * @return the cursor, or empty if the value is absent or not a cursor
   */
  public static Optional<Cursor> parse(final String value) {
    if (value == null) {
      return Optional.empty();
    }
    final int separator = value.indexOf('-');
    if (separator <= 0 || separator == value.length() - 1) {
      return Optional.empty();
    }
    final String epoch = value.substring(0, separator);
    try {
      final long seq = Long.parseLong(value.substring(separator + 1));
      if (seq < 0) {
        return Optional.empty();
      }
      return Optional.of(new Cursor(epoch, seq));
    } catch (final NumberFormatException e) {
      return Optional.empty();
    }
  }

  @Override
  public String toString() {
    return epoch + "-" + seq;
  }
}
