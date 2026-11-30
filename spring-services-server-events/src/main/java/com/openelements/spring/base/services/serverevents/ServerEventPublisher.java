package com.openelements.spring.base.services.serverevents;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Publishes signals to connected browsers. This is the bean an application injects.
 *
 * <p>A signal names a type and the id of what changed; the client refetches over the application's
 * own REST API. Nothing here says anything about transports, connections or who is currently
 * online — an event for a user who is not connected is simply buffered for the replay window and
 * then forgotten.
 *
 * <h2>What may go into a delta</h2>
 *
 * <p>A {@code delta} is delivered to the recipient as published, without any further authorization
 * step. It must therefore contain only what that recipient is already allowed to read — and for
 * {@code publishToAll}, only what <em>every</em> authenticated user may read. Where that is not
 * obviously true, publish the signal without a delta and let the refetch apply the application's
 * own rules.
 *
 * <h2>Example</h2>
 *
 * {@snippet :
 * public void rename(final UUID recordingId, final String name) {
 *   final Recording recording = repository.rename(recordingId, name);
 *   publisher.publish(recording.ownerSub(), "recording.updated", recordingId.toString());
 * }
 * }
 */
public interface ServerEventPublisher {

  /**
   * Signals a change to one user.
   *
   * @param sub the recipient's OIDC subject
   * @param type the kind of change; must not start with {@code oe:}
   * @param id the id of what changed, may be {@code null}
   * @throws IllegalArgumentException if the type is blank or uses the reserved prefix
   */
  void publish(String sub, String type, @Nullable String id);

  /**
   * Signals a change to one user, with a payload.
   *
   * @param sub the recipient's OIDC subject
   * @param type the kind of change; must not start with {@code oe:}
   * @param id the id of what changed, may be {@code null}
   * @param delta the payload; must contain only what the recipient may read
   * @throws IllegalArgumentException if the type is invalid, or the delta exceeds
   *     {@code openelements.server-events.max-payload}
   */
  void publish(String sub, String type, @Nullable String id, JsonNode delta);

  /**
   * Signals a change to every connected user.
   *
   * @param type the kind of change; must not start with {@code oe:}
   * @param id the id of what changed, may be {@code null}
   * @throws IllegalArgumentException if the type is blank or uses the reserved prefix
   */
  void publishToAll(String type, @Nullable String id);

  /**
   * Signals a change to every connected user, with a payload.
   *
   * @param type the kind of change; must not start with {@code oe:}
   * @param id the id of what changed, may be {@code null}
   * @param delta the payload; must be safe for every authenticated user to see
   * @throws IllegalArgumentException if the type is invalid, or the delta exceeds
   *     {@code openelements.server-events.max-payload}
   */
  void publishToAll(String type, @Nullable String id, JsonNode delta);
}
