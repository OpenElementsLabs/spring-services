package com.openelements.spring.base.services.serverevents;

import java.io.IOException;

/**
 * Where a connection's frames go. Implemented over Spring's SSE builder in production and over a
 * list in tests, which is why {@link ServerEventConnection} knows nothing about HTTP.
 */
public interface FrameWriter {

  /**
   * Writes one frame and flushes it.
   *
   * @param frame the frame
   * @throws IOException if the client is gone
   */
  void write(Frame frame) throws IOException;

  /** Ends the response. Called exactly once, after the last frame. */
  void complete();
}
