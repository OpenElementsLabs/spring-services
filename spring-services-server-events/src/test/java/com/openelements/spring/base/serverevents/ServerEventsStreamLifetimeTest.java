package com.openelements.spring.base.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * What bounds a stream whose token never expires.
 *
 * <p>Its own context because {@code max-duration} has to be short enough to observe, and a short
 * one would cut every other integration test off mid-assertion.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "openelements.server-events.enabled=true",
      "openelements.server-events.heartbeat-interval=100ms",
      "openelements.server-events.max-duration=1s"
    })
@DisplayName("Server events: the lifetime of a stream")
class ServerEventsStreamLifetimeTest {

  @LocalServerPort private int port;

  @Test
  @DisplayName("ends a stream at max-duration when the token carries no expiry")
  void endsAStreamAtMaxDurationWithoutAnExpiry() throws Exception {
    final String tokenWithoutExpiry =
        "u1"
            + ServerEventsTestApplication.LIFETIME_SEPARATOR
            + ServerEventsTestApplication.NO_EXPIRY;

    try (SseStream events =
        SseStream.open(
                URI.create("http://localhost:" + port + "/api/events"), tokenWithoutExpiry, null)
            .afterHandshake()) {
      events.next();

      events.awaitEnd();
      assertThat(events.hasEnded()).isTrue();
    }
  }
}
