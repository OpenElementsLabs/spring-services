package com.openelements.spring.base.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import com.openelements.spring.base.security.AuthService;
import com.openelements.spring.base.services.serverevents.EventBus;
import com.openelements.spring.base.services.serverevents.InMemoryEventBus;
import com.openelements.spring.base.services.serverevents.ServerEvent;
import com.openelements.spring.base.services.serverevents.ServerEventPublisher;
import com.openelements.spring.base.services.serverevents.ServerEventStream;
import com.openelements.spring.base.services.serverevents.ServerEventsController;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

/** Verifies when the module appears, and that an application can replace any part of it. */
@DisplayName("ServerEventsAutoConfiguration")
@ExtendWith(OutputCaptureExtension.class)
class ServerEventsAutoConfigurationTest {

  private final WebApplicationContextRunner runner =
      new WebApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  ServerEventsAutoConfiguration.class,
                  WebMvcAutoConfiguration.class,
                  HttpMessageConvertersAutoConfiguration.class,
                  JacksonAutoConfiguration.class))
          .withUserConfiguration(Application.class);

  @Test
  @DisplayName("stays out of an application that did not ask for it")
  void staysOutUnlessEnabled() {
    runner.run(
        context ->
            assertThat(context)
                .doesNotHaveBean(ServerEventPublisher.class)
                .doesNotHaveBean(EventBus.class)
                .doesNotHaveBean(ServerEventStream.class)
                .doesNotHaveBean(ServerEventsController.class));
  }

  @Test
  @DisplayName("wires the transport once it is enabled")
  void wiresTheTransportWhenEnabled() {
    enabled()
        .run(
            context ->
                assertThat(context)
                    .hasSingleBean(ServerEventPublisher.class)
                    .hasSingleBean(EventBus.class)
                    .hasSingleBean(ServerEventStream.class)
                    .hasSingleBean(ServerEventsController.class));
  }

  @Test
  @DisplayName("stays out of an application that is not a servlet application")
  void staysOutOfANonServletApplication() {
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(ServerEventsAutoConfiguration.class))
        .withUserConfiguration(Application.class)
        .withPropertyValues("openelements.server-events.enabled=true")
        .run(
            context ->
                assertThat(context)
                    .hasNotFailed()
                    .doesNotHaveBean(ServerEventsController.class));
  }

  @Test
  @DisplayName("maps the endpoints at the default path")
  void mapsTheEndpointsAtTheDefaultPath() {
    enabled()
        .run(
            context ->
                assertThat(mappedPaths(context))
                    .contains("/api/events", "/api/events/poll"));
  }

  @Test
  @DisplayName("maps the endpoints where the application wants them")
  void mapsTheEndpointsAtTheConfiguredPath() {
    enabled()
        .withPropertyValues("openelements.server-events.path=/api/push")
        .run(
            context ->
                assertThat(mappedPaths(context))
                    .contains("/api/push", "/api/push/poll")
                    .doesNotContain("/api/events", "/api/events/poll"));
  }

  @Test
  @DisplayName("ships the in-memory bus and says at start-up that it holds for one instance only")
  void shipsTheInMemoryBus(final CapturedOutput output) {
    enabled()
        .run(
            context -> {
              assertThat(context.getBean(EventBus.class)).isInstanceOf(InMemoryEventBus.class);
              assertThat(output)
                  .contains("in-memory event bus")
                  .contains("single instance only")
                  .contains("/api/events");
            });
  }

  @Test
  @DisplayName("steps aside for an event bus the application brings")
  void stepsAsideForACustomEventBus(final CapturedOutput output) {
    enabled()
        .withUserConfiguration(CustomEventBus.class)
        .run(
            context -> {
              assertThat(context).hasSingleBean(EventBus.class);
              assertThat(context.getBean(EventBus.class)).isInstanceOf(RecordingEventBus.class);
              assertThat(((RecordingEventBus) context.getBean(EventBus.class)).subscribers)
                  .as("the stream subscribes to whichever bus is in place")
                  .isEqualTo(1);
              assertThat(output)
                  .as("the start-up log names the implementation that is actually in place")
                  .contains(RecordingEventBus.class.getName())
                  .doesNotContain("single instance only");
            });
  }

  @Test
  @DisplayName("steps aside for a publisher, a stream or a controller the application brings")
  void stepsAsideForOtherCustomBeans() {
    enabled()
        .withUserConfiguration(CustomPublisher.class)
        .run(
            context -> {
              assertThat(context).hasSingleBean(ServerEventPublisher.class);
              assertThat(context.getBean(ServerEventPublisher.class))
                  .isInstanceOf(NoOpPublisher.class);
            });
  }

  @Test
  @DisplayName("keeps its clock and executor out of the application's autowiring")
  void keepsItsClockAndExecutorOutOfTheWay() {
    enabled()
        .withUserConfiguration(ApplicationClockAndExecutor.class)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(Clock.class))
                  .as("the application's clock is still the one injected by type")
                  .isEqualTo(ApplicationClockAndExecutor.APPLICATION_CLOCK);
              assertThat(context.getBean(Executor.class))
                  .isSameAs(context.getBean("applicationExecutor"));
            });
  }

  @Test
  @DisplayName("lets the application replace the clock and the executor by name")
  void letsTheApplicationReplaceTheClockAndExecutorByName() {
    enabled()
        .withUserConfiguration(ReplacedClock.class)
        .run(
            context ->
                assertThat(
                        context.getBean(
                            ServerEventsAutoConfiguration.CLOCK_BEAN_NAME, Clock.class))
                    .isEqualTo(ReplacedClock.FIXED));
  }

  private WebApplicationContextRunner enabled() {
    return runner.withPropertyValues("openelements.server-events.enabled=true");
  }

  private static Iterable<String> mappedPaths(final ApplicationContext context) {
    return context.getBean(RequestMappingHandlerMapping.class).getHandlerMethods().keySet().stream()
        .flatMap(info -> info.getDirectPaths().stream())
        .toList();
  }

  /** Stands in for the application: the library's {@code AuthService} is always present. */
  @Configuration(proxyBeanMethods = false)
  static class Application {

    @Bean
    AuthService authService() {
      return new AuthService();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class CustomEventBus {

    @Bean
    EventBus eventBus() {
      return new RecordingEventBus();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class CustomPublisher {

    @Bean
    ServerEventPublisher serverEventPublisher() {
      return new NoOpPublisher();
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class ApplicationClockAndExecutor {

    static final Clock APPLICATION_CLOCK = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);

    @Bean
    Clock applicationClock() {
      return APPLICATION_CLOCK;
    }

    @Bean
    Executor applicationExecutor() {
      return Runnable::run;
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class ReplacedClock {

    static final Clock FIXED = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);

    @Bean(name = ServerEventsAutoConfiguration.CLOCK_BEAN_NAME)
    Clock serverEventsClock() {
      return FIXED;
    }
  }

  /** An event bus that only records that the stream subscribed to it. */
  static final class RecordingEventBus implements EventBus {

    private int subscribers;

    @Override
    public void publish(final ServerEvent event) {
      // Nothing is delivered in this test.
    }

    @Override
    public void subscribe(final Consumer<ServerEvent> localDelivery) {
      subscribers++;
    }
  }

  /** A publisher that does nothing, to prove the shipped one backs off. */
  static final class NoOpPublisher implements ServerEventPublisher {

    @Override
    public void publish(final String sub, final String type, final @Nullable String id) {}

    @Override
    public void publish(
        final String sub,
        final String type,
        final @Nullable String id,
        final JsonNode delta) {}

    @Override
    public void publishToAll(final String type, final @Nullable String id) {}

    @Override
    public void publishToAll(
        final String type, final @Nullable String id, final JsonNode delta) {}
  }
}
