package com.openelements.spring.base.serverevents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.openelements.spring.base.problem.ProblemDetailsAutoConfiguration;
import com.openelements.spring.base.security.AuthService;
import com.openelements.spring.base.services.serverevents.ServerEventConnection;
import com.openelements.spring.base.services.serverevents.ServerEventPublisher;
import com.openelements.spring.base.services.serverevents.ServerEventStream;
import com.openelements.spring.base.trace.TraceAutoConfiguration;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * The polling fallback and the refusals of the stream, over HTTP and behind Spring Security.
 *
 * <p>The application side stands in for the default chain of {@code spring-services-core}: no
 * matcher, authentication required for everything. That is what the module relies on instead of
 * registering a chain of its own.
 *
 * <p>The stream itself is not exercised here — an open SSE response is an async request that
 * MockMvc can only inspect once it has ended. {@code ServerEventsIntegrationTest} drives it over a
 * real connection instead.
 */
@DisplayName("Server events over HTTP")
class ServerEventsWebTest {

  private static final String PATH = "/api/events";

  private static final String POLL = PATH + "/poll";

  /** The default {@code openelements.problem-details.type-base}. */
  private static final String TYPE_BASE = "https://open-elements.com/problems/spring-services/";

  private final WebApplicationContextRunner runner =
      new WebApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  ServerEventsAutoConfiguration.class,
                  SecurityAutoConfiguration.class,
                  ServletWebSecurityAutoConfiguration.class,
                  WebMvcAutoConfiguration.class,
                  HttpMessageConvertersAutoConfiguration.class,
                  JacksonAutoConfiguration.class,
                  ProblemDetailsAutoConfiguration.class,
                  TraceAutoConfiguration.class))
          .withUserConfiguration(Application.class)
          .withPropertyValues("openelements.server-events.enabled=true");

  @Test
  @DisplayName("tells a first poll without a cursor to fetch everything")
  void firstPollWithoutACursorResets() {
    runner.run(
        context -> {
          final String epoch = context.getBean(ServerEventStream.class).epoch();

          mockMvc(context)
              .perform(get(POLL).with(jwtFor("u1")))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.reset").value(true))
              .andExpect(jsonPath("$.events").isEmpty())
              .andExpect(jsonPath("$.cursor").value(epoch + "-0"))
              .andExpect(jsonPath("$.nextPollMs").value(10000));
        });
  }

  @Test
  @DisplayName("answers a valid cursor with what the subject missed and no reset flag")
  void pollWithAValidCursorReturnsWhatWasMissed() {
    runner.run(
        context -> {
          final String epoch = context.getBean(ServerEventStream.class).epoch();
          final ServerEventPublisher publisher = context.getBean(ServerEventPublisher.class);
          publisher.publish("u1", "recording.updated", "42");
          publisher.publish("u2", "recording.updated", "99");
          publisher.publishToAll("settings.changed", null);

          mockMvc(context)
              .perform(get(POLL).param("cursor", epoch + "-0").with(jwtFor("u1")))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.reset").doesNotExist())
              .andExpect(jsonPath("$.events.length()").value(2))
              .andExpect(jsonPath("$.events[0].type").value("recording.updated"))
              .andExpect(jsonPath("$.events[0].id").value("42"))
              .andExpect(jsonPath("$.events[0].at").exists())
              .andExpect(jsonPath("$.events[1].type").value("settings.changed"))
              .andExpect(jsonPath("$.events[1].id").doesNotExist())
              .andExpect(jsonPath("$.cursor").value(epoch + "-3"));
        });
  }

  @Test
  @DisplayName("answers an up-to-date cursor with nothing new")
  void pollWithNothingNew() {
    runner.run(
        context -> {
          final String epoch = context.getBean(ServerEventStream.class).epoch();
          context.getBean(ServerEventPublisher.class).publish("u1", "recording.updated", "42");

          mockMvc(context)
              .perform(get(POLL).param("cursor", epoch + "-1").with(jwtFor("u1")))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.reset").doesNotExist())
              .andExpect(jsonPath("$.events").isEmpty())
              .andExpect(jsonPath("$.cursor").value(epoch + "-1"));
        });
  }

  @Test
  @DisplayName("tells a client from another epoch to fetch everything")
  void pollWithAForeignEpochResets() {
    runner.run(
        context -> {
          final String epoch = context.getBean(ServerEventStream.class).epoch();
          context.getBean(ServerEventPublisher.class).publish("u1", "recording.updated", "42");

          mockMvc(context)
              .perform(get(POLL).param("cursor", "b1d02e55-0").with(jwtFor("u1")))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.reset").value(true))
              .andExpect(jsonPath("$.events").isEmpty())
              .andExpect(jsonPath("$.cursor").value(epoch + "-1"));
        });
  }

  @Test
  @DisplayName("tells a client whose cursor aged out to fetch everything")
  void pollWithAnEvictedCursorResets() {
    runner
        .withPropertyValues("openelements.server-events.replay.max-events=2")
        .run(
            context -> {
              final String epoch = context.getBean(ServerEventStream.class).epoch();
              final ServerEventPublisher publisher = context.getBean(ServerEventPublisher.class);
              for (int i = 0; i < 3; i++) {
                publisher.publish("u1", "recording.updated", String.valueOf(i));
              }

              mockMvc(context)
                  .perform(
                      get(POLL).param("cursor", epoch + "-0").with(jwtFor("u1")))
                  .andExpect(status().isOk())
                  .andExpect(jsonPath("$.reset").value(true))
                  .andExpect(jsonPath("$.cursor").value(epoch + "-3"));
            });
  }

  @Test
  @DisplayName("tells a client holding a position the server never handed out to fetch everything")
  void pollWithACursorFromTheFutureResets() {
    runner.run(
        context -> {
          final String epoch = context.getBean(ServerEventStream.class).epoch();
          context.getBean(ServerEventPublisher.class).publish("u1", "recording.updated", "42");

          mockMvc(context)
              .perform(get(POLL).param("cursor", epoch + "-9999").with(jwtFor("u1")))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.reset").value(true))
              .andExpect(jsonPath("$.cursor").value(epoch + "-1"));
        });
  }

  @Test
  @DisplayName("tells a client with a garbled cursor to fetch everything instead of failing")
  void pollWithAnUnparseableCursorResets() {
    runner.run(
        context ->
            mockMvc(context)
                .perform(get(POLL).param("cursor", "garbage").with(jwtFor("u1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reset").value(true)));
  }

  @Test
  @DisplayName("dictates the poll interval from its own configuration")
  void dictatesThePollInterval() {
    runner
        .withPropertyValues("openelements.server-events.poll-interval=30s")
        .run(
            context ->
                mockMvc(context)
                    .perform(get(POLL).with(jwtFor("u1")))
                    .andExpect(jsonPath("$.nextPollMs").value(30000)));
  }

  @Test
  @DisplayName("lets a subject poll while its streams are at the limit")
  void pollingIsNotSubjectToTheConnectionLimit() {
    runner
        .withPropertyValues("openelements.server-events.max-connections-per-user=1")
        .run(
            context -> {
              final ServerEventStream stream = context.getBean(ServerEventStream.class);
              assertThat(stream.register(connection("u1", stream), null)).isTrue();

              mockMvc(context)
                  .perform(get(POLL).with(jwtFor("u1")))
                  .andExpect(status().isOk());
            });
  }

  @Test
  @DisplayName("refuses a stream to a request that is authenticated without a JWT")
  void refusesAStreamWithoutAJwt() {
    runner.run(
        context ->
            mockMvc(context)
                .perform(get(PATH).with(authentication(apiKeyAuthentication())))
                .andExpect(status().isForbidden())
                .andExpect(
                    jsonPath("$.type")
                        .value(TYPE_BASE + "server-events-unsupported-authentication"))
                .andExpect(jsonPath("$.traceId").exists()));
  }

  @Test
  @DisplayName("refuses a poll to a request that is authenticated without a JWT")
  void refusesAPollWithoutAJwt() {
    runner.run(
        context ->
            mockMvc(context)
                .perform(get(POLL).with(authentication(apiKeyAuthentication())))
                .andExpect(status().isForbidden())
                .andExpect(
                    jsonPath("$.type")
                        .value(TYPE_BASE + "server-events-unsupported-authentication")));
  }

  @Test
  @DisplayName("refuses a stream once the instance limit is reached")
  void refusesAStreamBeyondTheConnectionLimit() {
    runner
        .withPropertyValues("openelements.server-events.max-connections-per-user=1")
        .run(
            context -> {
              final ServerEventStream stream = context.getBean(ServerEventStream.class);
              assertThat(stream.register(connection("u1", stream), null)).isTrue();

              mockMvc(context)
                  .perform(get(PATH).with(jwtFor("u1")))
                  .andExpect(status().isTooManyRequests())
                  .andExpect(
                      jsonPath("$.type").value(TYPE_BASE + "server-events-too-many-connections"))
                  .andExpect(jsonPath("$.traceId").exists());
            });
  }

  @Test
  @DisplayName("leaves an unauthenticated request to the application chain, which refuses it")
  void refusesAnUnauthenticatedRequest() {
    runner.run(
        context -> {
          mockMvc(context)
              .perform(get(PATH))
              .andExpect(status().isUnauthorized())
              .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")));
          mockMvc(context).perform(get(POLL)).andExpect(status().isUnauthorized());
        });
  }

  /** A request authenticated as the given subject, the way the JWT chain would. */
  private static JwtRequestPostProcessor jwtFor(final String subject) {
    return jwt().jwt(builder -> builder.subject(subject));
  }

  /** A connection that occupies a slot without anybody reading it. */
  private static ServerEventConnection connection(
      final String subject, final ServerEventStream stream) {
    return new ServerEventConnection(
        subject, 10, Duration.ofHours(1), Instant.MAX, Clock.systemUTC(), stream::resetFrame);
  }

  private static UsernamePasswordAuthenticationToken apiKeyAuthentication() {
    return new UsernamePasswordAuthenticationToken("an-api-key-principal", null, List.of());
  }

  private static MockMvc mockMvc(final WebApplicationContext context) {
    return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  /** Stands in for the application: the library's own {@code AuthService} and the default chain. */
  @Configuration(proxyBeanMethods = false)
  static class Application {

    @Bean
    AuthService authService() {
      return new AuthService();
    }

    /** No matcher, authentication for everything, and a 401 for an anonymous caller. */
    @Bean
    SecurityFilterChain defaultFilterChain(final HttpSecurity http) throws Exception {
      http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
          .exceptionHandling(
              exceptions ->
                  exceptions.authenticationEntryPoint(new BearerTokenAuthenticationEntryPoint()))
          .csrf(csrf -> csrf.disable());
      return http.build();
    }
  }
}
