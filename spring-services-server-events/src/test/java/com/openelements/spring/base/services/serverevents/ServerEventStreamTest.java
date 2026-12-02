package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/** Verifies addressing, the connection limits, and what a reconnecting client is handed. */
@DisplayName("ServerEventStream")
class ServerEventStreamTest {

  private final MutableClock clock = new MutableClock();

  private final ServerEventStream stream = stream(4, 1000, 100);

  @Test
  @DisplayName("delivers an addressed event only to the subject it names")
  void deliversAnAddressedEventOnlyToItsSubject() throws InterruptedException {
    try (TestClient first = register("u1");
        TestClient second = register("u2")) {
      stream.deliver(event("u1", "1"));

      assertThat(idOf(first.next())).isEqualTo(cursor(1));
      assertThat(second.hasNothingPending()).isTrue();
    }
  }

  @Test
  @DisplayName("delivers a broadcast to every connected subject")
  void deliversABroadcastToEveryone() throws InterruptedException {
    try (TestClient first = register("u1");
        TestClient second = register("u2")) {
      stream.deliver(broadcast());

      assertThat(idOf(first.next())).isEqualTo(cursor(1));
      assertThat(idOf(second.next())).isEqualTo(cursor(1));
    }
  }

  @Test
  @DisplayName("delivers to every connection of the same subject")
  void deliversToEveryConnectionOfTheSameSubject() throws InterruptedException {
    try (TestClient first = register("u1");
        TestClient second = register("u1")) {
      stream.deliver(event("u1", "1"));

      assertThat(idOf(first.next())).isEqualTo(cursor(1));
      assertThat(idOf(second.next())).isEqualTo(cursor(1));
    }
  }

  @Test
  @DisplayName("buffers an event for a subject that is not connected")
  void buffersAnEventForAnAbsentSubject() {
    stream.deliver(event("u1", "1"));

    final ServerEventStream.PollResult result = stream.poll("u1", new Cursor(stream.epoch(), 0));
    assertThat(result.reset()).isFalse();
    assertThat(result.events()).extracting(ServerEventPayload::id).containsExactly("1");
  }

  @Test
  @DisplayName("numbers delivered events strictly increasingly")
  void numbersDeliveredEventsStrictlyIncreasingly() throws InterruptedException {
    try (TestClient client = register("u1")) {
      stream.deliver(event("u1", "1"));
      stream.deliver(event("u1", "2"));
      stream.deliver(event("u1", "3"));

      assertThat(client.next(3).stream().map(ServerEventStreamTest::idOf))
          .containsExactly(cursor(1), cursor(2), cursor(3));
    }
  }

  @Test
  @DisplayName("hands a reconnecting client exactly what it missed")
  void handsAReconnectingClientWhatItMissed() throws InterruptedException {
    stream.deliver(event("u1", "1"));
    stream.deliver(event("u2", "2"));
    stream.deliver(broadcast());

    try (TestClient client = register("u1", new Cursor(stream.epoch(), 1))) {
      assertThat(client.next(1).stream().map(ServerEventStreamTest::idOf))
          .containsExactly(cursor(3));
      assertThat(client.hasNothingPending()).isTrue();
    }
  }

  @Test
  @DisplayName("tells a client with a cursor from another epoch to resynchronise")
  void resetsAClientFromAnotherEpoch() throws InterruptedException {
    stream.deliver(event("u1", "1"));

    try (TestClient client = register("u1", new Cursor("b1d02e55", 0))) {
      final Frame frame = client.next();

      assertThat(((Frame.Event) frame).name()).isEqualTo(Frame.RESET_EVENT);
      assertThat(idOf(frame)).isEqualTo(cursor(1));
      assertThat(client.hasNothingPending()).isTrue();
    }
  }

  @Test
  @DisplayName("tells a client without a cursor to resynchronise")
  void resetsAClientWithoutACursor() throws InterruptedException {
    try (TestClient client = registerWithoutCursor("u1")) {
      assertThat(((Frame.Event) client.next()).name()).isEqualTo(Frame.RESET_EVENT);
    }
  }

  @Test
  @DisplayName("tells a client whose cursor has been evicted to resynchronise")
  void resetsAClientWhoseCursorWasEvicted() throws InterruptedException {
    final ServerEventStream small = stream(4, 1000, 2);
    small.deliver(event("u1", "1"));
    small.deliver(event("u1", "2"));
    small.deliver(event("u1", "3"));

    try (TestClient client = register(small, "u1", new Cursor(small.epoch(), 0))) {
      assertThat(((Frame.Event) client.next()).name()).isEqualTo(Frame.RESET_EVENT);
    }
  }

  @Test
  @DisplayName("refuses a connection beyond the per-user limit")
  void refusesAConnectionBeyondThePerUserLimit() throws InterruptedException {
    final ServerEventStream limited = stream(2, 1000, 100);
    try (TestClient first = register(limited, "u1", null);
        TestClient second = register(limited, "u1", null)) {
      final ServerEventConnection third = connection("u1", limited);

      assertThat(limited.register(third, null)).isFalse();
      assertThat(limited.openConnections()).isEqualTo(2);
    }
  }

