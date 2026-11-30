package com.openelements.spring.base.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Reads a {@code text/event-stream} response frame by frame, so a test can assert on what actually
 * went over the wire rather than on what the server intended to write.
 */
final class SseStream implements AutoCloseable {

  /** Long enough that a healthy machine never reaches it, short enough to fail a hung test. */
  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final HttpResponse<Stream<String>> response;

  private final BlockingQueue<SseFrame> frames = new LinkedBlockingQueue<>();

  private final CountDownLatch ended = new CountDownLatch(1);

  private final Thread reader;

  private SseStream(final HttpResponse<Stream<String>> response) {
    this.response = response;
    this.reader = Thread.ofVirtual().start(this::read);
  }

  /**
   * Opens a stream.
   *
   * @param uri the endpoint
   * @param token the bearer token, which the test decoder turns into a subject
   * @param lastEventId the cursor to resume from, or {@code null} for a fresh connection
   */
  static SseStream open(final URI uri, final String token, final @Nullable String lastEventId)
      throws IOException, InterruptedException {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + token).GET();
    if (lastEventId != null) {
      request.header("Last-Event-ID", lastEventId);
    }
    final HttpResponse<Stream<String>> response =
        HttpClient.newHttpClient().send(request.build(), BodyHandlers.ofLines());
    assertThat(response.statusCode())
        .as("connecting to %s should succeed, body was: %s", uri, body(response))
        .isEqualTo(200);
    return new SseStream(response);
  }

  private static String body(final HttpResponse<Stream<String>> response) {
    return response.statusCode() == 200 ? "" : String.join("\n", response.body().toList());
  }

  /** The value of a response header, or {@code null} if it was not sent. */
  @Nullable
  String header(final String name) {
    return response.headers().firstValue(name).orElse(null);
  }

  /** The next frame, waiting for it if necessary. */
  SseFrame next() throws InterruptedException {
    final SseFrame frame = frames.poll(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    assertThat(frame).as("a frame should have arrived").isNotNull();
    return frame;
  }

  /** The next {@code count} frames, in order. */
  List<SseFrame> next(final int count) throws InterruptedException {
    final List<SseFrame> result = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      result.add(next());
    }
    return result;
  }

  /** Skips the {@code retry} and {@code oe:config} frames every connection starts with. */
  SseStream afterHandshake() throws InterruptedException {
    assertThat(next().retry()).as("the first frame states the reconnect delay").isNotNull();
    assertThat(next().event()).as("the second frame is the configuration").isEqualTo("oe:config");
    return this;
  }

  /** Waits until the server ended the response. */
  void awaitEnd() throws InterruptedException {
    assertThat(ended.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS))
        .as("the server should have ended the stream")
        .isTrue();
  }

  /** Whether the server has already ended the response. */
  boolean hasEnded() {
    return ended.getCount() == 0;
  }

  @Override
  public void close() {
    response.body().close();
    reader.interrupt();
  }

  private void read() {
    final List<String> buffer = new ArrayList<>();
    try {
      final var iterator = response.body().iterator();
      while (iterator.hasNext()) {
        final String line = iterator.next();
        if (line.isEmpty()) {
          if (!buffer.isEmpty()) {
            frames.add(SseFrame.parse(buffer));
            buffer.clear();
          }
        } else {
          buffer.add(line);
        }
      }
    } catch (final RuntimeException e) {
      // The stream was closed, by the server or by the test. Either way there is nothing to read.
    } finally {
      ended.countDown();
    }
  }

  /**
   * One server-sent event as it arrived.
   *
   * @param id the {@code id:} field
   * @param event the {@code event:} field
   * @param data the {@code data:} field
   * @param retry the {@code retry:} field
   * @param comment the text of a comment line
   */
  record SseFrame(
      @Nullable String id,
      @Nullable String event,
      @Nullable String data,
      @Nullable String retry,
      @Nullable String comment) {

    static SseFrame parse(final List<String> lines) {
      String id = null;
      String event = null;
      String data = null;
      String retry = null;
      String comment = null;
      for (final String line : lines) {
        if (line.startsWith(":")) {
          comment = line.substring(1).trim();
        } else if (line.startsWith("id:")) {
          id = value(line, "id:");
        } else if (line.startsWith("event:")) {
          event = value(line, "event:");
        } else if (line.startsWith("data:")) {
          data = value(line, "data:");
        } else if (line.startsWith("retry:")) {
          retry = value(line, "retry:");
        }
      }
      return new SseFrame(id, event, data, retry, comment);
    }

    private static String value(final String line, final String field) {
      return line.substring(field.length()).stripLeading();
    }
  }
}
