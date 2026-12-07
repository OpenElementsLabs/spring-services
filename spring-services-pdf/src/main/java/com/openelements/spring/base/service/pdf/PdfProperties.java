package com.openelements.spring.base.service.pdf;

import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "openelements.pdf")
public record PdfProperties(
    @DefaultValue("en") Locale locale,
    @DefaultValue("classpath:/templates/pdf/") String templatePath) {}
