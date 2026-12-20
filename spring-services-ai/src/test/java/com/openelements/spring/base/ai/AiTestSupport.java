package com.openelements.spring.base.ai;

import org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiAudioSpeechAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiAudioTranscriptionAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiImageAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiModerationAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** The auto-configurations an application with {@code spring-services-ai} on the classpath gets. */
public final class AiTestSupport {

  private static final Class<?>[] AUTO_CONFIGURATIONS =
      Application.class.getAnnotation(ImportAutoConfiguration.class).value();

  private AiTestSupport() {}

  /**
   * A runner with Spring AI's OpenAI and this module's auto-configurations; it applies {@link
   * AiEnvironmentPostProcessor} as {@code SpringApplication} would.
   *
   * @return the runner
   */
  public static ApplicationContextRunner runner() {
    return new ApplicationContextRunner()
        .withInitializer(
            context ->
                new AiEnvironmentPostProcessor()
                    .postProcessEnvironment(context.getEnvironment(), new SpringApplication()))
        .withConfiguration(AutoConfigurations.of(AUTO_CONFIGURATIONS));
  }

  /**
   * A runner connected to an OpenAI-compatible server, without retries.
   *
   * @param baseUrl the server's base URL, including {@code /v1}
   * @return the runner
   */
  public static ApplicationContextRunner runner(final String baseUrl) {
    return runner()
        .withPropertyValues(
            "spring.ai.openai.base-url=" + baseUrl,
            "spring.ai.openai.api-key=test-key",
            "spring.ai.openai.chat.model=default-model",
            "spring.ai.openai.max-retries=0");
  }

  /**
   * Spring AI's OpenAI and this module's auto-configurations, for a real {@code SpringApplication}.
   */
  @Configuration(proxyBeanMethods = false)
  @ImportAutoConfiguration({
    ToolCallingAutoConfiguration.class,
    OpenAiChatAutoConfiguration.class,
    OpenAiEmbeddingAutoConfiguration.class,
    OpenAiImageAutoConfiguration.class,
    OpenAiAudioSpeechAutoConfiguration.class,
    OpenAiAudioTranscriptionAutoConfiguration.class,
    OpenAiModerationAutoConfiguration.class,
    ChatClientAutoConfiguration.class,
    AiAutoConfiguration.class
  })
  public static class Application {}
}
