package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies that a cursor survives the round trip to a client and back. */
@DisplayName("Cursor")
class CursorTest {

  @Test
  @DisplayName("renders as {epoch}-{seq}")
  void rendersAsEpochAndSequence() {
    assertThat(new Cursor("7f3c9a21", 412)).hasToString("7f3c9a21-412");
  }

  @Test
  @DisplayName("parses what it renders")
  void parsesWhatItRenders() {
    final Cursor cursor = new Cursor("7f3c9a21", 412);

    assertThat(Cursor.parse(cursor.toString())).contains(cursor);
  }

  @Test
  @DisplayName("parses the position before the first event")
  void parsesTheInitialPosition() {
    assertThat(Cursor.parse("7f3c9a21-0")).contains(new Cursor("7f3c9a21", 0));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        "garbage",
        "7f3c9a21",
        "abc-xyz",
        "-5",
        "7f3c9a21-",
        "7f3c9a21-x",
        "7f3c9a21--1"
      })
  @DisplayName("treats anything unparseable as absent rather than as an error")
  void treatsUnparseableInputAsAbsent(final String value) {
    assertThat(Cursor.parse(value)).isEmpty();
  }

  @Test
  @DisplayName("rejects an epoch that would make the rendering ambiguous")
  void rejectsAnAmbiguousEpoch() {
    assertThatThrownBy(() -> new Cursor("7f3c-9a21", 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Cursor(" ", 1)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("rejects a negative sequence number")
  void rejectsANegativeSequenceNumber() {
    assertThatThrownBy(() -> new Cursor("7f3c9a21", -1))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
