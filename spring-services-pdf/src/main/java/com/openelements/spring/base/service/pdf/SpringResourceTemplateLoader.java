package com.openelements.spring.base.service.pdf;

import freemarker.cache.TemplateLoader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import org.jspecify.annotations.NonNull;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

/**
 * Custom {@link TemplateLoader} that loads templates through Spring's {@link ResourceLoader}, so
 * template locations can use any Spring prefix such as {@code classpath:} or {@code file:}.
 *
 * <p>Template names are resolved relative to the configured location prefix, e.g. the name {@code
 * letters/confirmation.ftlx} with the prefix {@code classpath:templates/pdf/} loads {@code
 * classpath:templates/pdf/letters/confirmation.ftlx}.
 */
public class SpringResourceTemplateLoader implements TemplateLoader {
  private final ResourceLoader resourceLoader;
  private final String locationPrefix;

  /**
   * Creates a loader for the given location.
   *
   * @param resourceLoader Spring resource loader used to resolve templates
   * @param locationPrefix location of the template folder, e.g. {@code classpath:templates/pdf/}; a
   *     trailing {@code /} is added if missing
   */
  public SpringResourceTemplateLoader(
      final @NonNull ResourceLoader resourceLoader, final @NonNull String locationPrefix) {
    this.resourceLoader = resourceLoader;
    this.locationPrefix = locationPrefix;
  }

  @Override
  public Object findTemplateSource(String name) {
    final String location = locationPrefix + name;
    final Resource resource = resourceLoader.getResource(location);

    if (!resource.exists() || !resource.isReadable()) {
      return null;
    }

    return new TemplateSource(resource);
  }

  @Override
  public long getLastModified(Object templateSource) {
    try {
      return ((TemplateSource) templateSource).resource().lastModified();
    } catch (IOException exception) {
      return -1;
    }
  }

  @Override
  public Reader getReader(Object templateSource, String encoding) throws IOException {
    final TemplateSource source = (TemplateSource) templateSource;
    final InputStream inputStream = source.resource().getInputStream();

    return new InputStreamReader(inputStream, encoding);
  }

  @Override
  public void closeTemplateSource(Object templateSource) {
    // FreeMarker closes the Reader returned by getReader().
  }

  private record TemplateSource(Resource resource) {}
}
