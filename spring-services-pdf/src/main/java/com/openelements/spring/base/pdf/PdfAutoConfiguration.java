package com.openelements.spring.base.pdf;

import com.openelements.spring.base.service.pdf.PdfConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

/** AutoConfiguration for the {@code spring-services-pdf} module. */
@AutoConfiguration
@Import(PdfConfig.class)
public class PdfAutoConfiguration {
  /** Create autoconfiguration */
  public PdfAutoConfiguration() {}
}
