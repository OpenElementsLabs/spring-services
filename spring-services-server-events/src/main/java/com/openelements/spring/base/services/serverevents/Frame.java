package com.openelements.spring.base.services.serverevents;

import java.time.Duration;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One thing to write onto an open stream. Kept free of any Spring web type so that the connection
 * logic can be exercised without a servlet container.
 */
public sealed interface Frame {

  /** The event name of the connect-time configuration event. */
  String CONFIG_EVENT = "oe:config";

  /** The event name that tells a client to discard what it has and refetch. */
  String RESET_EVENT = "oe:reset";

  /** The text of the keep-alive comment. */
  String HEARTBEAT_TEXT = "ping";

  /**
   * A comment line. Keeps proxies from closing an idle stream and leaves {@code lastEventId} alone.
   *
   * @param text the comment body
   */
  record Comment(String text) implements Frame {

    /** Validates the comment. */
    public Comment {
      Objects.requireNonNull(text, "text must not be null");
    }
  }

  /**
   * The reconnect delay the browser should use. Sent once, on connect.
   *
   * @param value the delay
   */
  record Retry(Duration value) implements Frame {

    /** Validates the delay. */
    public Retry {
      Objects.requireNonNull(value, "value must not be null");
    }
  }

  /**
   * A dispatched event.
   *
   * @param id the stream cursor, written as the SSE {@code id:} field, or {@code null} to leave the
   *     client's position unchanged
   * @param name the SSE {@code event:} field
   * @param data the payload, serialized by the writer
   */
  record Event(@Nullable String id, String name, Object data) implements Frame {

    /** Validates the event. */
    public Event {
      Objects.requireNonNull(name, "name must not be null");
      Objects.requireNonNull(data, "data must not be null");
    }
  }

  /** The sentinel that ends the writer loop. */
  record Close() implements Frame {}

  /** The keep-alive comment. */
  Frame HEARTBEAT = new Comment(HEARTBEAT_TEXT);
}
