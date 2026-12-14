package com.openelements.spring.base.service.pdf;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import jakarta.annotation.Nonnull;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.io.OutputStream;
import java.util.Objects;
import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;

/**
 * Converts XHTML into a PDF document using openhtmltopdf.
 *
 * <p>For every document this renderer:
 *
 * <ul>
 *   <li>normalises the HTML into well-formed XHTML, so lenient HTML such as {@code <br>} or {@code
 *       &nbsp;} is accepted;
 *   <li>registers all fonts from the {@link FontRegistry}, which are embedded as subsets;
 * </ul>
 */
@Component
final class PdfRenderer {
  private static final byte[] SRGB_PROFILE = ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();

  private final FontRegistry fontRegistry;

  PdfRenderer(final @Nonnull FontRegistry fontRegistry) {
    this.fontRegistry = fontRegistry;
  }

  /**
   * Renders the given HTML as a PDF document into the output stream.
   *
   * @param html the HTML to render; may be lenient HTML
   * @param outputStream the stream the PDF is written to; it is not closed
   * @throws PdfException if the document cannot be rendered
   */
  public void render(final @Nonnull String html, final @Nonnull OutputStream outputStream) {
    Objects.requireNonNull(html, "html must not be null");
    Objects.requireNonNull(outputStream, "outputStream must not be null");

    try {
      Jsoup.parse(html);
      final PdfRendererBuilder builder = new PdfRendererBuilder();
      builder.withW3cDocument(toXhtml(html), null);
      builder.useColorProfile(SRGB_PROFILE);
      builder.toStream(outputStream);

      fontRegistry.applyFonts(builder);
      builder.run();
    } catch (Exception e) {
      throw new PdfException("Unable to generate PDF document", e);
    }
  }

  static @NonNull Document toXhtml(final @NonNull String html) {
    Objects.requireNonNull(html, "html must not be null");
    return new W3CDom().fromJsoup(Jsoup.parse(html));
  }
}
