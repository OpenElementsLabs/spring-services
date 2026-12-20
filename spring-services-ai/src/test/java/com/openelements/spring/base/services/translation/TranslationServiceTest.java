package com.openelements.spring.base.services.translation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.openelements.spring.base.services.ai.AiException;
import com.openelements.spring.base.services.ai.AiService;
import com.openelements.spring.base.services.ai.AiUnavailableException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Unit tests for {@link TranslationService}; the wire format is covered by the AiService tests. */
@DisplayName("TranslationService")
class TranslationServiceTest {

  private final AiService aiService = mock(AiService.class);

  @Test
  @DisplayName("Asks the translation model for the target language and returns the answer")
  void translatesWithTheConfiguredModel() {
    when(aiService.ask(eq("translation-model"), contains("to German"), eq("Hello")))
        .thenReturn("Hallo");

    assertThat(
            new TranslationService(aiService, " translation-model ")
                .translate("Hello", Language.DE))
        .isEqualTo("Hallo");
  }

  @Test
  @DisplayName("Uses the AI module's default model when translation.model is blank")
  void blankModelMeansDefault() {
    when(aiService.ask(isNull(), contains("to English"), eq("Hallo"))).thenReturn("Hello");

    assertThat(new TranslationService(aiService, "").translate("Hallo", Language.EN))
        .isEqualTo("Hello");
  }

  @Test
  @DisplayName("Reports itself as configured exactly when the AI service is available")
  void configuredFollowsAiService() {
    when(aiService.isAvailable()).thenReturn(true);
    assertThat(new TranslationService(aiService, null).isConfigured()).isTrue();

    when(aiService.isAvailable()).thenReturn(false);
    assertThat(new TranslationService(aiService, null).isConfigured()).isFalse();
  }

  @Test
  @DisplayName("Answers 503 while no chat model is configured")
  void unavailableIs503() {
    when(aiService.ask(isNull(), anyString(), anyString())).thenThrow(new AiUnavailableException());

    assertThatThrownBy(
            () -> new TranslationService(aiService, null).translate("Hello", Language.DE))
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
  }

  @Test
  @DisplayName("Answers 502 when the call fails")
  void failureIs502() {
    when(aiService.ask(isNull(), anyString(), anyString())).thenThrow(new AiException("boom"));

    assertThatThrownBy(
            () -> new TranslationService(aiService, null).translate("Hello", Language.DE))
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
  }
}
