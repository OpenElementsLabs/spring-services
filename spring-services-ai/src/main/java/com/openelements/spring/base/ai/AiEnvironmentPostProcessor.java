package com.openelements.spring.base.ai;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

/**
 * Keeps an application without LLM configuration startable.
 *
 * <p>Spring AI's OpenAI auto-configurations are active by default and fail the start-up when no API
 * key is found. If neither a base URL nor an API key is configured — as property or as Spring AI's
 * environment variables {@code OPENAI_API_KEY} / {@code OPENAI_BASE_URL} — this post-processor
 * switches every OpenAI model off ({@code spring.ai.model.*=none}). {@code AiService} then reports
 * itself as unavailable.
 *
 * <p>The values are added as the property source with the lowest precedence, so an explicit {@code
 * spring.ai.model.*} setting of the application always wins; that is also the way to activate a
 * provider this check does not recognise (e.g. Microsoft Foundry with a credential instead of a
 * key).
 */
class AiEnvironmentPostProcessor implements EnvironmentPostProcessor {

  static final String PROPERTY_SOURCE_NAME = "spring-services-ai-unconfigured";

  /** A base URL alone is a valid setup: an empty key is Spring AI's no-authentication mode. */
  private static final List<String> CONNECTION_PROPERTIES =
      List.of(
          "spring.ai.openai.api-key",
          "spring.ai.openai.base-url",
          "spring.ai.openai.chat.api-key",
          "spring.ai.openai.chat.base-url",
          "OPENAI_API_KEY",
          "OPENAI_BASE_URL");

  private static final List<String> MODEL_SWITCHES =
      List.of(
          "spring.ai.model.chat",
          "spring.ai.model.embedding",
          "spring.ai.model.image",
          "spring.ai.model.audio.speech",
          "spring.ai.model.audio.transcription",
          "spring.ai.model.moderation");

  @Override
  public void postProcessEnvironment(
      final ConfigurableEnvironment environment, final SpringApplication application) {
    final boolean configured =
        CONNECTION_PROPERTIES.stream()
            .anyMatch(name -> StringUtils.hasText(environment.getProperty(name)));
    if (!configured) {
      final Map<String, Object> switchedOff =
          MODEL_SWITCHES.stream().collect(Collectors.toMap(name -> name, name -> "none"));
      environment
          .getPropertySources()
          .addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, switchedOff));
    }
  }
}
