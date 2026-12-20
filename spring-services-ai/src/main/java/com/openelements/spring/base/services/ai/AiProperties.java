package com.openelements.spring.base.services.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of {@link AiService} under {@code openelements.ai}.
 *
 * <p>The connection itself (base URL, API key, default model, timeout) is Spring AI's configuration
 * under {@code spring.ai.openai.*}.
 *
 * @param nativeStructuredOutput whether structured answers are requested through the API's {@code
 *     response_format: json_schema} (enforced by the server) instead of a format instruction
 *     appended to the prompt (works with every OpenAI-compatible server). Only enable it for a
 *     server that supports {@code json_schema}: one that silently ignores the field returns free
 *     text, which then fails to parse.
 */
@ConfigurationProperties("openelements.ai")
public record AiProperties(boolean nativeStructuredOutput) {}
