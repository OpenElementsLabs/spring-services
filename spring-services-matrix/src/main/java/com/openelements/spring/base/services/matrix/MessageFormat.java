package com.openelements.spring.base.services.matrix;

/**
 * MessageFormat defines how {@link MatrixService} renders the text of a Matrix message.
 *
 * <p>Usage:
 *
 * <pre>{@code
 * matrixService.sendMessage("#team-alerts:example.org", "Deployment finished");
 * matrixService.sendMessage("#team-alerts:example.org", "**Build failed** on `main`", MessageFormat.MARKDOWN);
 * }</pre>
 */
public enum MessageFormat {
  /**
   * Sends the text exactly as given. Markdown syntax such as {@code **bold**} is shown literally,
   * not formatted. This is the default.
   */
  PLAIN,

  /**
   * Treats the text as <a href="https://commonmark.org/">CommonMark</a> Markdown and sends it as
   * HTML, so clients show bold text, links, lists and code formatted. The original text is sent
   * too, as a plain-text fallback for clients that don't render HTML.
   */
  MARKDOWN
}
