package com.openelements.spring.base.service.pdf;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import freemarker.cache.ClassTemplateLoader;
import freemarker.core.TemplateClassResolver;
import freemarker.core.XHTMLOutputFormat;
import freemarker.template.Configuration;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import freemarker.template.TemplateExceptionHandler;
import freemarker.template.TemplateNotFoundException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.util.Map;
import java.util.Objects;
import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;

@Service
public class PdfService {
  private static final String TEMPLATE_EXTENSION = ".ftlx";
  private static final String TEMPLATE_ROOT = "templates/pdf";

  private Configuration freeMaker;

  public PdfService(PdfProperties props) {
    this.freeMaker = new Configuration(Configuration.VERSION_2_3_35);
    this.freeMaker.setDefaultEncoding("UTF-8");
    this.freeMaker.setTemplateLoader(
        new ClassTemplateLoader(PdfService.class.getClassLoader(), TEMPLATE_ROOT));
    freeMaker.setRecognizeStandardFileExtensions(false);
    freeMaker.setOutputFormat(XHTMLOutputFormat.INSTANCE);
    freeMaker.setLocalizedLookup(false);
    freeMaker.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
    freeMaker.setLogTemplateExceptions(false);
    freeMaker.setWrapUncheckedExceptions(true);
    freeMaker.setFallbackOnNullLoopVariable(false);
    freeMaker.setNewBuiltinClassResolver(TemplateClassResolver.ALLOWS_NOTHING_RESOLVER);
    freeMaker.setAPIBuiltinEnabled(false);
  }

  public byte[] render(@NonNull String template, @NonNull Map<String, Object> model) {
    Objects.requireNonNull(template, "template must not be null");
    Objects.requireNonNull(model, "model must not be null");

    return null;
  }

  /** Runs FreeMarker: template + model → XHTML string. */
  private String processTemplate(final String template, final Map<String, Object> model) {
    try {
      final Template t = freeMaker.getTemplate(template + TEMPLATE_EXTENSION);
      final StringWriter out = new StringWriter();
      t.process(model, out);
      return out.toString();
    } catch (final TemplateNotFoundException e) {
      throw new PdfRenderException("Template not found: " + template, e);
    } catch (final TemplateException e) {
      throw new PdfRenderException("Template " + template + " failed: " + e.getMessage(), e);
    } catch (final IOException e) {
      throw new PdfRenderException("Template " + template + " could not be read", e);
    }
  }

  /** Lays out the HTML and writes the PDF into memory. */
  private byte[] toPdf(final String html) {
    final Document document = W3CDom.convert(Jsoup.parse(html));
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    final PdfRendererBuilder builder = new PdfRendererBuilder();
    builder.useFastMode();
    builder.withW3cDocument(document, "classpath:/" + TEMPLATE_ROOT + "/");
    builder.toStream(out);
    try {
      builder.run();
    } catch (final IOException | RuntimeException e) {
      throw new PdfRenderException("Layout failed: " + e.getMessage(), e);
    }
    return out.toByteArray();
  }
}
