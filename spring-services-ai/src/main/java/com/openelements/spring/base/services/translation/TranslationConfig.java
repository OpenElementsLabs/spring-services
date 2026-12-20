package com.openelements.spring.base.services.translation;

import com.openelements.spring.base.services.ai.AiService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration for the translation feature.
 *
 * <p>Imported by the module's auto-configuration, so applications need not import it themselves; an
 * explicit {@code @Import} still works and registers nothing twice.
 */
@Configuration(proxyBeanMethods = false)
public class TranslationConfig {

  /** Creates the configuration. */
  public TranslationConfig() {}

  /**
   * The translation service.
   *
   * @param aiService the generic AI service
   * @param model {@code translation.model}; blank for the AI module's default model
   * @return the service
   */
  @Bean
  @ConditionalOnMissingBean
  public TranslationService translationService(
      final AiService aiService, @Value("${translation.model:}") final String model) {
    return new TranslationService(aiService, model);
  }
}
