package com.openelements.spring.base.services.ai;

/**
 * Thrown when a call through {@link AiService} does not produce an answer.
 *
 * <p>The base type covers a failed call to the API (network, authentication, rate limit, server
 * error). Its subtypes name the two cases a caller may want to tell apart: {@link
 * AiUnavailableException} (nothing configured, retrying is pointless) and {@link
 * AiResponseFormatException} (the model answered, but not in the requested form; retrying may
 * help).
 *
 * <p>Messages never contain the prompt or the answer: both may hold personal data.
 */
public class AiException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what went wrong, without prompt or answer text
   */
  public AiException(final String message) {
    super(message);
  }

  /**
   * Creates the exception.
   *
   * @param message what went wrong, without prompt or answer text
   * @param cause the underlying failure
   */
  public AiException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
