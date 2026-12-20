package com.openelements.spring.base.services.serverevents;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One connected client: a bounded queue and the single thread that drains it onto the response.
 *
 * <p>Delivery never writes to a socket directly — a publisher hands frames to the queue and
 * returns, so a client that has stopped reading cannot stall the thread that published the event.
 *
 * <p>The same thread also handles the two things that would otherwise need a scheduler. It waits on
 * the queue for at most the heartbeat interval, so a timeout means "idle, keep the proxies happy"
 * and the heartbeat is naturally suppressed while events are flowing. And it re-checks the deadline
 * on every wake-up, so the stream ends when the token does.
 *
 * <p>When the queue is full the connection does <strong>not</strong> drop the client: it discards
 * what is queued and tells the client to resynchronise. Under the notify-then-fetch pattern a reset
 * costs one refetch and loses nothing, which is strictly better than a disconnect.
 */
public class ServerEventConnection {

  private static final Logger LOG = LoggerFactory.getLogger(ServerEventConnection.class);

  private final String subject;

  private final BlockingQueue<Frame> queue;

  private final Duration heartbeatInterval;

  private final Instant deadline;

  private final Clock clock;

  private final Supplier<Frame> resetFrame;

  private final AtomicBoolean active = new AtomicBoolean(true);

  private volatile Runnable onClose = () -> {};

  /**
   * Creates a connection that is not yet writing anywhere.
   *
   * @param subject the authenticated subject this connection belongs to
   * @param queueCapacity how many frames may wait before the client is reset
   * @param heartbeatInterval how long the stream may stay idle before a comment is written
   * @param deadline when the stream ends regardless of traffic
   * @param clock decides when the deadline is reached
   * @param resetFrame builds the frame that tells the client to resynchronise after an overflow
   */
  public ServerEventConnection(
      final String subject,
      final int queueCapacity,
      final Duration heartbeatInterval,
      final Instant deadline,
      final Clock clock,
      final Supplier<Frame> resetFrame) {
    this.subject = Objects.requireNonNull(subject, "subject must not be null");
    if (queueCapacity < 1) {
      throw new IllegalArgumentException(
          "queueCapacity must be at least 1 but was " + queueCapacity);
    }
    this.queue = new ArrayBlockingQueue<>(queueCapacity);
    this.heartbeatInterval =
        Objects.requireNonNull(heartbeatInterval, "heartbeatInterval must not be null");
    this.deadline = Objects.requireNonNull(deadline, "deadline must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.resetFrame = Objects.requireNonNull(resetFrame, "resetFrame must not be null");
  }

  /**
   * The subject this connection is addressed by.
   *
   * @return the OIDC subject
   */
  public String subject() {
    return subject;
  }

  /**
   * Whether the connection is still accepting frames.
   *
   * @return {@code true} until it is closed
   */
  public boolean isActive() {
    return active.get();
  }

  /**
   * Registers what to run when the connection ends, whichever way it ends. Used to take the
   * connection out of the registry exactly once.
   *
   * @param callback the callback
   */
  public void onClose(final Runnable callback) {
    this.onClose = Objects.requireNonNull(callback, "callback must not be null");
  }

  /**
   * Queues a frame for this client, discarding the backlog in favour of a reset if the client has
   * fallen too far behind.
   *
   * @param frame the frame
   */
  public void enqueue(final Frame frame) {
    Objects.requireNonNull(frame, "frame must not be null");
    if (!active.get()) {
      return;
    }
    if (!queue.offer(frame)) {
      queue.clear();
      queue.offer(resetFrame.get());
      LOG.warn(
          "The server-event queue of subject {} overflowed; the client was told to resynchronise",
          subject);
    }
  }

  /**
   * Drains the queue onto the writer until the client leaves, the deadline passes or the connection
   * is closed. Runs on one thread for the lifetime of the connection.
   *
   * @param writer where the frames go
   */
  public void run(final FrameWriter writer) {
    Objects.requireNonNull(writer, "writer must not be null");
    try {
      while (active.get()) {
        final Duration wait = waitTime();
        if (wait.isZero()) {
          return;
        }
        final Frame frame = queue.poll(wait.toMillis(), TimeUnit.MILLISECONDS);
        if (!active.get() || waitTime().isZero()) {
          return;
        }
        if (frame == null) {
          writer.write(Frame.HEARTBEAT);
        } else if (frame instanceof Frame.Close) {
          return;
        } else {
          writer.write(frame);
        }
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (final IOException | RuntimeException e) {
      LOG.debug("The server-event stream of subject {} ended: {}", subject, e.toString());
    } finally {
      close();
      completeQuietly(writer);
    }
  }

  /** Ending a response whose client is already gone is not an error worth propagating. */
  private void completeQuietly(final FrameWriter writer) {
    try {
      writer.complete();
    } catch (final RuntimeException e) {
      LOG.debug("Completing the server-event stream of subject {} failed", subject, e);
    }
  }

  /** Ends the connection. Safe to call more than once and from any thread. */
  public void close() {
    if (active.compareAndSet(true, false)) {
      queue.clear();
      queue.offer(new Frame.Close());
      onClose.run();
    }
  }

  /** How long the writer may wait, bounded by the deadline so an expiring stream is not missed. */
  private Duration waitTime() {
    final Duration remaining = Duration.between(clock.instant(), deadline);
    if (remaining.isZero() || remaining.isNegative()) {
      return Duration.ZERO;
    }
    return remaining.compareTo(heartbeatInterval) < 0 ? remaining : heartbeatInterval;
  }
}
