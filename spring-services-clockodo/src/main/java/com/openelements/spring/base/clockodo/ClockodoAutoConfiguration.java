package com.openelements.spring.base.clockodo;

import com.openelements.spring.base.services.clockodo.ClockodoProperties;
import com.openelements.spring.base.services.clockodo.ClockodoService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for the optional Clockodo client.
 *
 * <p>Registered through this module's {@code
 * META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}, but gated on
 * {@code open-elements.clockodo.enabled=true} rather than on classpath presence: the client cannot
 * work without credentials, and self-activation would fail the start-up of every application that
 * consumes {@code spring-services-all} without configuring them.
 *
 * <p>The bean is guarded by {@link ConditionalOnMissingBean}, so an application can replace the
 * {@link ClockodoService} with its own bean, for example a stub in its tests.
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "open-elements.clockodo", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(ClockodoProperties.class)
public class ClockodoAutoConfiguration {

  /** Creates the auto-configuration. */
  public ClockodoAutoConfiguration() {}

  /**
   * The client for the Clockodo API.
   *
   * @param properties the configuration
   * @return the service
   */
  @Bean
  @ConditionalOnMissingBean
  public ClockodoService clockodoService(final ClockodoProperties properties) {
    return new ClockodoService(properties);
  }
}
