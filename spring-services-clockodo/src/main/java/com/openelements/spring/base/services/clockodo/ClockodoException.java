package com.openelements.spring.base.services.clockodo;

import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;

/**
 * Unchecked exception thrown when a request to the Clockodo API fails.
 *
 * <p>When Clockodo answered with an error status, {@link #statusCode()} holds it and the message
 * contains the response body. When Clockodo could not be reached or its response could not be read,
 * {@link #statusCode()} is empty and the cause holds the underlying exception.
 */
public class ClockodoException extends RuntimeException {

  /** HTTP status Clockodo answered with, or {@code null} if there was no usable response. */
  private final @Nullable Integer statusCode;

  /**
   * Creates an exception for an error status returned by Clockodo.
   *
   * @param statusCode the HTTP status code of the response
   * @param message the detail message
   */
  public ClockodoException(final int statusCode, final String message) {
    super(message);
    this.statusCode = statusCode;
  }

  /**
   * Creates an exception for a request that did not produce a usable response.
   *
   * @param message the detail message
   * @param cause the underlying exception
   */
  public ClockodoException(final String message, final Throwable cause) {
    super(message, cause);
    this.statusCode = null;
  }

  /**
   * Returns the HTTP status code Clockodo answered with.
   *
   * @return the status code, or empty if Clockodo did not answer with an error status
   */
  public OptionalInt statusCode() {
    return statusCode == null ? OptionalInt.empty() : OptionalInt.of(statusCode);
  }
}
