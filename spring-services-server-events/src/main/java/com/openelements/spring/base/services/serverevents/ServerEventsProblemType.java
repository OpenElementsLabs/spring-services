package com.openelements.spring.base.services.serverevents;

import com.openelements.spring.base.problem.ProblemType;
import org.springframework.http.HttpStatus;

/** The RFC 9457 problem types the server-events endpoints produce. */
public enum ServerEventsProblemType implements ProblemType {

  /**
   * The request is authenticated, but not by a JWT. An API-key principal carries no subject, so
   * there is nothing to address a stream to.
   */
  UNSUPPORTED_AUTHENTICATION(
      "server-events-unsupported-authentication",
      HttpStatus.FORBIDDEN,
      "Server events require a user"),

  /** The per-user or the instance-wide connection limit is exhausted. */
  TOO_MANY_CONNECTIONS(
      "server-events-too-many-connections",
      HttpStatus.TOO_MANY_REQUESTS,
      "Too many server-event connections");

  private final String slug;

  private final HttpStatus status;

  private final String title;

  ServerEventsProblemType(final String slug, final HttpStatus status, final String title) {
    this.slug = slug;
    this.status = status;
    this.title = title;
  }

  @Override
  public String slug() {
    return slug;
  }

  @Override
  public HttpStatus status() {
    return status;
  }

  @Override
  public String title() {
    return title;
  }
}
