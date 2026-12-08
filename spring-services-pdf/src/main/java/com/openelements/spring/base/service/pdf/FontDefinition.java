package com.openelements.spring.base.service.pdf;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder;
import java.util.Objects;
import org.jspecify.annotations.NonNull;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * Represent Font to make available to PDF templates.
 *
 * @param family CSS font family name that templates use to select this font
 * @param path location of the TrueType ({@code .ttf}) file, e.g. {@code
 *     classpath:fonts/AcmeSans.ttf} or {@code file:/opt/fonts/AcmeSans.ttf}
 * @param weight CSS font weight from {@value #MIN_WEIGHT} to {@value #MAX_WEIGHT}; defaults to
 *     {@code 400} (regular)
 * @param style font style; defaults to {@link FontStyle#NORMAL}
 */
public record FontDefinition(
    @NonNull String family,
    @NonNull Resource path,
    @DefaultValue("400") int weight,
    @DefaultValue("NORMAL") @NonNull FontStyle style) {
  private static final int MIN_WEIGHT = 100;
  private static final int MAX_WEIGHT = 900;

  public FontDefinition {
    Objects.requireNonNull(path, "path must not be null");
    Objects.requireNonNull(style, "style must not be null");
    Objects.requireNonNull(family, "family must not be null");

    if (family.isBlank()) {
      throw new IllegalArgumentException("family must not be blank");
    }

    if (weight < MIN_WEIGHT || weight > MAX_WEIGHT) {
      throw new IllegalArgumentException(
          "weight must be between " + MIN_WEIGHT + " and " + MAX_WEIGHT);
    }
  }

  public enum FontStyle {
    /** Upright font. */
    NORMAL(BaseRendererBuilder.FontStyle.NORMAL),
    /** Italic font. */
    ITALIC(BaseRendererBuilder.FontStyle.ITALIC),
    /** Oblique (slanted) font. */
    OBLIQUE(BaseRendererBuilder.FontStyle.OBLIQUE);

    public final BaseRendererBuilder.FontStyle renderStyle;

    FontStyle(BaseRendererBuilder.FontStyle renderStyle) {
      this.renderStyle = renderStyle;
    }
  }
}
