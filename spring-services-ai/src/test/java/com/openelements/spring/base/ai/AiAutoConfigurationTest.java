package com.openelements.spring.base.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import com.openelements.spring.base.services.ai.AiProperties;
import com.openelements.spring.base.services.ai.AiService;
import com.openelements.spring.base.services.ai.AiUnavailableException;
import com.openelements.spring.base.services.translation.TranslationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

@DisplayName("AiAutoConfiguration")
class AiAutoConfigurationTest {

  @BeforeEach
  void requireCleanEnvironment() {
    // Spring AI reads these environment variables itself; a developer machine with them set would
    // count as configured.
    assumeThat(System.getenv("OPENAI_API_KEY")).isNull();
    assumeThat(System.getenv("OPENAI_BASE_URL")).isNull();
  }

  @Test
  @DisplayName("Starts without LLM configuration and reports AI and translation as unavailable")
  void startsUnconfigured() {
    try (ConfigurableApplicationContext context =
        new SpringApplicationBuilder(AiTestSupport.Application.class)
            .web(WebApplicationType.NONE)
            .run()) {
      final AiService aiService = context.getBean(AiService.class);
      assertThat(aiService.isAvailable()).isFalse();
      assertThat(context.getBean(TranslationService.class).isConfigured()).isFalse();
      assertThat(context.getBeanNamesForType(ChatModel.class)).isEmpty();
      assertThatThrownBy(() -> aiService.ask("system", "user"))
          .isInstanceOf(AiUnavailableException.class);
    }
  }

  @Test
  @DisplayName("Reports AI and translation as available once a connection is configured")
  void availableWhenConfigured() {
    AiTestSupport.runner("http://localhost:1/v1")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(AiService.class).isAvailable()).isTrue();
              assertThat(context.getBean(TranslationService.class).isConfigured()).isTrue();
            });
  }

  @Test
  @DisplayName("Backs off for an AiService of the application")
  void usesAnAiServiceOfTheApplication() {
    final AiService own = new AiService(null, new AiProperties(false));
    AiTestSupport.runner()
        .withBean(AiService.class, () -> own)
        .run(context -> assertThat(context.getBean(AiService.class)).isSameAs(own));
  }
}
