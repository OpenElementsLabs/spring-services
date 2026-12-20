# Behaviors: Generic AI service and translation on Spring AI

## Start-up

### Starts without LLM configuration

- **Given** `spring-services-ai` on the classpath and neither base URL nor API key configured
- **When** the application starts
- **Then** start-up succeeds and no `ChatModel` bean exists
- **And** `AiService.isAvailable()` and `TranslationService.isConfigured()` are `false`
- **And** every `AiService.ask(...)` throws `AiUnavailableException`

### Blank connection properties count as not configured

- **Given** `spring.ai.openai.api-key=` and a blank base URL
- **Then** Spring AI's OpenAI models are switched off (`spring.ai.model.*=none`)

### Available once a connection is configured

- **Given** a base URL and an API key
- **When** the application starts
- **Then** `AiService.isAvailable()` and `TranslationService.isConfigured()` are `true`

### A base URL alone is a configuration

- **Given** only `spring.ai.openai.base-url` (server without authentication)
- **Then** Spring AI's models are not switched off

### Spring AI's environment variables count

- **Given** only `OPENAI_API_KEY`
- **Then** Spring AI's models are not switched off

### Explicit model switches win

- **Given** no connection and `spring.ai.model.chat=openai`
- **Then** `spring.ai.model.chat` stays `openai`; the other model switches are `none`

### Replaceable service

- **Given** the application declares its own `AiService` bean
- **Then** the module registers none

## Text answers

### Default model

- **Given** a configured default model
- **When** `ask(system, user)` is called
- **Then** one request goes to `/chat/completions` with the bearer key, the default model, the system
  message and the user message
- **And** the answer's content is returned

### Model per call

- **When** `ask("other-model", system, user)` is called
- **Then** the request's `model` is `other-model`

### Blank model means default

- **When** `ask(" ", system, user)` is called
- **Then** the request's `model` is the default model

### Empty answer

- **Given** the answer has no content
- **Then** `AiResponseFormatException` is thrown

### Failed call

- **Given** the server answers `500`
- **Then** `AiException` (not a subtype) is thrown with the cause attached

## Structured answers

### Prompt instruction by default

- **When** `ask(null, system, user, Summary.class)` is called
- **Then** the user message carries the format instruction including the schema with the
  `@JsonPropertyDescription` texts
- **And** the request has no `response_format`
- **And** the JSON answer is returned as a `Summary`

### Native structured output

- **Given** `openelements.ai.native-structured-output=true`
- **When** `ask(null, system, user, Summary.class)` is called
- **Then** the request has `response_format.type = json_schema` containing the schema
- **And** the user message is the plain user prompt

### Generic types

- **When** `ask(null, system, user, new ParameterizedTypeReference<List<String>>() {})` is called with
  a JSON array as answer
- **Then** the list is returned

### Unparseable answer

- **Given** the answer is not valid JSON for the type
- **Then** `AiResponseFormatException` is thrown

## Logging

### No prompt or answer in the log

- **Given** the root log level is `DEBUG`
- **When** a successful and a failing call are made
- **Then** the output contains the call summary (kind, model, duration)
- **And** neither the system prompt, the user prompt nor the answer

## Translation

### Translates with the configured model

- **Given** `translation.model` is set
- **When** `translate("Hello", DE)` is called
- **Then** `AiService` is asked with that model and a system prompt naming German; the answer is returned

### Default model

- **Given** `translation.model` is blank
- **Then** `AiService` is asked with no model (the default)

### Configured follows the AI service

- **Then** `isConfigured()` equals `AiService.isAvailable()`

### 503 while unconfigured

- **Given** `AiService` throws `AiUnavailableException`
- **Then** `translate` throws `ResponseStatusException` with `503`

### 502 when the call fails

- **Given** `AiService` throws any other `AiException`
- **Then** `translate` throws `ResponseStatusException` with `502`

## Build

### Jackson 2 only where accepted

- **Then** the enforcer ban of spec 025 still applies to every module except `spring-services-ai` and
  `spring-services-all`
- **And** `spring-services-core` has no Spring AI dependency
