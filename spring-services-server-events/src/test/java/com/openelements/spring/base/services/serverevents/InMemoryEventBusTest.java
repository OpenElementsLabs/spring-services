package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Verifies the fan-out of the single-instance event bus. */
@DisplayName("InMemoryEventBus")
class InMemoryEventBusTest {

  private static final ServerEvent EVENT =
      ServerEvent.toUser("u1", "recording.updated", "42", Instant.parse("2026-11-29T10:00:00Z"));

  private final InMemoryEventBus bus = new InMemoryEventBus();

  @Test
  @DisplayName("hands every event to every subscriber exactly once")
  void handsEveryEventToEverySubscriber() {
    final List<ServerEvent> first = new ArrayList<>();
    final List<ServerEvent> second = new ArrayList<>();
    bus.subscribe(first::add);
    bus.subscribe(second::add);

    bus.publish(EVENT);

    assertThat(first).containsExactly(EVENT);
    assertThat(second).containsExactly(EVENT);
  }

  @Test
  @DisplayName("accepts an event that nobody listens for")
  void acceptsAnEventNobodyListensFor() {
    assertThatCode(() -> bus.publish(EVENT)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("keeps delivering after a subscriber fails")
  void keepsDeliveringAfterASubscriberFails() {
    final List<ServerEvent> received = new ArrayList<>();
    bus.subscribe(
        event -> {
          throw new IllegalStateException("this subscriber is broken");
        });
    bus.subscribe(received::add);

    bus.publish(EVENT);

    assertThat(received).containsExactly(EVENT);
  }
}
