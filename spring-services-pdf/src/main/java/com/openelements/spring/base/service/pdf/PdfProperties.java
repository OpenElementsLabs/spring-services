package com.openelements.spring.base.service.pdf;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration of the PDF module, bound from {@code openelements.pdf.*}.
 *
 * @param defaultLocale locale used for rendering when neither the {@code PdfOptions} nor the
 *     current request provide one; defaults to {@code en}
 * @param conformance Conformance level of generated documents; defaults to {@code pdf-a-2b}. Use
 *     {@code none} for plain PDF.
 * @param templateLocation location of the application's PDF templates; supports {@code classpath:}
 *     and {@code file:} prefixes. Defaults to {@code classpath:templates/pdf/}
 * @param fonts additional fonts to register next to the bundled DejaVu Sans fonts
 */
@ConfigurationProperties(prefix = "openelements.pdf")
public record PdfProperties(
    @DefaultValue("en") Locale defaultLocale,
    @DefaultValue("pdf-a-3a") PdfConformance conformance,
    @DefaultValue("classpath:templates/pdf/") String templateLocation,
    @DefaultValue List<FontDefinition> fonts) {
  public PdfProperties {
    Objects.requireNonNull(defaultLocale, "defaultLocale must not be null");
    Objects.requireNonNull(conformance, "conformance must not be null");
    Objects.requireNonNull(templateLocation, "templateLocation must not be null");

    if (templateLocation.isBlank()) {
      throw new IllegalArgumentException("templateLocation must not be blank");
    }
    if (!templateLocation.endsWith("/")) {
      templateLocation = templateLocation + "/";
    }

    fonts = List.copyOf(fonts);
  }
}
