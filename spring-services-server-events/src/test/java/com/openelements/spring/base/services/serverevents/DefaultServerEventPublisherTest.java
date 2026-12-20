package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/** Verifies what a publisher may hand to the transport, and what reaches the bus. */
@DisplayName("DefaultServerEventPublisher")
class DefaultServerEventPublisherTest {

  private static final int MAX_PAYLOAD = 4096;

  private final List<ServerEvent> published = new ArrayList<>();

  private final MutableClock clock = new MutableClock();

  private final EventBus bus =
      new EventBus() {
        @Override
        public void publish(final ServerEvent event) {
          published.add(event);
        }

        @Override
        public void subscribe(final java.util.function.Consumer<ServerEvent> localDelivery) {
          throw new UnsupportedOperationException("not needed in this test");
        }
      };

  private final ServerEventPublisher publisher =
      new DefaultServerEventPublisher(bus, JsonMapper.builder().build(), clock, MAX_PAYLOAD);

  @Test
  @DisplayName("publishes a signal to one user")
  void publishesASignalToOneUser() {
    publisher.publish("u1", "recording.updated", "42");

    assertThat(published)
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.sub()).isEqualTo("u1");
              assertThat(event.type()).isEqualTo("recording.updated");
              assertThat(event.objectId()).isEqualTo("42");
              assertThat(event.delta()).isNull();
              assertThat(event.occurredAt()).isEqualTo(MutableClock.START);
            });
  }

  @Test
  @DisplayName("publishes a signal to everyone")
  void publishesASignalToEveryone() {
    publisher.publishToAll("settings.changed", null);

    assertThat(published)
        .singleElement()
        .satisfies(event -> assertThat(event.isBroadcast()).isTrue());
  }

  @Test
  @DisplayName("publishes a delta to one user and to everyone")
  void publishesADelta() {
    final JsonNode delta = JsonNodeFactory.instance.objectNode().put("name", "new");

    publisher.publish("u1", "recording.updated", "42", delta);
    publisher.publishToAll("settings.changed", null, delta);

    assertThat(published).extracting(ServerEvent::delta).containsExactly(delta, delta);
  }

  @Test
  @DisplayName("accepts a delta of exactly the configured limit")
  void acceptsADeltaOfExactlyTheLimit() {
    final JsonNode delta = deltaOfSerializedSize(MAX_PAYLOAD);

    publisher.publish("u1", "recording.updated", "42", delta);

    assertThat(published).hasSize(1);
  }

  @Test
  @DisplayName("rejects a delta above the configured limit and publishes nothing")
  void rejectsAnOversizedDelta() {
    final JsonNode delta = deltaOfSerializedSize(MAX_PAYLOAD + 1);

    assertThatThrownBy(() -> publisher.publish("u1", "recording.updated", "42", delta))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(String.valueOf(MAX_PAYLOAD))
        .hasMessageContaining(String.valueOf(MAX_PAYLOAD + 1));
    assertThatThrownBy(() -> publisher.publishToAll("settings.changed", null, delta))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(published).isEmpty();
  }

  @Test
  @DisplayName("publishes nothing when the type is invalid")
  void publishesNothingWhenTheTypeIsInvalid() {
    assertThatThrownBy(() -> publisher.publish("u1", "oe:config", "42"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> publisher.publishToAll(" ", null))
        .isInstanceOf(IllegalArgumentException.class);

    assertThat(published).isEmpty();
  }

  /** {@code {"v":"xxx…"}} — eight characters of envelope plus the padding. */
  private static JsonNode deltaOfSerializedSize(final int size) {
    final JsonNode delta = JsonNodeFactory.instance.objectNode().put("v", "x".repeat(size - 8));
    assertThat(JsonMapper.builder().build().writeValueAsBytes(delta)).hasSize(size);
    return delta;
  }
}
