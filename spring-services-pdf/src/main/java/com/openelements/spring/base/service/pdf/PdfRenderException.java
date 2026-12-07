package com.openelements.spring.base.service.pdf;

public class PdfRenderException extends RuntimeException {
  public PdfRenderException(final String message) {
    super(message);
  }

  public PdfRenderException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
