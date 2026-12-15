package com.openelements.spring.base.clockodo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.openelements.spring.base.services.clockodo.ClockodoProperties;
import com.openelements.spring.base.services.clockodo.ClockodoService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Activation tests for {@link ClockodoAutoConfiguration}.
 *
 * <p>The module is opt-in, so the interesting behaviour is that nothing happens without {@code
 * open-elements.clockodo.enabled=true} — in particular no start-up failure for missing credentials
 * — and that an enabled module without credentials refuses to start.
 */
@DisplayName("ClockodoAutoConfiguration")
class ClockodoAutoConfigurationTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ClockodoAutoConfiguration.class));

  private final ApplicationContextRunner enabled =
      runner.withPropertyValues(
          "open-elements.clockodo.enabled=true",
          "open-elements.clockodo.api-user=bot@example.com",
          "open-elements.clockodo.api-key=secret-key",
          "open-elements.clockodo.application-name=test-app",
          "open-elements.clockodo.contact-email=dev@example.com");

  @Test
  @DisplayName(
      "Registers nothing and needs no credentials while open-elements.clockodo.enabled is unset")
  void inertByDefault() {
    runner.run(
        context ->
            assertThat(context)
                .hasNotFailed()
                .doesNotHaveBean(ClockodoService.class)
                .doesNotHaveBean(ClockodoProperties.class));
  }

  @Test
  @DisplayName("Registers the service with the default base URL when enabled with credentials")
  void activatesWhenEnabled() {
    enabled.run(
        context -> {
          assertThat(context).hasNotFailed().hasSingleBean(ClockodoService.class);
          assertThat(context.getBean(ClockodoProperties.class).baseUrl())
              .isEqualTo(ClockodoProperties.DEFAULT_BASE_URL);
        });
  }

  @Test
  @DisplayName("Fails start-up when enabled without open-elements.clockodo.api-key")
  void doesNotStartWithoutApiKey() {
    runner
        .withPropertyValues(
            "open-elements.clockodo.enabled=true",
            "open-elements.clockodo.api-user=bot@example.com",
            "open-elements.clockodo.application-name=test-app",
            "open-elements.clockodo.contact-email=dev@example.com")
        .run(
            context ->
                assertThat(context)
                    .hasFailed()
                    .getFailure()
                    .rootCause()
                    .hasMessageContaining("open-elements.clockodo.api-key"));
  }

  @Test
  @DisplayName("Backs off for a ClockodoService of the application")
  void usesAServiceOfTheApplication() {
    final ClockodoService own = mock(ClockodoService.class);
    enabled
        .withBean(ClockodoService.class, () -> own)
        .run(context -> assertThat(context.getBean(ClockodoService.class)).isSameAs(own));
  }
}
