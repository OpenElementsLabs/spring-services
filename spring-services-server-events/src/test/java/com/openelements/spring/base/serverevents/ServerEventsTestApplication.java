package com.openelements.spring.base.serverevents;

import com.openelements.spring.base.problem.ProblemDetailsAutoConfiguration;
import com.openelements.spring.base.security.AuthService;
import com.openelements.spring.base.trace.TraceAutoConfiguration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * An application that uses the module the way a real one does: a JWT-authenticating default chain
 * without a matcher, plus the library's {@code AuthService}. Nothing of the module is configured
 * here beyond switching it on, which is the point.
 *
 * <p>The {@link JwtDecoder} is a stand-in for the identity provider: the bearer token <em>is</em>
 * the subject, optionally followed by {@code ~<seconds>} to set the token's lifetime or {@code
 * ~none} for a token without an expiry. The separator is a character Spring's bearer-token resolver
 * accepts; most punctuation it does not, and the request would never reach the decoder. That keeps
 * the tests free of key material while still exercising the real resource-server filter.
 */
@SpringBootConfiguration
@ImportAutoConfiguration({
  ServerEventsAutoConfiguration.class,
  TomcatServletWebServerAutoConfiguration.class,
  DispatcherServletAutoConfiguration.class,
  WebMvcAutoConfiguration.class,
  HttpMessageConvertersAutoConfiguration.class,
  JacksonAutoConfiguration.class,
  SecurityAutoConfiguration.class,
  SecurityFilterAutoConfiguration.class,
  ServletWebSecurityAutoConfiguration.class,
  ProblemDetailsAutoConfiguration.class,
  TraceAutoConfiguration.class
})
class ServerEventsTestApplication {

  /** Separates the subject from the token's lifetime in a test token. */
  static final String LIFETIME_SEPARATOR = "~";

  /** The lifetime suffix of a token that never expires. */
  static final String NO_EXPIRY = "none";

  @Bean
  AuthService authService() {
    return new AuthService();
  }

  @Bean
  JwtDecoder jwtDecoder() {
    return token -> {
      final int separator = token.indexOf(LIFETIME_SEPARATOR);
      final String subject = separator < 0 ? token : token.substring(0, separator);
      final String lifetime = separator < 0 ? null : token.substring(separator + 1);
      final Instant issuedAt = Instant.now();
      final Jwt.Builder jwt =
          Jwt.withTokenValue(token)
              .header("alg", "none")
              .subject(subject)
              .issuedAt(issuedAt)
              .claim("sub", subject);
      if (!NO_EXPIRY.equals(lifetime)) {
        final long seconds = lifetime == null ? 3600 : Long.parseLong(lifetime);
        jwt.expiresAt(issuedAt.plus(seconds, ChronoUnit.SECONDS));
      }
      return jwt.build();
    };
  }

  /** The stand-in for the default chain of {@code spring-services-core}. */
  @Bean
  SecurityFilterChain defaultFilterChain(final HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(csrf -> csrf.disable());
    return http.build();
  }
}
