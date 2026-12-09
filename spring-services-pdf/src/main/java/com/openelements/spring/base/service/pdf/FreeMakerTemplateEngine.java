package com.openelements.spring.base.service.pdf;

import freemarker.cache.TemplateLoader;
import freemarker.template.Configuration;
import freemarker.template.Template;
import freemarker.template.TemplateExceptionHandler;
import java.io.StringWriter;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.NonNull;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

@Component
public class FreeMakerTemplateEngine {
  private final Configuration configuration;

  FreeMakerTemplateEngine(
      final @NonNull PdfProperties props, final @NonNull ResourceLoader resourceLoader) {
    this.configuration = createConfiguration(props, resourceLoader);
  }

  public String process(
      @NonNull final String template,
      @NonNull final Map<String, Object> model,
      @NonNull final Locale locale) {
    Objects.requireNonNull(template, "template must not be null");
    Objects.requireNonNull(model, "model must not be null");
    Objects.requireNonNull(locale, "locale must not be null");

    try {
      final Template freeMakerTemplate = configuration.getTemplate(template + ".ftlx", locale);
      final StringWriter writer = new StringWriter();

      freeMakerTemplate.process(model, writer);
      return writer.toString();
    } catch (Exception e) {
      throw new PdfException("Unable to process PDF template: " + template, e);
    }
  }

  private Configuration createConfiguration(
      @NonNull final PdfProperties props, @NonNull final ResourceLoader resourceLoader) {
    final TemplateLoader templateLoader =
        new SpringResourceTemplateLoader(resourceLoader, props.templateLocation());
    final Configuration configuration = new Configuration(Configuration.VERSION_2_3_34);
    configuration.setTemplateLoader(templateLoader);
    configuration.setDefaultEncoding("UTF-8");
    configuration.setLocalizedLookup(false);
    configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
    return configuration;
  }
}
