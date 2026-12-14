package com.openelements.spring.base.service.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

public class FreeMakerTemplateEngineTest {
  private FreeMakerTemplateEngine templateEngine;

  @BeforeEach
  void setUp() {
    final PdfProperties props =
        new PdfProperties(
            Locale.ENGLISH,
            PdfConformance.PDF_A_3A,
            false,
            List.of("classpath:templates/pdf"),
            List.of());
    templateEngine = new FreeMakerTemplateEngine(props, new DefaultResourceLoader());
  }

  @Test
  void shouldProcessSimpleTemplate() {
    final String result = templateEngine.process("simple", Map.of("name", "PDF"), Locale.ENGLISH);
    assertThat(result).isNotNull().isEqualTo("Hello PDF!");
  }

  @Test
  void shouldThrowPdfExceptionWhenTemplateDoesNotExist() {
    assertThatThrownBy(() -> templateEngine.process("missing", Map.of(), Locale.ENGLISH))
        .isInstanceOf(PdfException.class)
        .hasMessageContaining("Unable to process PDF template");
  }

  @Test
  void shouldProcessHtmlTemplate() {
    final Map<String, Object> model =
        Map.of("title", "Invoice", "customer", Map.of("name", "John"), "invoiceNumber", "INV-001");
    final String result = templateEngine.process("invoice", model, Locale.ENGLISH);

    assertThat(result)
        .contains("<!DOCTYPE html>")
        .contains("<title>Invoice</title>")
        .contains("<h1>Invoice</h1>")
        .contains("<p>Hello John!</p>")
        .contains("INV-001");
  }
}
