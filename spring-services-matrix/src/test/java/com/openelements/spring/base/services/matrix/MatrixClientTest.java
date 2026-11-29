package com.openelements.spring.base.services.matrix;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.notContaining;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriUtils;

public class MatrixClientTest {
  // Mocks
  private static final String MOCK_ROOM_ID = "!abc123:localhost.com";
  private static final String MOCK_ROOM_ALIAS = "#alerts:localhost.com";

  private static final String SEND_MESSAGE_URL_PATTERN =
      "/_matrix/client/v3/rooms/"
          + Pattern.quote(UriUtils.encode(MOCK_ROOM_ID, StandardCharsets.UTF_8))
          + "/send/m.room.message/[0-9a-fA-F-]{36}";

  private static final String ALIAS_URL_PATH =
      "/_matrix/client/v3/directory/room/"
          + UriUtils.encode(MOCK_ROOM_ALIAS, StandardCharsets.UTF_8);

  private static WireMockServer wireMockServer;
  private MatrixClient matrixClient;

  @BeforeAll
  static void startWireMock() {
    wireMockServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
    wireMockServer.start();
  }

  @AfterAll
  static void stopWireMock() {
    wireMockServer.stop();
  }

  @BeforeEach
  void setup() {
    wireMockServer.resetAll();
    final MatrixProperties properties =
        new MatrixProperties(wireMockServer.baseUrl(), "secret-token");
    matrixClient = new MatrixClient(properties);
  }

  // resolveAlias

  @Test
  void returnsRoomId() {
    wireMockServer.stubFor(
        get(urlPathEqualTo(ALIAS_URL_PATH))
            .willReturn(okJson("{\"room_id\":\"" + MOCK_ROOM_ID + "\"}")));

    assertThat(matrixClient.resolveRoomAlias(MOCK_ROOM_ALIAS)).isEqualTo(MOCK_ROOM_ID);
  }

  @Test
  void reportsAliasNotFound() {
    wireMockServer.stubFor(
        get(urlPathEqualTo(ALIAS_URL_PATH))
            .willReturn(
                aResponse()
                    .withStatus(404)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"errcode\":\"M_NOT_FOUND\",\"error\":\"Room alias not found\"}")));

