package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Verifies what the instance can still replay, and to whom. */
@DisplayName("ReplayBuffer")
class ReplayBufferTest {

  private static final Duration MAX_AGE = Duration.ofMinutes(5);

  private final MutableClock clock = new MutableClock();

  private final ReplayBuffer buffer = new ReplayBuffer(100, MAX_AGE, clock);

  @Test
  @DisplayName("numbers events from one upwards, strictly increasing")
  void numbersEventsStrictlyIncreasing() {
    assertThat(append("u1").seq()).isEqualTo(1);
    assertThat(append("u1").seq()).isEqualTo(2);
    assertThat(append("u2").seq()).isEqualTo(3);
    assertThat(buffer.highWater()).isEqualTo(3);
  }

  @Test
  @DisplayName("starts empty at position zero")
  void startsEmptyAtPositionZero() {
    assertThat(buffer.highWater()).isZero();
    assertThat(buffer.lowWater()).isZero();
    assertThat(buffer.isReplayable(0)).isTrue();
    assertThat(buffer.replaySince(0, "u1")).isEmpty();
  }

  @Test
  @DisplayName("replays only what the subject is addressed by")
  void replaysOnlyWhatTheSubjectIsAddressedBy() {
    append("u1");
    append("u2");
    appendBroadcast();

    assertThat(seqs(buffer.replaySince(0, "u1"))).containsExactly(1L, 3L);
    assertThat(seqs(buffer.replaySince(0, "u2"))).containsExactly(2L, 3L);
    assertThat(seqs(buffer.replaySince(0, "u3"))).containsExactly(3L);
  }

  @Test
  @DisplayName("replays nothing for a client that is up to date")
  void replaysNothingForAClientThatIsUpToDate() {
    append("u1");
    append("u1");

    assertThat(buffer.isReplayable(2)).isTrue();
    assertThat(buffer.replaySince(2, "u1")).isEmpty();
  }

  @Test
  @DisplayName("cannot replay a position it never handed out")
  void cannotReplayAPositionFromTheFuture() {
    append("u1");

    assertThat(buffer.isReplayable(9999)).isFalse();
  }

  @Test
  @DisplayName("evicts the oldest events once the count is exceeded")
  void evictsByCount() {
    final ReplayBuffer small = new ReplayBuffer(3, MAX_AGE, clock);
    for (int i = 0; i < 4; i++) {
      small.append(
          ServerEvent.toUser("u1", "recording.updated", String.valueOf(i), clock.instant()));
    }

    assertThat(small.highWater()).isEqualTo(4);
    assertThat(small.lowWater()).isEqualTo(1);
    assertThat(small.isReplayable(0)).isFalse();
    assertThat(small.isReplayable(1)).isTrue();
    assertThat(seqs(small.replaySince(1, "u1"))).containsExactly(2L, 3L, 4L);
  }

  @Test
  @DisplayName("evicts events once they are older than the configured age")
  void evictsByAge() {
    append("u1");
    append("u1");

    clock.advance(MAX_AGE.plusMinutes(1));

    assertThat(buffer.lowWater()).isEqualTo(2);
    assertThat(buffer.highWater()).isEqualTo(2);
    assertThat(buffer.isReplayable(1)).isFalse();
    assertThat(buffer.isReplayable(2)).isTrue();
    assertThat(buffer.replaySince(2, "u1")).isEmpty();
  }

  @Test
  @DisplayName("keeps an event that is exactly at the age limit")
  void keepsAnEventExactlyAtTheAgeLimit() {
    append("u1");

    clock.advance(MAX_AGE);

    assertThat(buffer.isReplayable(0)).isTrue();
    assertThat(seqs(buffer.replaySince(0, "u1"))).containsExactly(1L);
  }

  @Test
  @DisplayName("applies whichever bound binds first")
  void appliesWhicheverBoundBindsFirst() {
    final ReplayBuffer small = new ReplayBuffer(100, MAX_AGE, clock);
    for (int i = 0; i < 500; i++) {
      small.append(
          ServerEvent.toUser("u1", "recording.updated", String.valueOf(i), clock.instant()));
    }

    assertThat(small.highWater()).isEqualTo(500);
    assertThat(small.lowWater()).isEqualTo(400);
    assertThat(small.replaySince(400, "u1")).hasSize(100);
  }

  private StampedServerEvent append(final String sub) {
    return buffer.append(ServerEvent.toUser(sub, "recording.updated", "42", clock.instant()));
  }

  private void appendBroadcast() {
    buffer.append(ServerEvent.toAll("settings.changed", null, clock.instant()));
  }

  private static List<Long> seqs(final List<StampedServerEvent> events) {
    return events.stream().map(StampedServerEvent::seq).toList();
  }
}