  @Test
  @DisplayName("applies the per-user limit per user")
  void appliesThePerUserLimitPerUser() throws InterruptedException {
    final ServerEventStream limited = stream(1, 1000, 100);
    try (TestClient first = register(limited, "u1", null);
        TestClient second = register(limited, "u2", null)) {
      assertThat(limited.openConnections()).isEqualTo(2);
    }
  }

  @Test
  @DisplayName("refuses a connection beyond the instance limit")
  void refusesAConnectionBeyondTheInstanceLimit() throws InterruptedException {
    final ServerEventStream limited = stream(4, 2, 100);
    try (TestClient first = register(limited, "u1", null);
        TestClient second = register(limited, "u2", null)) {
      assertThat(limited.register(connection("u3", limited), null)).isFalse();
    }
  }

  @Test
  @DisplayName("frees the slot of a connection that ends")
  void freesTheSlotOfAConnectionThatEnds() throws InterruptedException {
    final ServerEventStream limited = stream(1, 1000, 100);
    final TestClient first = register(limited, "u1", null);
    assertThat(limited.register(connection("u1", limited), null)).isFalse();

    first.close();

    assertThat(limited.openConnections()).isZero();
    try (TestClient second = register(limited, "u1", null)) {
      assertThat(limited.openConnections()).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("keeps delivering to a healthy client while another has stopped reading")
  void keepsDeliveringWhileAnotherClientStalls() throws InterruptedException {
    try (TestClient stalled = TestClient.stalled("u1", 1, clock, stream);
        TestClient healthy = register("u2")) {
      stream.register(stalled.connection(), null);

      for (int i = 1; i <= 5; i++) {
        stream.deliver(broadcast());
      }

      assertThat(healthy.next(5).stream().map(ServerEventStreamTest::idOf))
          .containsExactly(cursor(1), cursor(2), cursor(3), cursor(4), cursor(5));
    }
  }

  @Test
  @DisplayName("delivers every event exactly once while clients are connecting")
  void deliversEveryEventExactlyOnceWhileClientsConnect() throws Exception {
    final AtomicBoolean publishing = new AtomicBoolean(true);
    final CountDownLatch started = new CountDownLatch(1);
    final Thread publisher =
        Thread.ofVirtual()
            .start(
                () -> {
                  started.countDown();
                  while (publishing.get()) {
                    stream.deliver(broadcast());
                  }
                });
    assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

    try (TestClient client = register("u1")) {
      final List<Long> received = new ArrayList<>();
      for (int i = 0; i < 50; i++) {
        received.add(sequenceOf(client.next()));
      }
      publishing.set(false);
      publisher.join(Duration.ofSeconds(5));

      assertThat(received).doesNotHaveDuplicates().isSorted();
    } finally {
      publishing.set(false);
      publisher.join(Duration.ofSeconds(5));
    }
  }

  private ServerEventStream stream(final int perUser, final int total, final int replayEvents) {
    return new ServerEventStream(
        new ServerEventsProperties(
            true,
            ServerEventsProperties.DEFAULT_PATH,
            Duration.ofSeconds(20),
            Duration.ofSeconds(3),
            Duration.ofSeconds(10),
            DataSize.ofKilobytes(4),
            Duration.ofHours(1),
            perUser,
            total,
            100,
            new ServerEventsProperties.Replay(replayEvents, Duration.ofMinutes(5))),
        clock);
  }

  /** A client that connects up to date, so nothing is queued ahead of the live events. */
  private TestClient register(final String subject) {
    return register(stream, subject, stream.currentCursor());
  }

  /** A client that connects without a cursor and is therefore told to resynchronise first. */
  private TestClient registerWithoutCursor(final String subject) {
    return register(stream, subject, null);
  }

  private TestClient register(final String subject, final Cursor cursor) {
    return register(stream, subject, cursor);
  }

  private TestClient register(
      final ServerEventStream target, final String subject, final Cursor cursor) {
    final TestClient client = TestClient.draining(subject, clock, target);
    assertThat(target.register(client.connection(), cursor)).isTrue();
    return client;
  }

  private ServerEventConnection connection(final String subject, final ServerEventStream target) {
    return TestClient.stalled(subject, 10, clock, target).connection();
  }

  private ServerEvent event(final String sub, final String objectId) {
    return ServerEvent.toUser(sub, "recording.updated", objectId, clock.instant());
  }

  private ServerEvent broadcast() {
    return ServerEvent.toAll("settings.changed", null, clock.instant());
  }

  private String cursor(final long seq) {
    return new Cursor(stream.epoch(), seq).toString();
  }

  private static String idOf(final Frame frame) {
    return ((Frame.Event) frame).id();
  }

  private static long sequenceOf(final Frame frame) {
    return Cursor.parse(idOf(frame)).orElseThrow().seq();
  }
}
