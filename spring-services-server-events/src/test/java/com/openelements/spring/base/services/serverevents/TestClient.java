package com.openelements.spring.base.services.serverevents;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** A connection with a writer thread behind it, so a test can read what the client would see. */
final class TestClient implements AutoCloseable {

  private final ServerEventConnection connection;

  private final RecordingFrameWriter writer = new RecordingFrameWriter();

  private final Thread thread;

  private TestClient(
      final String subject,
      final int queueCapacity,
      final Clock clock,
      final ServerEventStream stream,
      final boolean draining) {
    this.connection =
        new ServerEventConnection(
            subject,
            queueCapacity,
            Duration.ofHours(1),
            Instant.MAX,
            clock,
            stream::resetFrame);
    this.thread = draining ? Thread.ofVirtual().start(() -> connection.run(writer)) : null;
  }

  /** A client that reads its stream. */
  static TestClient draining(
      final String subject, final Clock clock, final ServerEventStream stream) {
    return new TestClient(subject, 100, clock, stream, true);
  }

  /** A client that has stopped reading, with room for {@code queueCapacity} frames. */
  static TestClient stalled(
      final String subject, final int queueCapacity, final Clock clock, final ServerEventStream stream) {
    return new TestClient(subject, queueCapacity, clock, stream, false);
  }

  ServerEventConnection connection() {
    return connection;
  }

  Frame next() throws InterruptedException {
    return writer.next();
  }

  List<Frame> next(final int count) throws InterruptedException {
    return writer.next(count);
  }

  boolean hasNothingPending() {
    return writer.isEmpty();
  }

  @Override
  public void close() throws InterruptedException {
    connection.close();
    if (thread != null) {
      thread.join(Duration.ofSeconds(5));
    }
  }
}
