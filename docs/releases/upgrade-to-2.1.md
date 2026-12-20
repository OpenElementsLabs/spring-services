# Upgrade prompt: spring-services 2.0.0 → 2.1.0

`spring-services` 2.1.0 brings the changes below. Every section stands on its own — apply only the
ones that affect you:

| Change | Spec | Nature |
| --- | --- | --- |
| **Webhooks are delivered asynchronously** on a dedicated executor | — | behaviour change; **source break** only if you construct `WebhookSender` yourself |
| **Translation moves to the new module `spring-services-ai`**, built on Spring AI | 027 | **dependency + configuration break** for translation users; adds Jackson 2 to the runtime classpath |
| No database migration | — | — |

This file is a self-contained prompt for an agent (Claude Code, etc.) to run inside a consumer repo.

---

## Asynchronous webhook delivery

Up to 2.0.0, `WebhookSender` was documented as asynchronous, but its `@Async` never took effect: the
annotated method was called through `this`, bypassing the Spring proxy, and the library never enabled
`@Async`. Every webhook call therefore ran sequentially on the thread that saved the data. With a
10 s connect and a 10 s read timeout per webhook, a slow or unreachable receiver blocked `save(...)`
and `delete(...)` of **every** data service — and with it the HTTP request that triggered them.

2.1.0 fixes this:

- Data events (`OnObjectCreate` / `OnObjectUpdate` / `OnObjectDelete`) are still dispatched after the
  originating transaction commits, but each webhook call now runs on the new executor bean
  `webhookTaskExecutor` (`WebhookConfig.EXECUTOR_BEAN_NAME`), one virtual thread per call.
  `save(...)` and `delete(...)` no longer wait for webhook receivers.
- `WebhookSender.ping(id)` still runs on the calling thread, so the recorded status is available as
  soon as it returns.
- The result of a call (`lastStatus`, `lastCalledAt`) is written through the new
  `WebhookDataService.recordCall(id, status, calledAt)`. It changes only these two columns and
  publishes **no** `OnObjectUpdate<WebhookDto>`. Before, a delivery saved the whole `WebhookDto`,
  which could overwrite a concurrent change of `url` or `active` with a stale value.
- `webhookTaskExecutor` is registered with `defaultCandidate = false`. It is never injected into an
  `Executor` injection point of your application, and Spring Boot's `applicationTaskExecutor` stays in
  place.

> **No wire change.** Receivers get the same payload as with 2.0.0 — only sooner from the point of
> view of the caller, and possibly in a different order when several webhooks are registered.

## Prompt

You are working inside a Spring Boot service that depends on `spring-services` 2.0.0 and moves to
2.1.0.

### 1. Adapt code that constructs `WebhookSender`

Search the codebase for `new WebhookSender(` and for subclasses of `WebhookSender`. Most
applications have neither — the library wires the bean itself — and can skip this step.

The public constructor takes a third argument, the executor that delivers data events:

```java
// 2.0.0
new WebhookSender(restClient, webhookDataService);

// 2.1.0
new WebhookSender(restClient, webhookDataService, executor);
```

In a Spring context, inject the library's executor by name:

```java
@Qualifier(WebhookConfig.EXECUTOR_BEAN_NAME) Executor executor
```

In a plain unit test, `Runnable::run` delivers on the calling thread, which keeps the test
synchronous.

The former `protected void sendAndTrack(WebhookDto, WebhookEventPayload)` is now private. A subclass
that overrode it to change delivery must be rewritten; the public `sendAndTrack(WebhookDataEventPayload)`
and `ping(UUID)` are unchanged.

### 2. Check code that relied on synchronous delivery

Search for code that reads `lastStatus` or `lastCalledAt` of a webhook right after a `save(...)` or
`delete(...)` of another entity — typically in tests. After such a call the webhook may not have been
called yet. Wait for the value instead, for example with Awaitility:

```java
await().atMost(Duration.ofSeconds(10))
    .untilAsserted(() ->
        assertThat(webhookDataService.findById(id).orElseThrow().lastStatus()).isEqualTo(200));
```

Code that reads the status after `ping(id)` needs no change.

### 3. Check listeners on `OnObjectUpdate<WebhookDto>`

Search for listeners on `OnObjectUpdate` that handle `WebhookDto`. A webhook delivery no longer
publishes such an event; only changes made through `WebhookDataService.save(...)` (for example
editing the URL or the `active` flag) still do. If a listener used the delivery events to track call
results, read `lastStatus` / `lastCalledAt` from `WebhookDataService` instead.

### 4. Verify

- The application starts; `webhookTaskExecutor` and — if you rely on it — `applicationTaskExecutor`
  are both present.
- Saving an entity with an unreachable webhook registered returns immediately instead of after the
  connect timeout.
- The webhook's `lastStatus` / `lastCalledAt` are updated shortly after a delivery.

