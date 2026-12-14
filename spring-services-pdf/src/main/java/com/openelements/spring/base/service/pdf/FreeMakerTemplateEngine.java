package com.openelements.spring.base.service.pdf;

import freemarker.cache.MultiTemplateLoader;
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
import org.springframework.ui.freemarker.SpringTemplateLoader;

/**
 * Renders PDF templates written in FreeMarker into an XHTML string.
 *
 * <p>Templates are looked up by name, without file extension, in the locations configured in {@code
 * openelements.pdf.template-locations}. The locations are searched in the configured order and the
 * first match wins, so an application can override individual templates (for example from the file
 * system) and fall back to others on the classpath.
 */
@Component
final class FreeMakerTemplateEngine {
  private final Configuration configuration;

  FreeMakerTemplateEngine(
      final @NonNull PdfProperties props, final @NonNull ResourceLoader resourceLoader) {
    this.configuration = createConfiguration(props, resourceLoader);
  }

  /**
   * Renders a template with the given model.
   *
   * @param template name of the template relative to a template location, without extension, for
   *     example {@code letters/confirmation} for {@code letters/confirmation.ftlx}
   * @param model the values available in the template
   * @param locale locale used for number, date and message formatting
   * @return the rendered XHTML
   * @throws PdfException if the template cannot be found, parsed or rendered
   */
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

  /** Creates the FreeMarker configuration. */
  private Configuration createConfiguration(
      @NonNull final PdfProperties props, @NonNull final ResourceLoader resourceLoader) {
    final TemplateLoader[] templateLoaders =
        props.templateLocations().stream()
            .map(l -> new SpringTemplateLoader(resourceLoader, l))
            .toArray(TemplateLoader[]::new);

    final Configuration configuration = new Configuration(Configuration.VERSION_2_3_34);
    configuration.setTemplateLoader(new MultiTemplateLoader(templateLoaders));
    configuration.setDefaultEncoding("UTF-8");
    configuration.setLocalizedLookup(false);
    configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
    return configuration;
  }
}
