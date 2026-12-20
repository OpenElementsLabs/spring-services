package com.openelements.spring.base.services.ai;

/**
 * Thrown by {@link AiService} when no chat model is configured; see {@link
 * AiService#isAvailable()}.
 */
public class AiUnavailableException extends AiException {

  private static final long serialVersionUID = 1L;

  /** Creates the exception. */
  public AiUnavailableException() {
    super("No AI chat model is configured");
  }
}
