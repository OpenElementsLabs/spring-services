package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.node.JsonNodeFactory;

/** Verifies the validation and the addressing of {@link ServerEvent}. */
@DisplayName("ServerEvent")
class ServerEventTest {

  private static final Instant AT = Instant.parse("2026-11-29T10:00:00Z");

  @Test
  @DisplayName("addresses one subject")
  void addressesOneSubject() {
    final ServerEvent event = ServerEvent.toUser("u1", "recording.updated", "42", AT);

    assertThat(event.sub()).isEqualTo("u1");
    assertThat(event.type()).isEqualTo("recording.updated");
    assertThat(event.objectId()).isEqualTo("42");
    assertThat(event.delta()).isNull();
    assertThat(event.occurredAt()).isEqualTo(AT);
    assertThat(event.isBroadcast()).isFalse();
  }

  @Test
  @DisplayName("addresses everyone when no subject is given")
  void addressesEveryone() {
    final ServerEvent event = ServerEvent.toAll("settings.changed", null, AT);

    assertThat(event.sub()).isNull();
    assertThat(event.isBroadcast()).isTrue();
    assertThat(event.objectId()).isNull();
  }

  @Test
  @DisplayName("carries a delta when one is published")
  void carriesADelta() {
    final var delta = JsonNodeFactory.instance.objectNode().put("name", "new");

    assertThat(ServerEvent.toUser("u1", "recording.updated", "42", delta, AT).delta())
        .isEqualTo(delta);
    assertThat(ServerEvent.toAll("settings.changed", null, delta, AT).delta()).isEqualTo(delta);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "\t"})
  @DisplayName("rejects a blank type")
  void rejectsABlankType(final String type) {
    assertThatThrownBy(() -> ServerEvent.toUser("u1", type, "42", AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("blank");
  }

  @Test
  @DisplayName("rejects a null type")
  void rejectsANullType() {
    assertThatThrownBy(() -> ServerEvent.toUser("u1", null, "42", AT))
        .isInstanceOf(NullPointerException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"oe:config", "oe:reset", "oe:anything", "oe:"})
  @DisplayName("rejects the prefix the transport reserves for itself")
  void rejectsTheReservedPrefix(final String type) {
    assertThatThrownBy(() -> ServerEvent.toUser("u1", type, null, AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("reserved prefix");
    assertThatThrownBy(() -> ServerEvent.toAll(type, null, AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("reserved prefix");
  }

  @Test
  @DisplayName("allows a type that merely starts with the letters of the prefix")
  void allowsATypeThatOnlyLooksReserved() {
    assertThat(ServerEvent.toAll("oeuvre.updated", null, AT).type()).isEqualTo("oeuvre.updated");
  }

  @Test
  @DisplayName("allows an event that names no object")
  void allowsAnEventWithoutAnObjectId() {
    assertThat(ServerEvent.toUser("u1", "inbox.changed", null, AT).objectId()).isNull();
  }

  @Test
  @DisplayName("is addressed to its subject and to nobody else")
  void isAddressedToItsSubject() {
    final ServerEvent addressed = ServerEvent.toUser("u1", "recording.updated", "42", AT);

    assertThat(addressed.isAddressedTo("u1")).isTrue();
    assertThat(addressed.isAddressedTo("u2")).isFalse();
  }

  @Test
  @DisplayName("is addressed to everyone when it is a broadcast")
  void isAddressedToEveryone() {
    final ServerEvent broadcast = ServerEvent.toAll("settings.changed", null, AT);

    assertThat(broadcast.isAddressedTo("u1")).isTrue();
    assertThat(broadcast.isAddressedTo("u2")).isTrue();
  }
}
