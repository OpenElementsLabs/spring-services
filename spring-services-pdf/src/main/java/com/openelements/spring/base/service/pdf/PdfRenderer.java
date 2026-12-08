package com.openelements.spring.base.service.pdf;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import jakarta.annotation.Nonnull;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.io.OutputStream;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
public final class PdfRenderer {
  private static final byte[] SRGB_PROFILE = ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();

  private final FontRegistry fontRegistry;

  public PdfRenderer(final @Nonnull FontRegistry fontRegistry) {
    this.fontRegistry = fontRegistry;
  }

  public void render(final @Nonnull String html, final @Nonnull OutputStream outputStream) {
    Objects.requireNonNull(html, "html must not be null");
    Objects.requireNonNull(outputStream, "outputStream must not be null");

    try {
      final PdfRendererBuilder builder = new PdfRendererBuilder();
      builder.withHtmlContent(html, null);
      builder.useColorProfile(SRGB_PROFILE);
      builder.toStream(outputStream);

      fontRegistry.applyFonts(builder);
      builder.run();
    } catch (Exception e) {
      throw new PdfException("Unable to generate PDF document", e);
    }
  }
}
