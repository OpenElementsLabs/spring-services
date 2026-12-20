package com.openelements.spring.base.services.serverevents;

import com.openelements.spring.base.problem.ProblemException;
import com.openelements.spring.base.security.AuthService;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.Executor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The two HTTP endpoints of the transport: the stream and the polling fallback.
 *
 * <p>Both need an authenticated user, which the default filter chain of {@code
 * spring-services-core} already enforces — the module deliberately registers no filter chain of its
 * own, unlike the modules that open anonymous paths. The application must not add these paths to a
 * {@code permitAll()} matcher.
 *
 * <p>The subject always comes from the validated JWT, never from a header or a query parameter: it
 * is what decides which events a connection may see.
 */
@RestController
public class ServerEventsController {

  /**
   * The header a browser sends on reconnect. There is no constant for it in {@link HttpHeaders}.
   */
  public static final String LAST_EVENT_ID_HEADER = "Last-Event-ID";

  /** Tells an intermediate nginx not to buffer the stream. */
  private static final String ACCEL_BUFFERING_HEADER = "X-Accel-Buffering";

  /** The container must not time the request out before the connection ends itself. */
  private static final Duration TIMEOUT_MARGIN = Duration.ofSeconds(30);

  private final ServerEventsProperties properties;

  private final ServerEventStream stream;

  private final AuthService authService;

  private final Executor executor;

  private final Clock clock;

  /**
   * Creates the endpoints.
   *
   * @param properties the configuration
   * @param stream the registry and replay buffer of this instance
   * @param authService resolves the authenticated subject
   * @param executor runs one writer per connection
   * @param clock computes the deadline of a stream
   */
  public ServerEventsController(
      final ServerEventsProperties properties,
      final ServerEventStream stream,
      final AuthService authService,
      final Executor executor,
      final Clock clock) {
    this.properties = Objects.requireNonNull(properties, "properties must not be null");
    this.stream = Objects.requireNonNull(stream, "stream must not be null");
    this.authService = Objects.requireNonNull(authService, "authService must not be null");
    this.executor = Objects.requireNonNull(executor, "executor must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /**
   * Opens the event stream of the authenticated user.
   *
   * @param lastEventId where the client left off, sent by the browser on a reconnect
   * @param response receives the headers that keep proxies from buffering or caching the stream
   * @return the open stream
   * @throws ProblemException if the request is not JWT-authenticated, or a connection limit is
   *     exhausted
   */
  @GetMapping(
      value = "${openelements.server-events.path:" + ServerEventsProperties.DEFAULT_PATH + "}",
      produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter stream(
      @RequestHeader(name = LAST_EVENT_ID_HEADER, required = false)
          final @Nullable String lastEventId,
      final HttpServletResponse response) {
    final Jwt jwt = requireJwt();
    final Instant deadline = deadlineFor(jwt);
    final ServerEventConnection connection =
        new ServerEventConnection(
            jwt.getSubject(),
            properties.queueCapacity(),
            properties.heartbeatInterval(),
            deadline,
            clock,
            stream::resetFrame);
    connection.enqueue(new Frame.Retry(properties.retry()));
    connection.enqueue(
        new Frame.Event(stream.currentCursor().toString(), Frame.CONFIG_EVENT, configPayload()));

    final Cursor cursor = Cursor.parse(lastEventId).orElse(null);
    if (!stream.register(connection, cursor)) {
      throw new ProblemException(
          ServerEventsProblemType.TOO_MANY_CONNECTIONS,
          "The number of open server-event connections is exhausted. Close an existing stream or "
              + "use the polling fallback.");
    }

    try {
      response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform");
      response.setHeader(ACCEL_BUFFERING_HEADER, "no");

      final SseEmitter emitter =
          new SseEmitter(
              Duration.between(clock.instant(), deadline).plus(TIMEOUT_MARGIN).toMillis());
      emitter.onTimeout(connection::close);
      emitter.onCompletion(connection::close);
      emitter.onError(throwable -> connection.close());
      executor.execute(() -> connection.run(new SseEmitterFrameWriter(emitter)));
      return emitter;
    } catch (final RuntimeException e) {
      // The connection holds a slot from here on. Nothing will ever write to it and notice that the
      // client is gone, so a rejected executor or a failed response set-up would leak it.
      connection.close();
      throw e;
    }
  }

  /**
   * Answers what the authenticated user missed since its cursor — the same events the stream would
   * have delivered.
   *
   * @param cursor where the client left off, absent on a first poll
   * @return the missed events, or the instruction to resynchronise
   * @throws ProblemException if the request is not JWT-authenticated
   */
  @GetMapping(
      value = "${openelements.server-events.path:" + ServerEventsProperties.DEFAULT_PATH + "}/poll",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public PollResponse poll(@RequestParam(required = false) final @Nullable String cursor) {
    final Jwt jwt = requireJwt();
    final ServerEventStream.PollResult result =
        stream.poll(jwt.getSubject(), Cursor.parse(cursor).orElse(null));
    return new PollResponse(
        result.reset(),
        result.events(),
        result.cursor().toString(),
        properties.pollInterval().toMillis());
  }

  /**
   * The JWT of the current request.
   *
   * @throws ProblemException if the request carries no JWT with a subject — an API-key principal,
   *     for instance, which names no user to address events to
   */
  private Jwt requireJwt() {
    final Object principal =
        authService.findAuthentication().map(Authentication::getPrincipal).orElse(null);
    if (principal instanceof Jwt jwt) {
      final String subject = jwt.getSubject();
      if (subject != null && !subject.isBlank()) {
        return jwt;
      }
    }
    throw new ProblemException(
        ServerEventsProblemType.UNSUPPORTED_AUTHENTICATION,
        "Server events are addressed per user and need a request authenticated with a JWT.");
  }

  /** The stream ends when the token does, and never runs unbounded if the token has no expiry. */
  private Instant deadlineFor(final Jwt jwt) {
    final Instant cap = clock.instant().plus(properties.maxDuration());
    final Instant expiresAt = jwt.getExpiresAt();
    return expiresAt == null || expiresAt.isAfter(cap) ? cap : expiresAt;
  }

  private ServerEventsConfigPayload configPayload() {
    return new ServerEventsConfigPayload(
        properties.heartbeatInterval().toMillis(),
        properties.retry().toMillis(),
        properties.maxPayload().toBytes(),
        properties.pollInterval().toMillis(),
        stream.epoch());
  }
}
