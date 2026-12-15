package com.openelements.spring.base.services.clockodo;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration of the Clockodo client, bound from the {@code open-elements.clockodo.*} namespace.
 *
 * <p>Clockodo authenticates every request with the e-mail address of a Clockodo user and that
 * user's API key, and requires every integration to identify itself with an application name and a
 * contact e-mail address. All four are required when the module is enabled; start-up fails without
 * them. The API key is a secret: supply it through an environment variable or secret management,
 * never commit it. {@link #toString()} masks it so that it cannot end up in a log.
 *
 * <p>{@link #enabled()} defaults to {@code false}. A module that self-activated on classpath
 * presence would fail the start-up of every application that consumes {@code spring-services-all}
 * without configuring credentials.
 *
 * @param enabled whether the module is active
 * @param apiUser e-mail address of the Clockodo user the requests are made as
 * @param apiKey API key of that user, from the user's Clockodo profile
 * @param applicationName name of the application, sent to Clockodo to identify the integration
 * @param contactEmail e-mail address Clockodo can contact about the integration
 * @param baseUrl root of the Clockodo API, without a version segment; only changed for tests
 */
@ConfigurationProperties(prefix = "open-elements.clockodo")
public record ClockodoProperties(
    @DefaultValue("false") boolean enabled,
    @Nullable String apiUser,
    @Nullable String apiKey,
    @Nullable String applicationName,
    @Nullable String contactEmail,
    @DefaultValue(ClockodoProperties.DEFAULT_BASE_URL) String baseUrl) {

  /** The base URL when {@code open-elements.clockodo.base-url} is unset. */
  public static final String DEFAULT_BASE_URL = "https://my.clockodo.com/api";

  /**
   * Returns the properties with the API key masked.
   *
   * @return a description of the properties that does not contain the API key
   */
  @Override
  public String toString() {
    return "ClockodoProperties[enabled=%s, apiUser=%s, apiKey=%s, applicationName=%s, contactEmail=%s, baseUrl=%s]"
        .formatted(
            enabled,
            apiUser,
            apiKey == null ? null : "****",
            applicationName,
            contactEmail,
            baseUrl);
  }
}
