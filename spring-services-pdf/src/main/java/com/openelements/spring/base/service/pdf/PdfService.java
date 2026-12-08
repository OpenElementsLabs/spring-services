package com.openelements.spring.base.service.pdf;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;

@Service
public class PdfService {
  private final FreeMakerTemplateEngine templateEngine;
  private final PdfRenderer renderer;
  private final List<TemplateModelContributor> contributors;

  public PdfService(
      final @NonNull FreeMakerTemplateEngine templateEngine,
      final @NonNull PdfRenderer renderer,
      final @NonNull List<TemplateModelContributor> contributors) {
    this.templateEngine = templateEngine;
    this.renderer = renderer;
    this.contributors = contributors;
  }

  public byte[] render(@NonNull String template, @NonNull Map<String, Object> model) {
    Objects.requireNonNull(template, "template must not be null");
    Objects.requireNonNull(model, "model must not be null");

    for (TemplateModelContributor contributor : contributors) {
      contributor.contribute(model);
    }

    final String html = templateEngine.process(template, model, Locale.ENGLISH);

    ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
    renderer.render(html, outputStream);
    return outputStream.toByteArray();
  }
}
