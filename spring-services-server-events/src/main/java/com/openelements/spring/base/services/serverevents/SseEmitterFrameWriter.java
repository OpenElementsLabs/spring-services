package com.openelements.spring.base.services.serverevents;

import java.io.IOException;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Writes frames onto Spring's {@link SseEmitter}. The only place in the module that knows how a
 * frame becomes bytes.
 */
public class SseEmitterFrameWriter implements FrameWriter {

  private final SseEmitter emitter;

  /**
   * Creates the writer.
   *
   * @param emitter the open response
   */
  public SseEmitterFrameWriter(final SseEmitter emitter) {
    this.emitter = Objects.requireNonNull(emitter, "emitter must not be null");
  }

  @Override
  public void write(final Frame frame) throws IOException {
    Objects.requireNonNull(frame, "frame must not be null");
    switch (frame) {
      case Frame.Comment comment -> emitter.send(SseEmitter.event().comment(comment.text()));
      case Frame.Retry retry ->
          emitter.send(SseEmitter.event().reconnectTime(retry.value().toMillis()));
      case Frame.Event event -> {
        final SseEmitter.SseEventBuilder builder =
            SseEmitter.event().name(event.name()).data(event.data(), MediaType.APPLICATION_JSON);
        if (event.id() != null) {
          builder.id(event.id());
        }
        emitter.send(builder);
      }
      case Frame.Close ignored -> {
        // The sentinel only ends the writer loop; nothing is written for it.
      }
    }
  }

  @Override
  public void complete() {
    emitter.complete();
  }
}
