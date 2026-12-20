package com.openelements.spring.base.services.ai;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.notContaining;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.openelements.spring.base.ai.AiTestSupport;
import java.util.List;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.ParameterizedTypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wire-level tests for {@link AiService} against an OpenAI-compatible server simulated by WireMock.
 */
@DisplayName("AiService")
@ExtendWith(OutputCaptureExtension.class)
class AiServiceTest {

  private static final String COMPLETIONS = "/v1/chat/completions";

  private static final WireMockServer SERVER = new WireMockServer(wireMockConfig().dynamicPort());

  /** An answer type as an application would declare it. */
  record Summary(
      @JsonPropertyDescription("One sentence") String summary,
      @JsonPropertyDescription("Decisions taken, one per entry") List<String> decisions) {}

  @BeforeAll
  static void startServer() {
    SERVER.start();
  }

  @AfterAll
  static void stopServer() {
    SERVER.stop();
  }

  @BeforeEach
  void resetServer() {
    SERVER.resetAll();
  }

  private static void answer(final @Nullable String content) {
    final String body =
        JsonMapper.shared()
            .writeValueAsString(
                java.util.Map.of(
                    "id",
                    "chatcmpl-1",
                    "object",
                    "chat.completion",
                    "created",
                    1,
                    "model",
                    "default-model",
                    "choices",
                    List.of(
                        java.util.Map.of(
                            "index",
                            0,
                            "finish_reason",
                            "stop",
                            "message",
                            content == null
                                ? java.util.Map.of("role", "assistant")
                                : java.util.Map.of("role", "assistant", "content", content))),
                    "usage",
                    java.util.Map.of(
                        "prompt_tokens", 1, "completion_tokens", 1, "total_tokens", 2)));
    SERVER.stubFor(
        post(urlEqualTo(COMPLETIONS))
            .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)));
  }

  private static void withService(final Consumer<AiService> test, final String... properties) {
    AiTestSupport.runner(SERVER.baseUrl() + "/v1")
        .withPropertyValues(properties)
        .run(context -> test.accept(context.getBean(AiService.class)));
  }

  @Test
  @DisplayName("Sends system and user prompt to the default model and returns the answer")
  void asksTheDefaultModel() {
    answer("Hallo Welt");

    withService(
        service -> assertThat(service.ask("Be brief.", "Hello world")).isEqualTo("Hallo Welt"));

    SERVER.verify(
        postRequestedFor(urlEqualTo(COMPLETIONS))
            .withHeader("Authorization", equalTo("Bearer test-key"))
            .withRequestBody(matchingJsonPath("$.model", equalTo("default-model")))
            .withRequestBody(matchingJsonPath("$.messages[0].role", equalTo("system")))
            .withRequestBody(matchingJsonPath("$.messages[0].content", equalTo("Be brief.")))
            .withRequestBody(matchingJsonPath("$.messages[1].role", equalTo("user")))
            .withRequestBody(matchingJsonPath("$.messages[1].content", equalTo("Hello world"))));
  }

  @Test
  @DisplayName("Uses the model given per call")
  void usesTheModelOfTheCall() {
    answer("ok");

    withService(service -> service.ask("other-model", "system", "user"));

    SERVER.verify(
        postRequestedFor(urlEqualTo(COMPLETIONS))
            .withRequestBody(matchingJsonPath("$.model", equalTo("other-model"))));
  }

  @Test
  @DisplayName("Falls back to the default model for a blank model")
  void blankModelMeansDefault() {
    answer("ok");

    withService(service -> service.ask(" ", "system", "user"));

    SERVER.verify(
        postRequestedFor(urlEqualTo(COMPLETIONS))
            .withRequestBody(matchingJsonPath("$.model", equalTo("default-model"))));
  }

  @Test
  @DisplayName("Parses a structured answer; the schema is sent as prompt instruction by default")
  void structuredOutputByPromptInstruction() {
    answer("{\"summary\":\"Short.\",\"decisions\":[\"Ship it\"]}");

    withService(
        service ->
            assertThat(service.ask(null, "Summarise.", "transcript", Summary.class))
                .isEqualTo(new Summary("Short.", List.of("Ship it"))));

    SERVER.verify(
        postRequestedFor(urlEqualTo(COMPLETIONS))
            .withRequestBody(
                matchingJsonPath("$.messages[1].content", containing("Decisions taken")))
            .withRequestBody(notContaining("response_format")));
  }

  @Test
  @DisplayName("Sends the schema as response_format json_schema in native mode")
  void structuredOutputNative() {
    answer("{\"summary\":\"Short.\",\"decisions\":[]}");

    withService(
        service ->
            assertThat(service.ask(null, "Summarise.", "transcript", Summary.class).summary())
                .isEqualTo("Short."),
        "openelements.ai.native-structured-output=true");

    SERVER.verify(
        postRequestedFor(urlEqualTo(COMPLETIONS))
            .withRequestBody(matchingJsonPath("$.response_format.type", equalTo("json_schema")))
            .withRequestBody(matchingJsonPath("$.response_format", containing("Decisions taken")))
            .withRequestBody(matchingJsonPath("$.messages[1].content", equalTo("transcript"))));
  }

  @Test
  @DisplayName("Parses a top-level list through a ParameterizedTypeReference")
  void structuredOutputList() {
    answer("[\"a\",\"b\"]");

    withService(
        service ->
            assertThat(
                    service.ask(
                        null, "List.", "input", new ParameterizedTypeReference<List<String>>() {}))
                .containsExactly("a", "b"));
  }

  @Test
  @DisplayName("Throws AiResponseFormatException for an answer that does not parse")
  void unparseableAnswer() {
    answer("Sorry, I cannot do that.");

    withService(
        service ->
            assertThatThrownBy(() -> service.ask(null, "Summarise.", "transcript", Summary.class))
                .isInstanceOf(AiResponseFormatException.class));
  }

  @Test
  @DisplayName("Throws AiResponseFormatException for an answer without content")
  void emptyAnswer() {
    answer(null);

    withService(
        service ->
            assertThatThrownBy(() -> service.ask("system", "user"))
                .isInstanceOf(AiResponseFormatException.class));
  }

  @Test
  @DisplayName("Throws AiException for a failed call")
  void failedCall() {
    SERVER.stubFor(post(urlEqualTo(COMPLETIONS)).willReturn(aResponse().withStatus(500)));

    withService(
        service ->
            assertThatThrownBy(() -> service.ask("system", "user"))
                .isExactlyInstanceOf(AiException.class)
                .hasCauseInstanceOf(RuntimeException.class));
  }

  @Test
  @DisplayName("Logs neither prompt nor answer, even at DEBUG")
  void logsNoContent(final CapturedOutput output) {
    final ch.qos.logback.classic.Logger root =
        (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    final Level previous = root.getLevel();
    root.setLevel(Level.DEBUG);
    try {
      answer("SECRET-ANSWER");
      withService(service -> service.ask("SECRET-SYSTEM", "SECRET-USER"));
      SERVER.stubFor(post(urlEqualTo(COMPLETIONS)).willReturn(aResponse().withStatus(500)));
      withService(
          service ->
              assertThatThrownBy(() -> service.ask("SECRET-SYSTEM", "SECRET-USER"))
                  .isInstanceOf(AiException.class));
    } finally {
      root.setLevel(previous);
    }

    assertThat(output).contains("AI call (text)").doesNotContain("SECRET");
  }
}
