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
 * @param conformance Conformance level of generated documents; defaults to {@code PDF_A_2B}. Use
 *     {@code none} for plain PDF
 * @param accessible whether generated documents are tagged for accessibility (PDF/UA), so that
 *     screen readers can read them in the correct order. Templates must then set {@code lang} and
 *     {@code <title>}, provide {@code alt} text for images and use semantic markup. Always enabled
 *     for {@code PDF_A_3A}, which requires a tagged PDF; defaults to {@code false}
 * @param templateLocations locations of the application's PDF templates; supports {@code
 *     classpath:} and {@code file:} prefixes. Defaults to {@code classpath:templates/pdf}
 * @param fonts additional fonts to register next to the bundled DejaVu Sans fonts
 */
@ConfigurationProperties(prefix = "openelements.pdf")
public record PdfProperties(
    @DefaultValue("en") Locale defaultLocale,
    @DefaultValue("PDF_A_2B") PdfConformance conformance,
    @DefaultValue("false") boolean accessible,
    @DefaultValue("classpath:templates/pdf") List<String> templateLocations,
    @DefaultValue List<FontDefinition> fonts) {
  public PdfProperties {
    Objects.requireNonNull(defaultLocale, "defaultLocale must not be null");
    Objects.requireNonNull(conformance, "conformance must not be null");
    Objects.requireNonNull(templateLocations, "templateLocation must not be null");

    if (templateLocations.isEmpty()) {
      throw new IllegalArgumentException("templateLocations must not be empty");
    }
    templateLocations =
        templateLocations.stream()
            .map(location -> location.endsWith("/") ? location : location + "/")
            .toList();

    fonts = List.copyOf(fonts);
  }
}
