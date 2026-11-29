package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Verifies the writer loop: ordering, heartbeats, the deadline and what a full queue does. */
@DisplayName("ServerEventConnection")
class ServerEventConnectionTest {

  private static final Duration HEARTBEAT = Duration.ofMillis(50);

  private static final Instant FAR_FUTURE = MutableClock.START.plus(Duration.ofHours(1));

  private final MutableClock clock = new MutableClock();

  private final RecordingFrameWriter writer = new RecordingFrameWriter();

  private Thread writerThread;

  private ServerEventConnection connection;

  @AfterEach
  void stopWriter() throws InterruptedException {
    if (connection != null) {
      connection.close();
    }
    if (writerThread != null) {
      assertThat(writerThread.join(Duration.ofSeconds(5)))
          .as("the writer thread should have ended")
          .isTrue();
    }
  }

  @Test
  @DisplayName("writes queued frames in the order they were queued")
  void writesFramesInOrder() throws InterruptedException {
    final ServerEventConnection connection = connection(10, FAR_FUTURE);
    connection.enqueue(event("1"));
    connection.enqueue(event("2"));
    start(connection);

    assertThat(writer.next(2)).extracting(frame -> ((Frame.Event) frame).id()).containsExactly("1", "2");
  }

  @Test
  @DisplayName("discards the backlog and asks the client to resynchronise when the queue is full")
  void resetsWhenTheQueueIsFull() throws InterruptedException {
    final ServerEventConnection connection = connection(2, FAR_FUTURE);

    connection.enqueue(event("1"));
    connection.enqueue(event("2"));
    connection.enqueue(event("3"));

    start(connection);
    final Frame frame = writer.next();
    assertThat(frame).isInstanceOf(Frame.Event.class);
    assertThat(((Frame.Event) frame).name()).isEqualTo(Frame.RESET_EVENT);
    assertThat(connection.isActive()).as("the connection stays open after a reset").isTrue();
  }

  @Test
  @DisplayName("writes a heartbeat while the stream is idle")
  void writesAHeartbeatWhileIdle() throws InterruptedException {
    final ServerEventConnection connection = connection(10, FAR_FUTURE);
    start(connection);

    assertThat(writer.next()).isEqualTo(Frame.HEARTBEAT);
  }

  @Test
  @DisplayName("writes no heartbeat while events are flowing")
  void writesNoHeartbeatWhileEventsAreFlowing() throws InterruptedException {
    final ServerEventConnection connection = connection(10, FAR_FUTURE);
    connection.enqueue(event("1"));
    start(connection);

    assertThat(writer.next()).isInstanceOf(Frame.Event.class);
  }

  @Test
  @DisplayName("ends the stream when the deadline has already passed")
  void endsTheStreamWhenTheDeadlineHasPassed() throws InterruptedException {
    final ServerEventConnection connection = connection(10, MutableClock.START);
    connection.enqueue(event("1"));

    start(connection);

    writer.awaitCompletion();
    assertThat(writer.isEmpty()).as("nothing is written after the deadline").isTrue();
    assertThat(connection.isActive()).isFalse();
  }

  @Test
  @DisplayName("ends the stream once the deadline is reached")
  void endsTheStreamWhenTheDeadlineIsReached() throws InterruptedException {
    final ServerEventConnection connection = connection(10, MutableClock.START.plusSeconds(60));
    start(connection);
    assertThat(writer.next()).isEqualTo(Frame.HEARTBEAT);

    clock.advance(Duration.ofSeconds(61));

    writer.awaitCompletion();
    assertThat(connection.isActive()).isFalse();
  }

  @Test
  @DisplayName("ends the connection when the client is gone")
  void endsTheConnectionWhenTheClientIsGone() throws InterruptedException {
    final ServerEventConnection connection = connection(10, FAR_FUTURE);
    final CountDownLatch deregistered = new CountDownLatch(1);
    connection.onClose(deregistered::countDown);
    writer.failWrites();
    connection.enqueue(event("1"));

    start(connection);

    assertThat(deregistered.await(5, TimeUnit.SECONDS)).isTrue();
    writer.awaitCompletion();
    assertThat(connection.isActive()).isFalse();
  }

  @Test
  @DisplayName("ends the writer when the connection is closed")
  void endsTheWriterWhenClosed() throws InterruptedException {
    final ServerEventConnection connection = connection(10, FAR_FUTURE);
    start(connection);

    connection.close();

    writer.awaitCompletion();
    assertThat(connection.isActive()).isFalse();
  }

  @Test
  @DisplayName("accepts no further frames once closed")
  void acceptsNoFurtherFramesOnceClosed() throws InterruptedException {
    final ServerEventConnection connection = connection(10, FAR_FUTURE);
    connection.close();

    connection.enqueue(event("1"));

    start(connection);
    writer.awaitCompletion();
    assertThat(writer.isEmpty()).isTrue();
  }

  @Test
  @DisplayName("runs the close callback exactly once")
  void runsTheCloseCallbackOnce() {
    final ServerEventConnection connection = connection(10, FAR_FUTURE);
    final CountDownLatch closed = new CountDownLatch(1);
    connection.onClose(closed::countDown);

    connection.close();
    connection.close();

    assertThat(closed.getCount()).isZero();
  }

  private ServerEventConnection connection(final int capacity, final Instant deadline) {
    connection =
        new ServerEventConnection(
            "u1",
            capacity,
            HEARTBEAT,
            deadline,
            clock,
            () ->
                new Frame.Event(
                    "reset", Frame.RESET_EVENT, new ServerEventsResetPayload("reset")));
    return connection;
  }

  private void start(final ServerEventConnection connection) {
    writerThread = Thread.ofVirtual().start(() -> connection.run(writer));
  }

  private static Frame event(final String id) {
    return new Frame.Event(
        id,
        "recording.updated",
        new ServerEventPayload("recording.updated", id, MutableClock.START, null));
  }
}
