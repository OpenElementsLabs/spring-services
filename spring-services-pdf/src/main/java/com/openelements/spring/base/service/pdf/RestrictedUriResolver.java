package com.openelements.spring.base.service.pdf;

import com.openhtmltopdf.extend.FSUriResolver;
import java.net.URL;
import java.nio.file.Path;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resolves resources referenced by a template ({@code <img src>}, {@code <link href>}, CSS {@code
 * url()}) and refuses everything that could reach the network.
 *
 * <p>Only Allowed: {@code classpath:}, {@code data:}, and {@code file:} below a configured root.
 * Anything else, notably {@code http(s):}, resolves to {@code null}, which openhtmltopdf treats as
 * "not loadable".
 */
final class RestrictedUriResolver implements FSUriResolver {
  private static final Logger LOG = LoggerFactory.getLogger(RestrictedUriResolver.class);
  private final Path fileRoot;

  /**
   * @param fileRoot the only directory {@code file:} URIs may point into, or {@code null} to reject
   *     all {@code file:} URIs
   */
  RestrictedUriResolver(final Path fileRoot) {
    this.fileRoot = fileRoot == null ? null : fileRoot.toAbsolutePath().normalize();
  }

  @Override
  public String resolveURI(final String baseUri, final String uri) {
    if (uri == null || uri.isBlank()) {
      return null;
    }
    final String lower = uri.toLowerCase(Locale.ROOT);
    if (lower.startsWith("data:")) {
      return uri;
    }
    if (lower.startsWith("classpath:")) {
      final String path = uri.substring("classpath:".length()).replaceFirst("^/+", "");
      final URL resource = RestrictedUriResolver.class.getClassLoader().getResource(path);
      return resource == null ? null : resource.toExternalForm();
    }
    if (lower.startsWith("file:") && fileRoot != null) {
      final Path target = Path.of(java.net.URI.create(uri)).toAbsolutePath().normalize();
      return target.startsWith(fileRoot) ? target.toUri().toString() : null;
    }
    LOG.warn("[Blocked resource URI: {}", uri);
    return null;
  }
}
