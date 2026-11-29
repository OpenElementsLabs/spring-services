package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Collects what a connection writes. Tests block on {@link #next()} rather than sleeping, so they
 * are as fast as the code under test and do not depend on timing.
 */
final class RecordingFrameWriter implements FrameWriter {

  /** Long enough that a healthy machine never reaches it, short enough to fail a hung test. */
  private static final long TIMEOUT_SECONDS = 5;

  private final BlockingQueue<Frame> written = new LinkedBlockingQueue<>();

  private final CountDownLatch completed = new CountDownLatch(1);

  private final AtomicBoolean failing = new AtomicBoolean();

  @Override
  public void write(final Frame frame) throws IOException {
    if (failing.get()) {
      throw new IOException("the client is gone");
    }
    written.add(frame);
  }

  @Override
  public void complete() {
    completed.countDown();
  }

  /** Makes every further write fail, as a dead socket would. */
  void failWrites() {
    failing.set(true);
  }

  /** The next frame written, waiting for it if necessary. */
  Frame next() throws InterruptedException {
    final Frame frame = written.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    assertThat(frame).as("a frame should have been written").isNotNull();
    return frame;
  }

  /** The next {@code count} frames written, in order. */
  List<Frame> next(final int count) throws InterruptedException {
    final List<Frame> frames = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      frames.add(next());
    }
    return frames;
  }

  /** Waits until the response was ended. */
  void awaitCompletion() throws InterruptedException {
    assertThat(completed.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        .as("the response should have been completed")
        .isTrue();
  }

  /** Whether anything is still waiting to be read. */
  boolean isEmpty() {
    return written.isEmpty();
  }
}
