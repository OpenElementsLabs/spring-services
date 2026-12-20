# Design: Generic AI service and translation on Spring AI

## GitHub Issue

[#85](https://github.com/OpenElementsLabs/spring-services/issues/85)

## Summary

`TranslationService` called an OpenAI-compatible `/chat/completions` endpoint with a hand-built
`RestClient` request, hard-wired to translation. Applications (e.g. Open Transcript) need the part
underneath: send a prompt, get the answer back, choose the model. This spec adds the new module
`spring-services-ai` with a generic `AiService` based on Spring AI (`spring-ai-starter-model-openai`)
and rebuilds `TranslationService` on it. Translation moves from `spring-services-core` into the new
module, so core gains no Spring AI dependency.

## Goals

- `AiService.ask(...)`: system + user prompt → answer, with the model selectable per call.
- Structured output: the answer is parsed into a Java type whose JSON Schema is sent to the model, in
  two modes selected by `openelements.ai.native-structured-output`.
- Model selection, most specific wins: per call → per feature (`translation.model`) → global
  (`spring.ai.openai.chat.model`).
- An application without LLM configuration starts and reports "unavailable".
- No prompt or answer text in the log.
- `TranslationService` keeps its behaviour: `isConfigured()`, `translate(text, language)`, `503` while
  unconfigured, `502` when the call fails.

## Non-goals

- Several endpoints / providers at once. The starter builds one `ChatModel` with one base URL; the model
  is switchable per call, the endpoint is not. Routing features to different providers can be added
  later with additional `OpenAiChatModel` instances without changing `AiService`'s API.
- Temperature and other sampling options per call. Spring AI's global
  `spring.ai.openai.chat.temperature` is available; nothing in the library needs a per-call value yet.
- Streaming, tool calling, chat memory.
- Aliases for the old `translation.api-url` / `translation.api-key` properties (see "Configuration").

## Technical approach

### Module

New reactor module `spring-services-ai`, depends on `spring-services-core` and
`spring-ai-starter-model-openai` (`${spring-ai.version}` = 2.0.2, already used by the MCP module).
Registered in `spring-services-bom` and `spring-services-all`. `TranslationService`, `Language` and
`TranslationConfig` move into it **without changing their package**
(`com.openelements.spring.base.services.translation`): the package moves as a whole, so there is no
split package, and consumers keep their imports. `FullSpringServiceConfig` no longer imports
`TranslationConfig`.

Packages follow the ALTCHA module: `com.openelements.spring.base.ai` (auto-configuration,
environment post-processor), `com.openelements.spring.base.services.ai` (public API).

### Jackson 2 — a deliberate, temporary exception to spec 025

Spring AI itself (`spring-ai-model`, `spring-ai-client-chat`) is on Jackson 3. Its OpenAI module,
however, delegates to OpenAI's official Java SDK (`com.openai:openai-java-core`), which is written in
Kotlin and built on **Jackson 2** (`jackson-databind` 2.21.x, compile scope). That violates the
enforcer ban of spec 025, which was written without an exception list on purpose. State at the time of
writing (2026-12-20):

- Spring AI 2.0.2 → `openai-java-core` 4.80.0; the newest Spring AI 2.1.1 → 4.101.0; the newest SDK
  5.10.0 — all on Jackson 2.
- OpenAI tracks Jackson 3 in [openai/openai-java#748](https://github.com/openai/openai-java/issues/748)
  and [openai/openai-java#847](https://github.com/openai/openai-java/issues/847) (blocked by the SDK's
  Java 8 baseline; no decision yet).
- Spring Boot deprecated its Jackson 2 support in 4.0 and plans to remove it (4.3 per the snapshot
  Javadoc).

Considered alternatives were an own client on `RestClient` + Jackson 3, or Spring AI's Jackson-3-clean
`ChatClient` with an own `ChatModel`. **Decision (maintainer):** use the official Spring AI OpenAI
module and not re-implement it; accept Jackson 2 in this module only, and remove it as soon as possible.
Concretely:

- `spring-services-ai` and `spring-services-all` (which depends on it) override the enforcer execution
  `ban-jackson-2-at-runtime` with `<includes>` for `jackson-databind` and `jackson-core`. Every other
  module keeps the strict ban.
- Spring Boot's own auto-configuration stays on Jackson 3; Jackson 2 is used only inside the SDK.
- The debt is recorded in `docs/TODO.md`, the module POMs, the README and the upgrade guide.

The starter also brings WebFlux/Reactor Netty, OkHttp and the Kotlin standard library.

### `AiService`

```java
public boolean isAvailable();
public String ask(String system, String user);                          // default model
public String ask(@Nullable String model, String system, String user);  // null/blank = default
public <T> T ask(@Nullable String model, String system, String user, Class<T> type);
public <T> T ask(@Nullable String model, String system, String user, ParameterizedTypeReference<T> type);
```

Built on Spring AI's `ChatClient`. A per-call model is passed as
`.options(OpenAiChatOptions.builder().model(model))` — in Spring AI 2.0 `options(…)` takes a builder and
merges it with the default options. The service is a plain class registered by the auto-configuration
(`@ConditionalOnMissingBean`), so an application can replace it.

### Structured output

`call().entity(type, spec -> …)` with Spring AI's `BeanOutputConverter`, which derives the JSON Schema
from the type (`@JsonPropertyDescription` ends up in it) and parses the answer with Jackson 3. Two modes,
verified in the 2.0.2 sources (`ChatModelCallAdvisor#augmentWithFormatInstructions`):

1. **Prompt instruction (default, `native-structured-output=false`).** The format instruction including
   the schema is appended to the user message. Works with every OpenAI-compatible server, but is a
   request, not a guarantee.
2. **Native (`native-structured-output=true`)** via `EntityParamSpec.useProviderStructuredOutput()`.
   The schema is sent as `response_format: { type: "json_schema", … }` and the server enforces it. In
   this mode Spring AI does **not** also append the prompt instruction (the issue assumed it would), so a
   server that silently ignores `response_format` returns free text, which then fails to parse. This is
   documented; only the operator knows what the server supports, hence a configuration switch. OpenAI
   rejects top-level array schemas in this mode; wrap lists in a record.

### Errors

| Situation | Exception |
| --- | --- |
| No chat model configured | `AiUnavailableException` (extends `AiException`) |
| Answer empty/blank, or does not parse into the type (Jackson 3 exception in the cause chain) | `AiResponseFormatException` (extends `AiException`) — a retry may help |
| Any other failure of the call (HTTP, network, auth, rate limit) | `AiException` with the cause |

All are unchecked and carry no prompt or answer text. HTTP shaping stays in the translation feature:
`TranslationService` maps `AiUnavailableException` → `503`, everything else → `502`.

### Not configured

Verified: Spring AI's `OpenAiChatAutoConfiguration` is active by default and **fails the start-up**
without an API key ("At least one credential source must be specified"), as do the embedding, image,
audio and moderation auto-configurations. An `ObjectProvider` alone is therefore not enough.

`AiEnvironmentPostProcessor` (registered in `META-INF/spring.factories`) checks whether any of
`spring.ai.openai.api-key`, `spring.ai.openai.base-url`, `spring.ai.openai.chat.api-key`,
`spring.ai.openai.chat.base-url`, `OPENAI_API_KEY` or `OPENAI_BASE_URL` has text. If none does, it adds
`spring.ai.model.{chat,embedding,image,audio.speech,audio.transcription,moderation}=none` as the
property source with the **lowest** precedence, which switches Spring AI's OpenAI auto-configurations
off. An explicit `spring.ai.model.*` of the application always wins. A base URL without a key is a valid
setup (Spring AI's no-authentication mode for local servers).

`AiAutoConfiguration` runs after `ChatClientAutoConfiguration` and creates `AiService` with a
`ChatClient` if a `ChatModel` bean exists, else with none (`isAvailable() == false`, one `WARN` at
start-up). Note: Spring AI defines the `ChatClient.Builder` bean even without a `ChatModel`, so the check
is on `ChatModel`.

### Configuration

```properties
spring.ai.openai.base-url=${LLM_BASE_URL:}
spring.ai.openai.api-key=${LLM_API_KEY:}
spring.ai.openai.chat.model=${LLM_DEFAULT_MODEL:}
spring.ai.openai.chat.timeout=60s
translation.model=${TRANSLATION_MODEL:}
openelements.ai.native-structured-output=false
```

The issue's sketch used `spring.ai.openai.chat.options.model`; in Spring AI 2.0 the property is
`spring.ai.openai.chat.model`. The module's own property uses the `openelements.*` prefix like ALTCHA,
storage and SCIM. `translation.model` becomes optional (falls back to the default model).

The old `translation.api-url` / `translation.api-key` are not kept as aliases: the mapping is a
one-line change per property (same values, same URL semantics — both append `/chat/completions` to the
base URL), documented in the upgrade guide.

### Logging

`AiService` logs kind of call, model and duration at `DEBUG`, and the exception type of a failure at
`WARN` — never prompt, answer or exception message (an error body could echo input). Spring AI's
`SimpleLoggerAdvisor` is not registered and its observation logging (`log-prompt`, `log-completion`)
stays at its default `false`. A test runs a call at root level `DEBUG` and asserts that neither prompt
nor answer appears in the output.

## Alternatives considered

- **Own client on `RestClient` + Jackson 3** (victools for the schema): no Jackson 2, but re-implements
  what Spring AI provides. Rejected by the maintainer.
- **Spring AI `ChatClient` with an own `ChatModel`**: Jackson-3-clean, but still re-implements the
  OpenAI wire format. Rejected for the same reason.
- **Keep translation in core**: would pull Spring AI (and Jackson 2) into every consumer of core.

## Open questions

- When the SDK or Spring AI no longer needs Jackson 2, remove the enforcer `<includes>` in
  `spring-services-ai` and `spring-services-all` (tracked in `docs/TODO.md`).
