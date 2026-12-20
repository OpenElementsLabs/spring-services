package com.openelements.spring.base.services.serverevents;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/** A clock the test moves by hand, so nothing has to wait for wall time to pass. */
final class MutableClock extends Clock {

  static final Instant START = Instant.parse("2026-11-29T10:00:00Z");

  private Instant now;

  private final ZoneId zone;

  MutableClock() {
    this(START, ZoneId.of("UTC"));
  }

  private MutableClock(final Instant now, final ZoneId zone) {
    this.now = now;
    this.zone = zone;
  }

  void advance(final Duration amount) {
    now = now.plus(amount);
  }

  @Override
  public ZoneId getZone() {
    return zone;
  }

  @Override
  public Clock withZone(final ZoneId newZone) {
    return new MutableClock(now, newZone);
  }

  @Override
  public Instant instant() {
    return now;
  }
}