    assertThatThrownBy(() -> matrixClient.resolveRoomAlias(MOCK_ROOM_ALIAS))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("HTTP 404")
        .hasMessageContaining("M_NOT_FOUND")
        .hasMessageContaining(MOCK_ROOM_ALIAS);
  }

  @Test
  void failsWhenResponseHasNoRoomId() {
    wireMockServer.stubFor(
        get(urlPathEqualTo(ALIAS_URL_PATH)).willReturn(okJson("{\"room_id\":null}")));

    assertThatThrownBy(() -> matrixClient.resolveRoomAlias(MOCK_ROOM_ALIAS))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("no room_id");
  }

  // sendMessage

  @Test
  void sendsPlainTextMessageWithBearerToken() {
    final String message = "Test Message";
    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .willReturn(
                okJson(
                    """
            {"event_id":"$event1:localhost.com"}
            """)));

    matrixClient.sendMessage(MOCK_ROOM_ID, message, MessageFormat.PLAIN);

    wireMockServer.verify(
        putRequestedFor(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .withHeader("Authorization", equalTo("Bearer secret-token"))
            .withHeader("Content-Type", equalTo("application/json"))
            .withRequestBody(
                equalToJson(
                    """
              {
                 "msgtype": "m.text",
                 "body": "Test Message"
              }
             """)));
  }

  @Test
  void sendsMarkdownAsHtmlWithPlainTextFallback() {
    final String message = "**Test Message**";

    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .willReturn(okJson("{\"event_id\":\"$event1:localhost.com\"}")));

    matrixClient.sendMessage(MOCK_ROOM_ID, message, MessageFormat.MARKDOWN);

    wireMockServer.verify(
        putRequestedFor(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .withHeader("Authorization", equalTo("Bearer secret-token"))
            .withHeader("Content-Type", equalTo("application/json"))
            .withRequestBody(
                equalToJson(
                    """
                 {
                   "msgtype": "m.text",
                   "body": "**Test Message**",
                   "format": "org.matrix.custom.html",
                   "formatted_body": "<p><strong>Test Message</strong></p>\\n"
                 }
                 """)));
  }

  @Test
  void escapesRawHtmlInMarkdown() {
    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .willReturn(okJson("{\"event_id\":\"$event1:localhost.com\"}")));

    matrixClient.sendMessage(MOCK_ROOM_ID, "<script>alert(1)</script>", MessageFormat.MARKDOWN);

    wireMockServer.verify(
        putRequestedFor(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .withRequestBody(matchingJsonPath("$.body", equalTo("<script>alert(1)</script>")))
            .withRequestBody(
                matchingJsonPath("$.formatted_body", notContaining("<script>alert(1)</script>"))));
  }

  @Test
  void resolvesAliasBeforeSending() {
    // Resolve roomId from aliasKey
    wireMockServer.stubFor(
        get(urlPathEqualTo(ALIAS_URL_PATH))
            .willReturn(
                okJson("{\"room_id\":\"" + MOCK_ROOM_ID + "\",\"servers\":[\"localhost.com\"]}")));

    // Send message to room
    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .willReturn(okJson("{\"event_id\":\"$event1:localhost.com\"}")));

    matrixClient.sendMessage(MOCK_ROOM_ALIAS, "hi", MessageFormat.PLAIN);
    wireMockServer.verify(1, putRequestedFor(urlPathMatching(SEND_MESSAGE_URL_PATTERN)));
  }

  @Test
  void reportsMatrixErrorCode() {
    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .willReturn(
                aResponse()
                    .withStatus(403)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"errcode\":\"M_FORBIDDEN\",\"error\":\"User not in room\"}")));

    assertThatThrownBy(() -> matrixClient.sendMessage(MOCK_ROOM_ID, "hi", MessageFormat.PLAIN))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("HTTP 403")
        .hasMessageContaining("M_FORBIDDEN")
        .hasMessageContaining(MOCK_ROOM_ID);
  }

  @Test
  void reportsStatusWhenErrorBodyIsNotMatrixJson() {
    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .willReturn(
                aResponse()
                    .withStatus(502)
                    .withHeader("Content-Type", "text/html")
                    .withBody("<html><body>Bad Gateway</body></html>")));

    assertThatThrownBy(() -> matrixClient.sendMessage(MOCK_ROOM_ID, "hi", MessageFormat.PLAIN))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("HTTP 502");
  }

  @Test
  void failsWhenResponseHasNoEventId() {
    wireMockServer.stubFor(put(urlPathMatching(SEND_MESSAGE_URL_PATTERN)).willReturn(okJson("{}")));

    assertThatThrownBy(() -> matrixClient.sendMessage(MOCK_ROOM_ID, "hi", MessageFormat.PLAIN))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("no event_id");
  }

  @Test
  void rejectsInvalidRoomWithoutCallingHomeserver() {
    assertThatThrownBy(() -> matrixClient.sendMessage("not-a-room", "hi", MessageFormat.PLAIN))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("not-a-room");
  }

  // retry request

  @Test
  void retriesAfter429AndReusesTransactionId() {
    // First call answers 429, second call answers 200.
    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .inScenario("rate-limit")
            .whenScenarioStateIs(Scenario.STARTED)
            .willReturn(
                aResponse()
                    .withStatus(429)
                    .withHeader("Retry-After", "1")
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"errcode\":\"M_LIMIT_EXCEEDED\",\"error\":\"Too Many Requests\"}"))
            .willSetStateTo("recovered"));

    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .inScenario("rate-limit")
            .whenScenarioStateIs("recovered")
            .willReturn(okJson("{\"event_id\":\"$event1:localhost.com\"}")));

    matrixClient.sendMessage(MOCK_ROOM_ID, "Test Message", MessageFormat.PLAIN);

    final List<LoggedRequest> requests =
        wireMockServer.findAll(putRequestedFor(urlPathMatching(SEND_MESSAGE_URL_PATTERN)));
    assertThat(requests).hasSize(2);
    // Same URL will have same txnId, so Matrix can drop a duplicate send.
    assertThat(requests.get(1).getUrl()).isEqualTo(requests.get(0).getUrl());
    assertThat(requests.get(1).getBodyAsString()).isEqualTo(requests.get(0).getBodyAsString());
  }

  @Test
  void givesUpAfterMaxAttempts() {
    // Always send 429 respponse
    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN))
            .willReturn(
                aResponse()
                    .withStatus(429)
                    .withHeader("Retry-After", "1")
                    .withHeader("Content-Type", "application/json")
                    .withBody(
                        "{\"errcode\":\"M_LIMIT_EXCEEDED\",\"error\":\"Too Many Requests\"}")));

    assertThatThrownBy(
            () -> matrixClient.sendMessage(MOCK_ROOM_ID, "Test Message", MessageFormat.PLAIN))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("HTTP 429")
        .hasMessageContaining("M_LIMIT_EXCEEDED");

    wireMockServer.verify(5, putRequestedFor(urlPathMatching(SEND_MESSAGE_URL_PATTERN)));
  }

  @Test
  void doesNotRetryOtherErrors() {
    wireMockServer.stubFor(
        put(urlPathMatching(SEND_MESSAGE_URL_PATTERN)).willReturn(aResponse().withStatus(500)));

    assertThatThrownBy(
            () -> matrixClient.sendMessage(MOCK_ROOM_ID, "Test Message", MessageFormat.PLAIN))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("HTTP 500");

    wireMockServer.verify(1, putRequestedFor(urlPathMatching(SEND_MESSAGE_URL_PATTERN)));
  }
}
