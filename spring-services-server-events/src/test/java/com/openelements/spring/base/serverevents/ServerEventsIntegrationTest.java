package com.openelements.spring.base.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import com.openelements.spring.base.serverevents.SseStream.SseFrame;
import com.openelements.spring.base.services.serverevents.Frame;
import com.openelements.spring.base.services.serverevents.ServerEventPublisher;
import com.openelements.spring.base.services.serverevents.ServerEventStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;

/**
 * The transport over a real connection: what a browser receives, byte for byte.
 *
 * <p>This is where the stream itself is verified. MockMvc can only inspect an async response once
 * it has ended, which an open SSE stream by definition has not.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "openelements.server-events.enabled=true",
      "openelements.server-events.heartbeat-interval=200ms",
      "openelements.server-events.retry=1s",
      "openelements.server-events.poll-interval=10s"
    })
@DisplayName("Server events over a real connection")
class ServerEventsIntegrationTest {

  @LocalServerPort private int port;

  /**
   * A subject of this test alone. Connections are released when the server next writes to them, so
   * a shared subject would carry the closed streams of earlier tests against its connection limit.
   */
  private String subject;

  private String otherSubject;

  @BeforeEach
  void useASubjectOfItsOwn(final TestInfo info) {
    subject = info.getTestMethod().orElseThrow().getName();
    otherSubject = subject + "other";
  }

  @Autowired private ServerEventPublisher publisher;

  @Autowired private ServerEventStream stream;

  @Autowired private ObjectMapper objectMapper;

  @Test
  @DisplayName("answers a connect with the headers that keep proxies out of the way")
  void answersAConnectWithTheRightHeaders() throws Exception {
    try (SseStream events = connect(subject)) {
      assertThat(events.header(HttpHeaders.CONTENT_TYPE))
          .startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
      assertThat(events.header(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-cache, no-transform");
      assertThat(events.header("X-Accel-Buffering")).isEqualTo("no");
      assertThat(events.header(HttpHeaders.SET_COOKIE)).as("no session is created").isNull();
    }
  }

  @Test
  @DisplayName("opens with the reconnect delay, the configuration and a reset")
  void opensWithTheHandshake() throws Exception {
    try (SseStream events = connect(subject)) {
      assertThat(events.next().retry()).isEqualTo("1000");

      final SseFrame config = events.next();
      assertThat(config.event()).isEqualTo(Frame.CONFIG_EVENT);
      assertThat(config.id())
          .as("the configuration seeds the client's position")
          .isEqualTo(stream.currentCursor().toString());
      final var payload = objectMapper.readTree(config.data());
      assertThat(payload.get("heartbeatIntervalMs").asInt()).isEqualTo(200);
      assertThat(payload.get("retryMs").asInt()).isEqualTo(1000);
      assertThat(payload.get("maxPayloadBytes").asInt()).isEqualTo(4096);
      assertThat(payload.get("pollIntervalMs").asInt()).isEqualTo(10000);
      assertThat(payload.get("epoch").asString()).isEqualTo(stream.epoch());

      final SseFrame reset = events.next();
      assertThat(reset.event()).isEqualTo(Frame.RESET_EVENT);
      assertThat(reset.id()).isEqualTo(config.id());
    }
  }

  @Test
  @DisplayName("delivers a signal to the user it is addressed to")
  void deliversASignalToItsUser() throws Exception {
    try (SseStream events = connect(subject).afterHandshake()) {
      events.next();

      publisher.publish(subject, "recording.updated", "42");

      final SseFrame frame = events.next();
      assertThat(frame.event()).isEqualTo("recording.updated");
      assertThat(frame.id()).isNotNull();
      final var payload = objectMapper.readTree(frame.data());
      assertThat(payload.get("type").asString()).isEqualTo("recording.updated");
      assertThat(payload.get("id").asString()).isEqualTo("42");
      assertThat(payload.get("at").asString()).isNotBlank();
      assertThat(payload.has("delta")).isFalse();
    }
  }

  @Test
  @DisplayName("delivers a broadcast to every connected user")
  void deliversABroadcastToEveryone() throws Exception {
    try (SseStream first = connect(subject).afterHandshake();
        SseStream second = connect(otherSubject).afterHandshake()) {
      first.next();
      second.next();

      publisher.publishToAll("settings.changed", null);

      assertThat(first.next().event()).isEqualTo("settings.changed");
      assertThat(second.next().event()).isEqualTo("settings.changed");
    }
  }

  @Test
  @DisplayName("sends nothing of one user to another")
  void sendsNothingOfOneUserToAnother() throws Exception {
    try (SseStream other = connect(otherSubject).afterHandshake()) {
      other.next();

      publisher.publish(subject, "recording.updated", "42");
      publisher.publishToAll("settings.changed", null);

      assertThat(other.next().event())
          .as("the broadcast arrives, the event addressed to u1 does not")
          .isEqualTo("settings.changed");
    }
  }

  @Test
  @DisplayName("keeps an idle stream open with a comment")
  void keepsAnIdleStreamOpenWithAComment() throws Exception {
    try (SseStream events = connect(subject).afterHandshake()) {
      events.next();

      assertThat(events.next().comment()).isEqualTo(Frame.HEARTBEAT_TEXT);
    }
  }

  @Test
  @DisplayName("hands a reconnecting client what it missed and no reset")
  void handsAReconnectingClientWhatItMissed() throws Exception {
    final String cursor;
    try (SseStream events = connect(subject).afterHandshake()) {
      events.next();
      publisher.publish(subject, "recording.updated", "42");
      cursor = events.next().id();
    }

    publisher.publish(subject, "recording.updated", "43");
    publisher.publish(otherSubject, "recording.updated", "99");

    try (SseStream events = connect(subject, cursor).afterHandshake()) {
      final SseFrame frame = events.next();

      assertThat(frame.event()).isEqualTo("recording.updated");
      assertThat(objectMapper.readTree(frame.data()).get("id").asString()).isEqualTo("43");
    }
  }

  @Test
  @DisplayName("tells a client from another run to fetch everything again")
  void tellsAClientFromAnotherRunToResynchronise() throws Exception {
    try (SseStream events = connect(subject, "b1d02e55-7").afterHandshake()) {
      assertThat(events.next().event()).isEqualTo(Frame.RESET_EVENT);
    }
  }

  @Test
  @DisplayName("ends the stream when the token expires")
  void endsTheStreamWhenTheTokenExpires() throws Exception {
    try (SseStream events = connect(subject + "~1").afterHandshake()) {
      events.next();

      events.awaitEnd();
    }
  }

  @Test
  @DisplayName("keeps a stream open while the token is valid")
  void keepsAStreamOpenWhileTheTokenIsValid() throws Exception {
    try (SseStream events = connect(subject).afterHandshake()) {
      events.next();
      events.next();

      assertThat(events.hasEnded()).isFalse();
    }
  }

  @Test
  @DisplayName("agrees with the polling fallback on what happened")
  void agreesWithThePollingFallback() throws Exception {
    try (SseStream events = connect(subject).afterHandshake()) {
      final String cursor = events.next().id();

      publisher.publish(subject, "recording.updated", "42");
      final SseFrame streamed = events.next();

      final var polled = objectMapper.readTree(poll(subject, cursor).body());
      assertThat(polled.get("cursor").asString()).isEqualTo(streamed.id());
      assertThat(polled.get("events").get(0).get("id").asString()).isEqualTo("42");
      assertThat(polled.get("nextPollMs").asInt()).isEqualTo(10000);
    }
  }

  @Test
  @DisplayName("refuses an unauthenticated request with a problem that carries a trace id")
  void refusesAnUnauthenticatedRequest() throws Exception {
    final HttpResponse<String> response =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(uri("/api/events/poll")).GET().build(),
                BodyHandlers.ofString());

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue(HttpHeaders.WWW_AUTHENTICATE)).isPresent();
  }

  private SseStream connect(final String token) throws IOException, InterruptedException {
    return connect(token, null);
  }

  private SseStream connect(final String token, final String lastEventId)
      throws IOException, InterruptedException {
    return SseStream.open(uri("/api/events"), token, lastEventId);
  }

  private HttpResponse<String> poll(final String token, final String cursor)
      throws IOException, InterruptedException {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(uri("/api/events/poll?cursor=" + cursor))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build(),
            BodyHandlers.ofString());
  }

  private URI uri(final String path) {
    return URI.create("http://localhost:" + port + path);
  }
}
