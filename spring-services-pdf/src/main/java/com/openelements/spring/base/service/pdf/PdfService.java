package com.openelements.spring.base.service.pdf;

import java.io.ByteArrayOutputStream;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;

@Service
public class PdfService {
  private final FreeMakerTemplateEngine templateEngine;
  private final PdfRenderer renderer;

  public PdfService(
      final @NonNull FreeMakerTemplateEngine templateEngine, final @NonNull PdfRenderer renderer) {
    this.templateEngine = templateEngine;
    this.renderer = renderer;
  }

  public byte[] render(@NonNull String template, @NonNull Map<String, Object> model) {
    Objects.requireNonNull(template, "template must not be null");
    Objects.requireNonNull(model, "model must not be null");

    final String html = templateEngine.process(template, model, Locale.ENGLISH);

    ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
    renderer.render(html, outputStream);
    return outputStream.toByteArray();
  }
}
