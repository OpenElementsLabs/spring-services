package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

/** Verifies the defaults the module ships and the values it refuses. */
@DisplayName("ServerEventsProperties")
class ServerEventsPropertiesTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(Config.class);

  @Test
  @DisplayName("ships the documented defaults")
  void shipsTheDocumentedDefaults() {
    runner.run(
        context -> {
          final ServerEventsProperties properties = context.getBean(ServerEventsProperties.class);

          assertThat(properties.enabled()).isFalse();
          assertThat(properties.path()).isEqualTo("/api/events");
          assertThat(properties.pollPath()).isEqualTo("/api/events/poll");
          assertThat(properties.heartbeatInterval()).isEqualTo(Duration.ofSeconds(20));
          assertThat(properties.retry()).isEqualTo(Duration.ofSeconds(3));
          assertThat(properties.pollInterval()).isEqualTo(Duration.ofSeconds(10));
          assertThat(properties.maxPayload()).isEqualTo(DataSize.ofKilobytes(4));
          assertThat(properties.maxDuration()).isEqualTo(Duration.ofHours(1));
          assertThat(properties.maxConnectionsPerUser()).isEqualTo(4);
          assertThat(properties.maxConnections()).isEqualTo(1000);
          assertThat(properties.queueCapacity()).isEqualTo(100);
          assertThat(properties.replay().maxEvents()).isEqualTo(100);
          assertThat(properties.replay().maxAge()).isEqualTo(Duration.ofMinutes(5));
        });
  }

  @Test
  @DisplayName("binds every property from configuration")
  void bindsEveryProperty() {
    runner
        .withPropertyValues(
            "openelements.server-events.enabled=true",
            "openelements.server-events.path=/api/push",
            "openelements.server-events.heartbeat-interval=5s",
            "openelements.server-events.retry=1s",
            "openelements.server-events.poll-interval=30s",
            "openelements.server-events.max-payload=8KB",
            "openelements.server-events.max-duration=2h",
            "openelements.server-events.max-connections-per-user=2",
            "openelements.server-events.max-connections=50",
            "openelements.server-events.queue-capacity=10",
            "openelements.server-events.replay.max-events=20",
            "openelements.server-events.replay.max-age=1m")
        .run(
            context -> {
              final ServerEventsProperties properties =
                  context.getBean(ServerEventsProperties.class);

              assertThat(properties.enabled()).isTrue();
              assertThat(properties.pollPath()).isEqualTo("/api/push/poll");
              assertThat(properties.heartbeatInterval()).isEqualTo(Duration.ofSeconds(5));
              assertThat(properties.maxPayload()).isEqualTo(DataSize.ofKilobytes(8));
              assertThat(properties.maxDuration()).isEqualTo(Duration.ofHours(2));
              assertThat(properties.maxConnectionsPerUser()).isEqualTo(2);
              assertThat(properties.maxConnections()).isEqualTo(50);
              assertThat(properties.queueCapacity()).isEqualTo(10);
              assertThat(properties.replay().maxEvents()).isEqualTo(20);
              assertThat(properties.replay().maxAge()).isEqualTo(Duration.ofMinutes(1));
            });
  }

  @Test
  @DisplayName("refuses a configuration the transport could not honour")
  void refusesAnImpossibleConfiguration() {
    assertFails("openelements.server-events.heartbeat-interval=0s");
    assertFails("openelements.server-events.retry=-1s");
    assertFails("openelements.server-events.poll-interval=0s");
    assertFails("openelements.server-events.max-duration=0s");
    assertFails("openelements.server-events.max-payload=0B");
    assertFails("openelements.server-events.max-connections-per-user=0");
    assertFails("openelements.server-events.max-connections=0");
    assertFails("openelements.server-events.queue-capacity=0");
    assertFails("openelements.server-events.replay.max-events=0");
    assertFails("openelements.server-events.replay.max-age=0s");
  }

  private void assertFails(final String property) {
    runner
        .withPropertyValues(property)
        .run(context -> assertThat(context).as(property).hasFailed());
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(ServerEventsProperties.class)
  static class Config {}
}
