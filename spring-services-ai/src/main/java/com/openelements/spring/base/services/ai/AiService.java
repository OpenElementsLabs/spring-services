package com.openelements.spring.base.services.ai;

import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClient.CallResponseSpec;
import org.springframework.ai.chat.client.ChatClient.ChatClientRequestSpec;
import org.springframework.ai.chat.client.ChatClient.EntityParamSpec;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.core.ParameterizedTypeReference;
import tools.jackson.core.JacksonException;

/**
 * Sends a prompt to an OpenAI-compatible chat API and returns the answer, as text or parsed into a
 * Java type.
 *
 * <p>The model is chosen per call; {@code null} or blank means the default model configured in
 * {@code spring.ai.openai.chat.model}. The endpoint is the one configured in {@code
 * spring.ai.openai.base-url} and cannot be changed per call.
 *
 * <h2>Structured output</h2>
 *
 * <p>The {@code ask} variants that take a type derive a JSON Schema from it and parse the answer
 * back into it. {@code @JsonPropertyDescription} on a component ends up in the schema and is how
 * the model learns what a field means. How the schema reaches the API depends on {@link
 * AiProperties#nativeStructuredOutput()}: as a format instruction appended to the user prompt
 * (default, works everywhere, but the model may still answer with invalid JSON), or as {@code
 * response_format: json_schema}, which the server enforces — then without the prompt instruction.
 * Either way an answer that cannot be parsed raises {@link AiResponseFormatException}.
 *
 * <h2>Logging</h2>
 *
 * <p>Neither prompts nor answers are logged, since applications send personal data. The service
 * logs the kind of call, the model and the duration at {@code DEBUG}, and the exception type of a
 * failure at {@code WARN}.
 */
public class AiService {

  private static final Logger LOG = LoggerFactory.getLogger(AiService.class);

  private final @Nullable ChatClient chatClient;

  private final boolean nativeStructuredOutput;

  /**
   * Creates the service.
   *
   * @param chatClient the client to send prompts with, or {@code null} if no chat model is
   *     configured
   * @param properties the module configuration
   */
  public AiService(final @Nullable ChatClient chatClient, final AiProperties properties) {
    this.chatClient = chatClient;
    this.nativeStructuredOutput = properties.nativeStructuredOutput();
  }

  /**
   * Returns whether a chat model is configured. If not, every {@code ask} throws {@link
   * AiUnavailableException}.
   *
   * @return {@code true} if prompts can be sent
   */
  public boolean isAvailable() {
    return chatClient != null;
  }

  /**
   * Asks the default model.
   *
   * @param system the system prompt
   * @param user the user prompt
   * @return the answer
   * @throws AiUnavailableException if no chat model is configured
   * @throws AiResponseFormatException if the answer is empty
   * @throws AiException if the call fails
   */
  public String ask(final String system, final String user) {
    return ask(null, system, user);
  }

  /**
   * Asks the given model.
   *
   * @param model the model, or {@code null} / blank for the configured default
   * @param system the system prompt
   * @param user the user prompt
   * @return the answer
   * @throws AiUnavailableException if no chat model is configured
   * @throws AiResponseFormatException if the answer is empty or blank
   * @throws AiException if the call fails
   */
  public String ask(final @Nullable String model, final String system, final String user) {
    return call(
        model,
        system,
        user,
        "text",
        response -> {
          final String content = response.content();
          return content == null || content.isBlank() ? null : content;
        });
  }

  /**
   * Asks the given model for an answer in the form of {@code type}.
   *
   * @param model the model, or {@code null} / blank for the configured default
   * @param system the system prompt
   * @param user the user prompt
   * @param type the type to parse the answer into; its JSON Schema is sent to the model
   * @param <T> the answer type
   * @return the parsed answer
   * @throws AiUnavailableException if no chat model is configured
   * @throws AiResponseFormatException if the answer is empty or does not parse into {@code type}
   * @throws AiException if the call fails
   */
  public <T> T ask(
      final @Nullable String model, final String system, final String user, final Class<T> type) {
    return call(
        model,
        system,
        user,
        type.getName(),
        response -> response.entity(type, this::configureStructuredOutput));
  }

  /**
   * Asks the given model for an answer in the form of a generic type, e.g. a top-level {@code
   * List}.
   *
   * <p>With {@link AiProperties#nativeStructuredOutput()} OpenAI rejects a top-level array schema;
   * wrap the list in a record there.
   *
   * @param model the model, or {@code null} / blank for the configured default
   * @param system the system prompt
   * @param user the user prompt
   * @param type the type to parse the answer into; its JSON Schema is sent to the model
   * @param <T> the answer type
   * @return the parsed answer
   * @throws AiUnavailableException if no chat model is configured
   * @throws AiResponseFormatException if the answer is empty or does not parse into {@code type}
   * @throws AiException if the call fails
   */
  public <T> T ask(
      final @Nullable String model,
      final String system,
      final String user,
      final ParameterizedTypeReference<T> type) {
    return call(
        model,
        system,
        user,
        type.getType().getTypeName(),
        response -> response.entity(type, this::configureStructuredOutput));
  }

  private void configureStructuredOutput(final EntityParamSpec spec) {
    if (nativeStructuredOutput) {
      spec.useProviderStructuredOutput();
    }
  }

  private <T> T call(
      final @Nullable String model,
      final String system,
      final String user,
      final String kind,
      final Function<CallResponseSpec, @Nullable T> extractor) {
    if (chatClient == null) {
      throw new AiUnavailableException();
    }
    final String effectiveModel = model == null || model.isBlank() ? null : model.trim();
    ChatClientRequestSpec request = chatClient.prompt().system(system).user(user);
    if (effectiveModel != null) {
      request = request.options(OpenAiChatOptions.builder().model(effectiveModel));
    }
    final String modelName = effectiveModel == null ? "<default>" : effectiveModel;
    final long start = System.nanoTime();
    final @Nullable T result;
    try {
      result = extractor.apply(request.call());
    } catch (final RuntimeException e) {
      final long millis = (System.nanoTime() - start) / 1_000_000;
      LOG.warn(
          "AI call ({}) with model {} failed after {} ms: {}",
          kind,
          modelName,
          millis,
          e.getClass().getName());
      if (isParseFailure(e)) {
        throw new AiResponseFormatException("AI answer does not parse into " + kind, e);
      }
      throw new AiException("AI call failed", e);
    }
    LOG.debug(
        "AI call ({}) with model {} took {} ms",
        kind,
        modelName,
        (System.nanoTime() - start) / 1_000_000);
    if (result == null) {
      throw new AiResponseFormatException("AI answer is empty");
    }
    return result;
  }

  /**
   * Spring AI's {@code BeanOutputConverter} reports an unparseable answer as a {@code
   * RuntimeException} wrapping Jackson's exception; a failed HTTP call never has one in its chain.
   */
  private static boolean isParseFailure(final Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof JacksonException) {
        return true;
      }
    }
    return false;
  }
}
