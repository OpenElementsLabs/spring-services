package com.openelements.spring.base.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

@DisplayName("AiEnvironmentPostProcessor")
class AiEnvironmentPostProcessorTest {

  private static MockEnvironment process(final MockEnvironment environment) {
    new AiEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication());
    return environment;
  }

  @Test
  @DisplayName("Switches every OpenAI model off while neither base URL nor API key is set")
  void switchesModelsOffWithoutConnection() {
    final MockEnvironment environment = process(new MockEnvironment());

    assertThat(environment.getProperty("spring.ai.model.chat")).isEqualTo("none");
    assertThat(environment.getProperty("spring.ai.model.embedding")).isEqualTo("none");
    assertThat(environment.getProperty("spring.ai.model.image")).isEqualTo("none");
    assertThat(environment.getProperty("spring.ai.model.audio.speech")).isEqualTo("none");
    assertThat(environment.getProperty("spring.ai.model.audio.transcription")).isEqualTo("none");
    assertThat(environment.getProperty("spring.ai.model.moderation")).isEqualTo("none");
  }

  @Test
  @DisplayName("Treats blank connection properties as not configured")
  void blankIsNotConfigured() {
    final MockEnvironment environment =
        process(
            new MockEnvironment()
                .withProperty("spring.ai.openai.api-key", "")
                .withProperty("spring.ai.openai.base-url", " "));

    assertThat(environment.getProperty("spring.ai.model.chat")).isEqualTo("none");
  }

  @Test
  @DisplayName("Leaves Spring AI alone when an API key is set")
  void apiKeyIsConfigured() {
    final MockEnvironment environment =
        process(new MockEnvironment().withProperty("spring.ai.openai.api-key", "key"));

    assertThat(
            environment
                .getPropertySources()
                .contains(AiEnvironmentPostProcessor.PROPERTY_SOURCE_NAME))
        .isFalse();
  }

  @Test
  @DisplayName("Leaves Spring AI alone when only a base URL is set (server without authentication)")
  void baseUrlAloneIsConfigured() {
    final MockEnvironment environment =
        process(
            new MockEnvironment()
                .withProperty("spring.ai.openai.base-url", "http://localhost:11434/v1"));

    assertThat(environment.getProperty("spring.ai.model.chat")).isNull();
  }

  @Test
  @DisplayName("Recognises Spring AI's environment variable OPENAI_API_KEY")
  void environmentVariableIsConfigured() {
    final MockEnvironment environment =
        process(new MockEnvironment().withProperty("OPENAI_API_KEY", "key"));

    assertThat(environment.getProperty("spring.ai.model.chat")).isNull();
  }

  @Test
  @DisplayName("Never overrides an explicit spring.ai.model.* setting of the application")
  void explicitSettingWins() {
    final MockEnvironment environment =
        process(new MockEnvironment().withProperty("spring.ai.model.chat", "openai"));

    assertThat(environment.getProperty("spring.ai.model.chat")).isEqualTo("openai");
    assertThat(environment.getProperty("spring.ai.model.embedding")).isEqualTo("none");
  }
}
