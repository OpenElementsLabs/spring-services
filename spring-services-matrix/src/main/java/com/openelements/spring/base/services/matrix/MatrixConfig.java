package com.openelements.spring.base.services.matrix;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** Configuration for the Matrix messaging service. */
@Configuration(proxyBeanMethods = false)
@ComponentScan(basePackageClasses = MatrixConfig.class)
@EnableConfigurationProperties(MatrixProperties.class)
public class MatrixConfig {
  /** Creates the configuration. */
  public MatrixConfig() {}
}
