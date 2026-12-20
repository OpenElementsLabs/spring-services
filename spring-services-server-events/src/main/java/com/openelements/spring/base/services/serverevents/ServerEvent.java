package com.openelements.spring.base.services.serverevents;

import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One signal from the server to a browser.
 *
 * <p>An event says <em>that</em> something changed, not <em>what</em> it now is: the client reacts
 * by refetching over the application's own REST API, where caching and authorization already work.
 * That is what makes the polling fallback lossless and what keeps the transport out of the
 * application's authorization decisions.
 *
 * <p>An event is addressed either to one subject or to everyone. A broadcast reaches every
 * connected user of the application, so it must carry nothing that is not safe for all of them to
 * see.
 *
 * @param sub the OIDC subject of the recipient, or {@code null} to reach every connected user
 * @param type the kind of change, for example {@code "recording.updated"}. Must not start with
 *     {@code oe:} — that prefix belongs to the transport's own events
 * @param objectId the id of the thing that changed, or {@code null} when the signal names no single
 *     object. Called {@code objectId} rather than {@code id} because an event also carries a stream
 *     cursor, which is a different thing; on the wire the field is named {@code id}
 * @param delta an optional small payload for a change the client cannot derive from a refetch. It
 *     is delivered as published, so it must contain only what the recipient may already read
 * @param occurredAt when the change happened
 */
public record ServerEvent(
    @Nullable String sub,
    String type,
    @Nullable String objectId,
    @Nullable JsonNode delta,
    Instant occurredAt) {

  /** Event types the transport itself sends. Reserved so an application event cannot collide. */
  public static final String RESERVED_TYPE_PREFIX = "oe:";

  /** Validates the type and the timestamp. */
  public ServerEvent {
    Objects.requireNonNull(type, "type must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    if (type.isBlank()) {
      throw new IllegalArgumentException("type must not be blank");
    }
    if (type.startsWith(RESERVED_TYPE_PREFIX)) {
      throw new IllegalArgumentException(
          "type must not start with the reserved prefix '"
              + RESERVED_TYPE_PREFIX
              + "' but was '"
              + type
              + "'");
    }
  }

  /**
   * Whether this event reaches every connected user instead of one subject.
   *
   * @return {@code true} if no subject is addressed
   */
  public boolean isBroadcast() {
    return sub == null;
  }

  /**
   * Whether a connection authenticated as the given subject receives this event.
   *
   * @param subject the authenticated subject of a connection
   * @return {@code true} for a broadcast, or when the event is addressed to that subject
   */
  public boolean isAddressedTo(final String subject) {
    Objects.requireNonNull(subject, "subject must not be null");
    return sub == null || sub.equals(subject);
  }

  /**
   * An event for one subject.
   *
   * @param sub the recipient's OIDC subject
   * @param type the kind of change
   * @param objectId the id of the thing that changed, may be {@code null}
   * @param occurredAt when the change happened
   * @return the event
   */
  public static ServerEvent toUser(
      final String sub,
      final String type,
      final @Nullable String objectId,
      final Instant occurredAt) {
    Objects.requireNonNull(sub, "sub must not be null");
    return new ServerEvent(sub, type, objectId, null, occurredAt);
  }

  /**
   * An event for one subject, carrying a delta.
   *
   * @param sub the recipient's OIDC subject
   * @param type the kind of change
   * @param objectId the id of the thing that changed, may be {@code null}
   * @param delta the payload
   * @param occurredAt when the change happened
   * @return the event
   */
  public static ServerEvent toUser(
      final String sub,
      final String type,
      final @Nullable String objectId,
      final JsonNode delta,
      final Instant occurredAt) {
    Objects.requireNonNull(sub, "sub must not be null");
    Objects.requireNonNull(delta, "delta must not be null");
    return new ServerEvent(sub, type, objectId, delta, occurredAt);
  }

  /**
   * An event for every connected user.
   *
   * @param type the kind of change
   * @param objectId the id of the thing that changed, may be {@code null}
   * @param occurredAt when the change happened
   * @return the event
   */
  public static ServerEvent toAll(
      final String type, final @Nullable String objectId, final Instant occurredAt) {
    return new ServerEvent(null, type, objectId, null, occurredAt);
  }

  /**
   * An event for every connected user, carrying a delta.
   *
   * @param type the kind of change
   * @param objectId the id of the thing that changed, may be {@code null}
   * @param delta the payload, safe for every authenticated user to see
   * @param occurredAt when the change happened
   * @return the event
   */
  public static ServerEvent toAll(
      final String type,
      final @Nullable String objectId,
      final JsonNode delta,
      final Instant occurredAt) {
    Objects.requireNonNull(delta, "delta must not be null");
    return new ServerEvent(null, type, objectId, delta, occurredAt);
  }
}
