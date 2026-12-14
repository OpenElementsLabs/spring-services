package com.openelements.spring.base.service.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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
          assertThat(props.defaultLocale()).isNotNull().isEqualTo(Locale.of("en"));
          assertThat(props.templateLocations())
              .isNotEmpty()
              .hasSize(1)
              .isEqualTo(List.of("classpath:templates/pdf/"));
          assertThat(props.conformance()).isNotNull().isEqualTo(PdfConformance.PDF_A_2B);
          assertThat(props.fonts()).isNotNull().isEmpty();
        });
  }

  @Test
  void startWithConfiguration() {
    contextRunner
        .withPropertyValues(
            "openelements.pdf.default-locale=de_DE",
            "openelements.pdf.template-locations[0]=file:templates/",
            "openelements.pdf.template-locations[1]=classpath:templates/",
            "openelements.pdf.conformance=PDF_A_3A",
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
              assertThat(props.defaultLocale()).isNotNull().isEqualTo(Locale.of("de", "DE"));
              assertThat(props.templateLocations())
                  .isNotEmpty()
                  .hasSize(2)
                  .isNotNull()
                  .isEqualTo(List.of("file:templates/", "classpath:templates/"));
              assertThat(props.conformance()).isNotNull().isEqualTo(PdfConformance.PDF_A_3A);
              assertThat(props.fonts()).isNotNull().hasSize(1);

              final FontDefinition font = props.fonts().getFirst();
              assertThat(font.family()).isNotNull().isEqualTo("Acme Sans");
              assertThat(font.path())
                  .isNotNull()
                  .isEqualTo(new ClassPathResource("AcmeSans-Regular.ttf"));
              assertThat(font.weight()).isEqualTo(400);
              assertThat(font.style()).isEqualTo(FontDefinition.FontStyle.NORMAL);
            });
  }
}
