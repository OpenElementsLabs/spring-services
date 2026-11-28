package com.openelements.spring.base.services.matrix;

import jakarta.annotation.PostConstruct;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Objects;


/**
 * Sends notification messages to Matrix rooms as a bot user.
 *
 * <p>This service uses Matrix Client-Server API of the homeserver set in
 * {@link MatrixProperties#homeserverUrl()}. It authenticates with the bot's access token from
 * {@link MatrixProperties#accessToken()}. The bot user must already be a joined member of every
 * target room; the service does not join rooms on its own.
 *
 * <p>Usage:
 * <pre>{@code
 * matrixService.sendMessage("!roomId:example.org", "New case #4711 was created");
 * matrixService.sendMessage("#team-alerts:example.org", "Deployment finished");
 * }</pre>
 *
 * <p>If no access token is set, the bean is still registered and a warning is logged at startup.
 * Every send then fails with a {@link MatrixException} before any network request is made.
 */
@Service
public class MatrixService {
  private static final Logger LOG = LoggerFactory.getLogger(MatrixService.class);

  private final MatrixProperties props;
  private final MatrixClient client;


  /**
   * Creates the service for the homeserver configured in {@code props}.
   *
   * @param props Matrix configuration properties
   */
  public MatrixService(final @NonNull MatrixProperties props) {
    Objects.requireNonNull(props, "props must not be null");
    this.props = props;
    this.client = new MatrixClient(props);
  }

  /** Logs a warning at startup if no access token is configured. */
  @PostConstruct
  void warnIfNotConfigured() {
    if (props.accessToken() == null) {
      LOG.warn("Matrix access token is not configured (open-elements.matrix.access-token). " +
          "Sending Matrix messages will fail until it is set.");
    }
  }

  /**
   * Sends a plain-text message to a room. Same as
   * {@code sendMessage(room, message, MessageFormat.PLAIN)}.
   *
   * @param room    room ID ({@code !id:server}) or room alias ({@code #alias:server})
   * @param message the message text, sent exactly as given
   * @throws IllegalArgumentException if {@code room} is neither a room ID nor a room alias
   * @throws MatrixException          if no access token is configured, the room alias can't be
   *                                  resolved, or the homeserver rejects the message
   */
  public final void sendMessage(@NonNull final String room, @NonNull final String message) {
    Objects.requireNonNull(room, "room must not be null");
    Objects.requireNonNull(message, "message must not be null");
    sendMessage(room, message, MessageFormat.PLAIN);
  }


  /**
   * Sends a message to a room in the given format.
   *
   * <p>If {@code room} is an alias, it is resolved to a room ID first. This call blocks until the
   * homeserver has accepted the message, including any waits for rate limiting.
   *
   * @param room    room ID ({@code !id:server}) or room alias ({@code #alias:server})
   * @param message the message text
   * @param format  how {@code message} is rendered, see {@link MessageFormat}
   * @throws IllegalArgumentException if {@code room} is neither a room ID nor a room alias
   * @throws MatrixException          if no access token is configured, the room alias can't be
   *                                  resolved, or the homeserver rejects the message
   */
  public final void sendMessage(final @NonNull String room, final @NonNull String message, final MessageFormat format) {
    Objects.requireNonNull(room, "room must not be null");
    Objects.requireNonNull(message, "message must not be null");
    Objects.requireNonNull(format, "format must not be null");

    if (props.accessToken() == null) {
      throw new MatrixException("Matrix access token is not configured (open-elements.matrix.access-token)");
    }
    client.sendMessage(room, message, format);
  }
}
