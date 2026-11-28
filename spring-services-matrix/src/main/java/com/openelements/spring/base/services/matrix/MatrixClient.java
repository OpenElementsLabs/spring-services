package com.openelements.spring.base.services.matrix;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;


/**
 * Internal HTTP client for the Matrix
 * <a href="https://spec.matrix.org/latest/client-server-api/">Client-Server API</a>.
 *
 * <p>Authenticates as a bot user with the access token from {@link MatrixProperties}. The bot must
 * already be a joined member of every room it sends to.
 *
 */
final class MatrixClient {
  private static final Logger LOG = LoggerFactory.getLogger(MatrixClient.class);

  private static final String CLIENT_API_PATH = "/_matrix/client/v3";
  private static final String HTML_FORMAT_IDENTIFIER = "org.matrix.custom.html";
  private static final int MAX_RETRY_ATTEMPT = 5;
  private static final Duration DEFAULT_RETRY_DELAY = Duration.ofSeconds(2);

  private final Parser markdownParser = Parser.builder().build();
  private final HtmlRenderer htmlRenderer =  HtmlRenderer.builder()
      .escapeHtml(true)
      .sanitizeUrls(true)
      .softbreak("<br>")
      .build();


  private final RestClient restClient;

  /**
   * Creates a client for the homeserver configured in {@code props}.
   *
   * @param props Matrix configuration properties; without an access token requests are
   *              sent unauthenticated and the homeserver will reject them
   */
  MatrixClient(final @NonNull MatrixProperties props) {
    Objects.requireNonNull(props, "props must not be null");

    final RestClient.Builder builder = RestClient.builder()
        .baseUrl(props.homeserverUrl() + CLIENT_API_PATH)
        .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
        .requestInterceptor(retryInterceptor());
    if (props.accessToken() != null) {
      builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + props.accessToken());
    }
    this.restClient = builder.build();
  }

  /**
   * Resolves a room alias to its room ID using {@code GET /_matrix/client/v3/directory/room/{roomAlias}}.
   *
   * @param roomAlias alias such as {@code #team-alerts:example.org}
   * @return the room ID, such as {@code !abc123:example.org}
   * @throws NullPointerException if {@code roomAlias} is {@code null}
   * @throws MatrixException      if the alias is unknown, the homeserver returns an error, or the
   *                              response contains no {@code room_id}
   */
  @NonNull String resolveRoomAlias(final @NonNull String roomAlias) {
    Objects.requireNonNull(roomAlias, "roomAlias must not be null");

    return restClient
        .get()
        .uri("/directory/room/{roomAlias}", roomAlias)
        .exchange((req, res) -> {
          if (!res.getStatusCode().is2xxSuccessful()) {
            MatrixErrorResponse error = readError(res);
            throw new MatrixException(
                "Failed to resolve room alias '%s': HTTP %d%s".formatted(
                    roomAlias,
                    res.getStatusCode().value(),
                    error == null ? "" : " (%s: %s)".formatted(error.errcode(), error.error()
                    )
                )
            );
          }

          final Map<String, Object> body = res.bodyTo(new ParameterizedTypeReference<>() {});
          if (body == null || !(body.get("room_id") instanceof String roomId)) {
            throw new MatrixException("Response for alias " + roomAlias + " contained no room_id");
          }

          LOG.debug("Resolved Matrix room alias {} to room {}", roomAlias, roomId);
          return roomId;
        });
  }

  /**
   * Sends a message to a room using {@code PUT /_matrix/client/v3/rooms/{roomId}/send/m.room.message/{txnId}}.
   *
   * @param room          room ID ({@code !id:server}) or room alias ({@code #alias:server})
   * @param message       message text; for {@link MessageFormat#MARKDOWN} it is also sent as
   *                      HTML, with the raw text kept as the plain-text fallback
   * @param messageFormat how {@code message} should be rendered
   * @throws NullPointerException     if any argument is {@code null}
   * @throws IllegalArgumentException if {@code room} is neither a room ID nor a room alias
   * @throws MatrixException          if the homeserver rejects the message or the response
   */
  public void sendMessage(
      final @NonNull String room, final @NonNull String message, final @NonNull MessageFormat messageFormat) {
    Objects.requireNonNull(room, "room must not be null");
    Objects.requireNonNull(message, "message must not be null");
    Objects.requireNonNull(messageFormat, "messageFormat must not be null");

    final String roomId = resolveRoomId(room);
    final SendMessageRequest payload = createPayload(message, messageFormat);
    final String txnId = UUID.randomUUID().toString();

    restClient.put().uri("/rooms/{roomId}/send/m.room.message/{txnId}", roomId, txnId).body(payload)
        .exchange((req, res) -> {
          if (!res.getStatusCode().is2xxSuccessful()) {
            final MatrixErrorResponse error = readError(res);
            throw new MatrixException(
                "Failed to send message to room '%s': HTTP %d%s".formatted(
                    roomId,
                    res.getStatusCode().value(),
                    error == null ? "" : " (%s: %s)".formatted(error.errcode(), error.error())
                )
            );
          }

          final Map<String, Object> body = res.bodyTo(new ParameterizedTypeReference<>() {});
          if (body == null || !(body.get("event_id") instanceof String eventId)) {
            throw new MatrixException("Response for room '%s' contained no event_id".formatted(roomId));
          }

          LOG.info("Sent Matrix message to room {} (event {})", roomId, eventId);
          return eventId;
        });
  }

  /**
   * Reads the standard Matrix error body ({@code {"errcode": "...", "error": "..."}}).
   *
   * <p>Never throws: a body that is empty or isn't Matrix JSON (for example an HTML error page
   * from a reverse proxy) gives {@code null}, so the caller can still report the HTTP status.
   *
   * @param res the error response; its body is consumed
   * @return the parsed error, or {@code null} if the body couldn't be read as one
   */
  private static @Nullable MatrixErrorResponse readError(final RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse res) {
    try {
      return res.bodyTo(MatrixErrorResponse.class);
    } catch (RuntimeException e) {
      return null;
    }
  }

  /**
   * Creates the interceptor that retries rate-limited requests.
   *
   * <p>On HTTP 429 it closes the response, waits (see {@link #warnAndWait(Duration, int)}) and
   * sends the same request again, up to {@value #MAX_RETRY_ATTEMPT} attempts in total. The wait is
   * the {@code Retry-After} header in seconds, or {@link #DEFAULT_RETRY_DELAY} if the header is
   * missing or uses the HTTP-date form. Any other response, and the last 429, is returned
   * unread so the caller can report its error body.
   *
   * @return the retry interceptor
   */
  private @NonNull ClientHttpRequestInterceptor retryInterceptor() {
    return (request, body, execution) -> {
      for (int attempt = 1; ; attempt++) {
        final ClientHttpResponse response = execution.execute(request, body);
        if (response.getStatusCode().value() != HttpStatus.TOO_MANY_REQUESTS.value()
            || attempt >= MAX_RETRY_ATTEMPT) {
          return response;
        }

        final String retryAfterHeader = response.getHeaders().getFirst("Retry-After");
        Duration delay = DEFAULT_RETRY_DELAY;
        if (retryAfterHeader != null && retryAfterHeader.trim().matches("\\d+")) {
          delay = Duration.ofSeconds(Long.parseLong(retryAfterHeader.trim()));
        }

        response.close();
        warnAndWait(delay, attempt);
      }
    };
  }


  /**
   * Logs a warning about the rate limit and blocks the current thread for {@code duration}.
   *
   * @param duration how long to wait
   * @param attempt  the attempt that was just rate-limited, starting at 1
   * @throws MatrixException if the thread is interrupted while waiting; the interrupt flag is
   *                         restored so callers further up can still see it
   */
  private static void warnAndWait(final Duration duration, final int attempt) {
    LOG.warn("Matrix Client api rate limit hit, retrying in {} ms (attempt {}/{})", duration.toMillis(), attempt, MAX_RETRY_ATTEMPT);
    try {
      Thread.sleep(duration);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MatrixException("Interrupted while waiting to retry Matrix request", e);
    }
  }

  /**
   * Returns the room ID for {@code room}: a room ID is returned as-is, a room alias is resolved
   * with {@link #resolveRoomAlias(String)}.
   *
   * @param room room ID ({@code !id:server}) or room alias ({@code #alias:server})
   * @return the room ID
   * @throws IllegalArgumentException if {@code room} is neither a room ID nor a room alias
   * @throws MatrixException          if resolving the alias fails
   */
  private @NonNull String resolveRoomId(final @NonNull String room) {
    if (room.startsWith("!") && room.length() > 1) {
      return room;
    } else if (room.startsWith("#") && room.indexOf(':') > 1) {
      return resolveRoomAlias(room);
    }

    throw new IllegalArgumentException("room must be a room ID (!id) or a room alias (#alias:server), but was: " + room);
  }

  /**
   * Builds the {@code m.room.message} content for {@code message} in the given format.
   *
   * @param message the message text
   * @param format  {@link MessageFormat#PLAIN} for text only, {@link MessageFormat#MARKDOWN} to add
   *                an HTML version rendered from the Markdown
   * @return the request body
   */
  private SendMessageRequest createPayload(final @NonNull String message, final @NonNull MessageFormat format) {
    return switch (format) {
      case PLAIN -> SendMessageRequest.of(message);
      case MARKDOWN -> SendMessageRequest.of(message, markdownToHtml(message));
    };
  }

  /**
   * Converts Markdown to sanitized HTML (raw HTML escaped, unsafe URLs removed).
   *
   * @param markdown the Markdown text
   * @return the rendered HTML
   */
  private String markdownToHtml(final @NonNull String markdown) {
    return htmlRenderer.render(markdownParser.parse(markdown));
  }



  /**
   * Request body for sending a message to a room: the content of an {@code m.room.message} event.
   *
   * @param msgtype       the message type, always {@code m.text} here
   * @param body          the plain-text message, shown by clients that don't render HTML
   * @param format        {@code org.matrix.custom.html} for HTML messages, otherwise {@code null}
   * @param formattedBody the HTML version of the message, otherwise {@code null}
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record SendMessageRequest(
      @JsonProperty("msgtype") String msgtype,
      @JsonProperty("body") String body,
      @JsonProperty("format") @Nullable String format,
      @JsonProperty("formatted_body") @Nullable String formattedBody) {

    private static final String MSGTYPE_TEXT = "m.text";

    SendMessageRequest {
      Objects.requireNonNull(msgtype, "msgtype must not be null");
      Objects.requireNonNull(body, "body must not be null");
      if ((format == null) != (formattedBody == null)) {
        throw new IllegalArgumentException("format and formattedBody must be set together");
      }
    }


    /**
     * Creates a plain-text message.
     *
     * @param body the message text
     * @return the request body
     */
    static SendMessageRequest of(final String body) {
      return new SendMessageRequest(MSGTYPE_TEXT, body, null, null);
    }


    /**
     * Creates a Markdown message with HTML.
     *
     * @param body the plain-text fallback for clients that don't render HTML
     * @param html the HTML version of the message
     * @return the request body
     */
    static SendMessageRequest of(final String body, final String html) {
      return new SendMessageRequest(MSGTYPE_TEXT, body, HTML_FORMAT_IDENTIFIER, html);
    }
  }

  /**
   * Standard error body returned by the Matrix Client-Server API, for example
   * {@code {"errcode": "M_FORBIDDEN", "error": "User not in room"}}.
   *
   * @param errcode      machine-readable error code such as {@code M_NOT_FOUND}
   * @param error        human-readable error message
   * @param retryAfterMs for {@code M_LIMIT_EXCEEDED}, how many milliseconds to wait before
   *                     retrying; {@code null} otherwise
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  record MatrixErrorResponse(
      @JsonProperty("errcode") String errcode,
      @JsonProperty("error") String error,
      @JsonProperty("retry_after_ms") Long retryAfterMs) {}
}
