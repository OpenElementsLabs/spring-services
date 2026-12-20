package com.openelements.spring.base.services.translation;

import com.openelements.spring.base.services.ai.AiService;
import com.openelements.spring.base.services.ai.AiUnavailableException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Translates texts with an OpenAI-compatible chat API through {@link AiService}.
 *
 * <p>The feature is available as soon as {@link AiService#isAvailable()} is; the model is {@code
 * translation.model} ({@code TRANSLATION_MODEL}) if set, otherwise the default model of the AI
 * module. The frontend is expected to call {@link #isConfigured()} via the {@code
 * /api/translate/settings} endpoint to decide whether to expose translate buttons.
 *
 * <p>Failures are thrown as {@link ResponseStatusException}, i.e. shaped for the application's
 * translation endpoint: {@code 503} while nothing is configured, {@code 502} if the call fails.
 */
public class TranslationService {

  private final AiService aiService;

  private final @Nullable String model;

  /**
   * Creates the service.
   *
   * @param aiService the service that sends the prompt
   * @param model the model for translations, or {@code null} / blank for the AI module's default
   */
  public TranslationService(final AiService aiService, final @Nullable String model) {
    this.aiService = aiService;
    this.model = model == null || model.isBlank() ? null : model.trim();
  }

  /**
   * Returns whether translations can be performed.
   *
   * @return {@code true} if a chat model is configured
   */
  public boolean isConfigured() {
    return aiService.isAvailable();
  }

  /**
   * Translates the given text into the given target language.
   *
   * @param text the source text — must not be blank
   * @param targetLanguage the target language
   * @return the translated text
   * @throws ResponseStatusException 503 if the service is not configured, 502 if the call fails or
   *     returns no content
   */
  public String translate(final String text, final Language targetLanguage) {
    try {
      return aiService.ask(
          model,
          "You are a translator. Translate the following text to "
              + targetLanguage.getLangName()
              + ". Return only the translated text, no explanations.",
          text);
    } catch (final AiUnavailableException e) {
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "Translation is not configured", e);
    } catch (final RuntimeException e) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Translation API call failed", e);
    }
  }
}
