package com.openelements.spring.base.services.matrix;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

public class MatrixConfigTest {
  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(MatrixConfig.class))
          .withUserConfiguration(MatrixService.class);

  private ListAppender<ILoggingEvent> logAppender;

  @BeforeEach
  void attachLogAppender() {
    final Logger matrixServiceLogger = (Logger) LoggerFactory.getLogger(MatrixService.class);
    logAppender = new ListAppender<>();
    logAppender.start();
    matrixServiceLogger.addAppender(logAppender);
  }

  @AfterEach
  void detachLogAppender() {
    final Logger matrixServiceLogger = (Logger) LoggerFactory.getLogger(MatrixService.class);
    matrixServiceLogger.detachAppender(logAppender);
  }

  @Test
  @DisplayName(
      "With no open-elements.matrix.* configured, the context boots: MatrixService is registered, MatrixProperties contain default values, and a WARN is logged.")
  void startWithoutConfiguration() {
    contextRunner.run(
        context -> {
          assertThat(context)
              .hasNotFailed()
              .hasSingleBean(MatrixService.class)
              .hasSingleBean(MatrixProperties.class);

          final MatrixProperties properties = context.getBean(MatrixProperties.class);
          assertThat(properties.homeserverUrl()).isNotNull().isEqualTo("https://matrix.org");
          assertThat(properties.accessToken()).isNull();
          assertThat(warnMessages()).anyMatch(m -> m.contains("not configure"));
        });
  }

  @Test
  @DisplayName(
      "With open-elements.matrix.* configuration set, the context boots: MatrixService is registered, MatrixProperties contain configure values, and no WARN is logged.")
  void startWithConfiguration() {
    contextRunner
        .withPropertyValues(
            "open-elements.matrix.homeserver-url=https://test-homeserver.com",
            "open-elements.matrix.access-token=mc-test-token")
        .run(
            context -> {
              assertThat(context)
                  .hasNotFailed()
                  .hasSingleBean(MatrixService.class)
                  .hasSingleBean(MatrixProperties.class);

              final MatrixProperties properties = context.getBean(MatrixProperties.class);
              assertThat(properties.homeserverUrl())
                  .isNotNull()
                  .isEqualTo("https://test-homeserver.com");
              assertThat(properties.accessToken()).isNotNull().isEqualTo("mc-test-token");
              assertThat(warnMessages()).noneMatch(m -> m.contains("not configure"));
            });
  }

  private java.util.List<String> warnMessages() {
    return logAppender.list.stream()
        .filter(e -> e.getLevel() == Level.WARN)
        .map(ILoggingEvent::getFormattedMessage)
        .toList();
  }
}