### Guard rails / Don't do this

- **Do not declare your own bean named `webhookTaskExecutor`.** The library does not back off from
  it, and Spring Boot refuses a second bean definition with the same name at startup.
- **Do not add `@EnableAsync` to "make webhooks async".** Delivery no longer depends on it.
- **Webhooks are not retried and not persisted before delivery.** A call that is still running on
  the executor when the application shuts down can be lost. If a receiver must get every event, it
  has to reconcile on its own, for example by reading the current state through the REST API.

---

## Translation moves to `spring-services-ai`

2.1.0 adds the module `spring-services-ai` with a generic `AiService` (prompt → answer through an
OpenAI-compatible chat API via Spring AI, model per call, structured output). `TranslationService`,
`Language` and `TranslationConfig` move from `spring-services-core` into it and are rebuilt on
`AiService`. Their **package stays** `com.openelements.spring.base.services.translation`, so imports do
not change. What changes:

- **Dependency.** `spring-services-core` no longer contains translation. Applications on
  `spring-services-all` get the new module automatically; à-la-carte consumers that use translation add
  `spring-services-ai`.
- **Wiring.** `FullSpringServiceConfig` no longer imports `TranslationConfig`; the module registers
  `AiService` and `TranslationService` through its own auto-configuration. An explicit
  `@Import(TranslationConfig.class)` still works but is no longer needed.
- **Configuration.** The connection is Spring AI's configuration now:

  | 2.0.0 | 2.1.0 |
  | --- | --- |
  | `translation.api-url` (`TRANSLATION_API_URL`) | `spring.ai.openai.base-url` — same value, e.g. `https://api.openai.com/v1` |
  | `translation.api-key` (`TRANSLATION_API_KEY`) | `spring.ai.openai.api-key` |
  | `translation.model` (`TRANSLATION_MODEL`), required | `translation.model`, **optional**: falls back to `spring.ai.openai.chat.model` |

  The old properties are ignored. Without base URL and API key the application still starts and
  `TranslationService.isConfigured()` is `false`, as before.
- **Constructor.** `TranslationService` is no longer a `@Service` and its constructor is
  `TranslationService(AiService, String model)` instead of `(String apiUrl, String apiKey, String model)`.
  Only code that constructs it itself is affected.
- **Unchanged:** `isConfigured()`, `translate(text, language)`, the prompt, and the errors —
  `ResponseStatusException` with `503` while unconfigured and `502` when the call fails.
- **Jackson 2 on the runtime classpath.** Spring AI's OpenAI module calls OpenAI's Java SDK, which is
  built on Jackson 2. Spring Boot keeps using Jackson 3 for everything it configures; Jackson 2 is only
  used inside the SDK. This is a deliberate, temporary exception to spec 025 and will be removed as soon
  as the SDK or Spring AI allows it (spec 027).

### Prompt

You are working inside a Spring Boot service that depends on `spring-services` 2.0.0 and moves to
2.1.0. Skip this part if the code base does not use `TranslationService`, `TranslationConfig` or the
`translation.*` properties.

1. If the service depends on `spring-services-core` (not `spring-services-all`), add
   `com.open-elements:spring-services-ai` (version from the BOM).
2. Replace the configuration, in every profile and deployment file (Helm values, `.env` templates,
   Docker Compose, CI secrets):

   ```properties
   # 2.0.0
   translation.api-url=${TRANSLATION_API_URL:}
   translation.api-key=${TRANSLATION_API_KEY:}
   translation.model=${TRANSLATION_MODEL:}

   # 2.1.0
   spring.ai.openai.base-url=${TRANSLATION_API_URL:}
   spring.ai.openai.api-key=${TRANSLATION_API_KEY:}
   translation.model=${TRANSLATION_MODEL:}
   ```

   Keeping the environment variable names is fine. If other features of the service will use
   `AiService`, consider renaming them to neutral names (e.g. `LLM_BASE_URL`, `LLM_API_KEY`) and set
   `spring.ai.openai.chat.model` as the default model.
3. Remove `TranslationConfig` from `@Import` lists (optional, harmless if left).
4. Search for `new TranslationService(` — typically in tests — and construct it from an `AiService`
   (or a Mockito mock of it) and a model name.
5. Verify: the application starts with and without the variables set; `isConfigured()` reports
   accordingly; a translation request returns the translated text.

### Guard rails / Don't do this

- **Do not exclude Jackson 2** (`com.fasterxml.jackson.core:jackson-databind`) from
  `spring-services-ai`: OpenAI's SDK needs it at runtime.
- **Do not enable Spring AI's `SimpleLoggerAdvisor`**, `spring.ai.chat.observations.log-prompt` /
  `log-completion` or `spring.ai.chat.client.observations.log-prompt` / `log-completion` in
  production: they log prompts and answers, which may contain personal data. All are off by default.
