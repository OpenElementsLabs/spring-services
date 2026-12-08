package com.openelements.spring.base.service.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;

@DisplayName("PdfConfig — application startup")
public class PdfConfigTest {
  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(PdfConfig.class))
          .withUserConfiguration(PdfService.class);

  @Test
  void startWithoutConfiguration() {
    contextRunner.run(
        context -> {
          assertThat(context)
              .hasNotFailed()
              .hasSingleBean(PdfService.class)
              .hasSingleBean(PdfProperties.class);

          final PdfProperties props = context.getBean(PdfProperties.class);
          assertThat(props.locale()).isNotNull().isEqualTo(Locale.of("en"));
          assertThat(props.templatePath()).isNotNull().isEqualTo("classpath:templates/pdf/");
          assertThat(props.conformance()).isNotNull().isEqualTo(PdfConformance.PDF_A_3A);
          assertThat(props.fonts()).isNotNull().isEmpty();
        });
  }

  @Test
  void startWithConfiguration() {
    contextRunner
        .withPropertyValues(
            "openelements.pdf.locale=de_DE",
            "openelements.pdf.template-path=file:templates/",
            "openelements.pdf.conformance=pdf-a-2b",
            "openelements.pdf.fonts[0].family=Acme Sans",
            "openelements.pdf.fonts[0].path=classpath:AcmeSans-Regular.ttf",
            "openelements.pdf.fonts[0].weight=400",
            "openelements.pdf.fonts[0].style=normal")
        .run(
            context -> {
              assertThat(context)
                  .hasNotFailed()
                  .hasSingleBean(PdfService.class)
                  .hasSingleBean(PdfProperties.class);

              final PdfProperties props = context.getBean(PdfProperties.class);
              assertThat(props.locale()).isNotNull().isEqualTo(Locale.of("de", "DE"));
              assertThat(props.templatePath()).isNotNull().isEqualTo("file:templates");
              assertThat(props.conformance()).isNotNull().isEqualTo(PdfConformance.PDF_A_2B);
              assertThat(props.fonts()).isNotNull().hasSize(1);

              final FontDefinition font = props.fonts().getFirst();
              assertThat(font.family()).isNotNull().isEqualTo("Acme Sans");
              assertThat(font.path())
                  .isNotNull()
                  .isEqualTo(new ClassPathResource("AcmeSans-Regular.ttf"));
              assertThat(font.weight()).isEqualTo(400);
              assertThat(font.style()).isEqualTo(BaseRendererBuilder.FontStyle.NORMAL);
            });
  }
}
