package com.openelements.spring.base.services.matrix;

/**
 * Unchecked exception thrown when {@link MatrixService} cannot send a message to a Matrix room.
 */
public class MatrixException extends RuntimeException {
  /**
   * Creates a new exception with the given detail message.
   *
   * @param message the detail message describing message sending failure
   */
  public MatrixException(String message) {
    super(message);
  }

  /**
   * Creates a new exception with the given detail message and cause.
   *
   * @param message the detail message describing why the message could not be sent
   * @param cause   the underlying exception cause of the failure
   */
  public MatrixException(String message, Throwable cause) {
    super(message, cause);
  }
}
