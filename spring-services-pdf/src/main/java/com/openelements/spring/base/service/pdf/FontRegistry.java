package com.openelements.spring.base.service.pdf;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.jspecify.annotations.NonNull;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * Register font available to the PDF renderer and registers them with each new {@link
 * PdfRendererBuilder}.
 *
 * <p>Contains the bundled DejaVu Sans fonts, followed by the fonts configured in {@code
 * openelements.pdf.fonts}. All font files are read once, at startup; a missing or unreadable file
 * makes the application fail to start.
 */
@Component
public final class FontRegistry {
  private static final String BUNDLE_PATH = "META-INF/spring-services/pdf/fonts/";
  private static final List<FontDefinition> DEFAULT_BUNDLE =
      List.of(
          new FontDefinition(
              "DejaVu Sans",
              new ClassPathResource(BUNDLE_PATH + "DejaVuSans.ttf"),
              400,
              FontDefinition.FontStyle.NORMAL),
          new FontDefinition(
              "DejaVu Sans",
              new ClassPathResource(BUNDLE_PATH + "DejaVuSans-Bold.ttf"),
              700,
              FontDefinition.FontStyle.NORMAL));

  private final Map<FontDefinition, byte[]> fonts;

  public FontRegistry(final @NonNull PdfProperties props) {
    final List<FontDefinition> defs = new ArrayList<>(DEFAULT_BUNDLE);
    defs.addAll(props.fonts());

    this.fonts = defs.stream().collect(Collectors.toMap((f) -> f, FontRegistry::loadFont));
  }

  /**
   * Apply all the available fonts to the PdfRenderBuilder.
   *
   * @param builder the PdfRenderBuilder
   */
  void applyFonts(final @NonNull PdfRendererBuilder builder) {
    Objects.requireNonNull(builder, "builder must not be null");

    fonts.forEach(
        (def, bytes) ->
            builder.useFont(
                () -> new ByteArrayInputStream(bytes),
                def.family(),
                def.weight(),
                def.style().renderStyle,
                true));
  }

  /** Load font from the .tff file */
  private static byte[] loadFont(final @NonNull FontDefinition def) {
    final Resource res = def.path();
    if (!res.exists() || !res.isReadable()) {
      throw new IllegalStateException(
          "Unable to load Font '" + def.family() + "' : " + res.getDescription());
    }

    try (InputStream in = res.getInputStream()) {
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot read PDF font " + res.getDescription(), e);
    }
  }
}
