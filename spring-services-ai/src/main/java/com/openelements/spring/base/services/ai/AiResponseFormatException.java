package com.openelements.spring.base.services.ai;

/**
 * Thrown by {@link AiService} when the model answered, but the answer is empty or cannot be parsed
 * into the requested type. Models are not deterministic, so a retry may succeed.
 */
public class AiResponseFormatException extends AiException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what went wrong, without the answer text
   */
  public AiResponseFormatException(final String message) {
    super(message);
  }

  /**
   * Creates the exception.
   *
   * @param message what went wrong, without the answer text
   * @param cause the parse failure
   */
  public AiResponseFormatException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
