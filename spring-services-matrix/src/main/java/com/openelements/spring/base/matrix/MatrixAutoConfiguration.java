package com.openelements.spring.base.matrix;

import com.openelements.spring.base.services.matrix.MatrixConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

/**
 * AutoConfiguration for the {@code spring-services-matrix} module.
 *
 * <p>Adding {@code spring-services-matrix} (or {@code spring-services-all}) as a dependency is
 * enough to make {@link com.openelements.spring.base.services.matrix.MatrixService} available
 * for injection. This class imports {@link MatrixConfig}, which binds the
 * {@code open-elements.matrix.*} properties and registers the service.
 *
 * <p>Registered through this module's
 * {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}.
 *  Spring therefore applies it automatically, and {@code MatrixService} is registered
 *  whenever the module is on the classpath. No {@code @Import} or component scan is needed in
 *  the application.
 */
@AutoConfiguration
@Import(MatrixConfig.class)
public class MatrixAutoConfiguration {
  /**
   * Creates the autoconfiguration.
   */
  public MatrixAutoConfiguration() {}
}
