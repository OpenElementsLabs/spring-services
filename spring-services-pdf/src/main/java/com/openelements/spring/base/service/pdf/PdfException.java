package com.openelements.spring.base.service.pdf;

/**
 * Unchecked exception thrown when PDF cannot be generated, for example because a template is
 * missing or invalid, rendering fails, or the output cannot be written.
 */
public class PdfException extends RuntimeException {
  /**
   * Creates an exception with the given message.
   *
   * @param message description of the problem
   */
  public PdfException(final String message) {
    super(message);
  }

  /**
   * Creates an exception with the given message and cause.
   *
   * @param message description of the problem
   * @param cause the underlying error
   */
  public PdfException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
