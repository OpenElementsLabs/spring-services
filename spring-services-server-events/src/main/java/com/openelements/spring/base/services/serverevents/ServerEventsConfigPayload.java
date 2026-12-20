package com.openelements.spring.base.services.serverevents;

import java.util.Objects;

/**
 * The {@code oe:config} event sent on connect. The server states its own timings so that the client
 * does not carry a second copy of them that can drift.
 *
 * @param heartbeatIntervalMs how long the stream may stay idle before a comment arrives
 * @param retryMs the reconnect delay, repeated here for clients that do not read the {@code retry:}
 *     field themselves
 * @param maxPayloadBytes the largest delta the server will ever send
 * @param pollIntervalMs the delay the polling fallback uses
 * @param epoch the instance epoch, so a client can tell a reconnect to a different instance apart
 *     from a reconnect to the same one
 */
public record ServerEventsConfigPayload(
    long heartbeatIntervalMs,
    long retryMs,
    long maxPayloadBytes,
    long pollIntervalMs,
    String epoch) {

  /** Validates the payload. */
  public ServerEventsConfigPayload {
    Objects.requireNonNull(epoch, "epoch must not be null");
  }
}
