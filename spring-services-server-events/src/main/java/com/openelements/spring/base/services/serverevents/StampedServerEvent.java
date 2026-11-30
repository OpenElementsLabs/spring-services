package com.openelements.spring.base.services.serverevents;

import java.util.Objects;

/**
 * An event with the sequence number the receiving instance gave it.
 *
 * <p>Sequence numbers are assigned on arrival, not by the publisher. That keeps {@link EventBus}
 * implementations free of any sequencing contract — an implementor only has to deliver events, not
 * number them — and it is what lets each instance hand out cursors that only it has to understand.
 *
 * @param seq the instance-local sequence number, strictly increasing
 * @param event the event
 */
public record StampedServerEvent(long seq, ServerEvent event) {

  /** Validates the stamp. */
  public StampedServerEvent {
    Objects.requireNonNull(event, "event must not be null");
    if (seq < 1) {
      throw new IllegalArgumentException("seq must be at least 1 but was " + seq);
    }
  }
}
