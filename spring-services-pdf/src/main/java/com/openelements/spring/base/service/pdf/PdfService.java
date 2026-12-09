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

    final ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
    render(template, model, outputStream);
    return outputStream.toByteArray();
  }

  public void render(
      final @NonNull String template,
      final @NonNull Map<String, Object> model,
      final @NonNull ByteArrayOutputStream outputStream) {
    Objects.requireNonNull(template, "template must not be null");
    Objects.requireNonNull(model, "model must not be null");
    Objects.requireNonNull(outputStream, "outputStream must not be null");

    for (TemplateModelContributor contributor : contributors) {
      contributor.contribute(model);
    }

    final String html = templateEngine.process(template, model, Locale.ENGLISH);
    renderer.render(html, outputStream);
  }

  public byte[] renderHtml(final @NonNull String html) {
    Objects.requireNonNull(html, "html must not be null");
    final ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
    renderHtml(html, outputStream);
    return outputStream.toByteArray();
  }

  public void renderHtml(
      final @NonNull String html, final @NonNull ByteArrayOutputStream outputStream) {
    Objects.requireNonNull(html, "html must not be null");
    Objects.requireNonNull(outputStream, "outputStream must not be null");
    renderer.render(html, outputStream);
  }
}
