package com.openelements.spring.base.service.pdf;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ComponentScan(basePackageClasses = PdfConfig.class)
@EnableConfigurationProperties(PdfProperties.class)
public class PdfConfig {
  public PdfConfig() {}
}
