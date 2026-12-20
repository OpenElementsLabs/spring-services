package com.openelements.spring.base.serverevents;

import com.openelements.spring.base.SpringServicesCoreAutoConfiguration;
import com.openelements.spring.base.security.AuthService;
import com.openelements.spring.base.services.serverevents.DefaultServerEventPublisher;
import com.openelements.spring.base.services.serverevents.EventBus;
import com.openelements.spring.base.services.serverevents.InMemoryEventBus;
import com.openelements.spring.base.services.serverevents.ServerEventPublisher;
import com.openelements.spring.base.services.serverevents.ServerEventStream;
import com.openelements.spring.base.services.serverevents.ServerEventsController;
import com.openelements.spring.base.services.serverevents.ServerEventsProperties;
import java.time.Clock;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import tools.jackson.databind.ObjectMapper;

/**
 * Auto-configuration of the server-events transport.
 *
 * <p>Gated on {@code openelements.server-events.enabled=true} rather than on classpath presence:
 * the feature opens an HTTP path and holds one thread per connected client, so it must be a
 * deliberate decision of the application and must not appear on an upgrade of {@code
 * spring-services-all}.
 *
 * <p>Every bean is guarded by {@link ConditionalOnMissingBean}. An application replaces the fan-out
 * by declaring its own {@link EventBus} — the usual reason being a second instance — or any other
 * part by declaring a bean of the same type.
 *
 * <p>The clock and the executor are no default candidates for autowiring. They are injected here by
 * qualifier only, so an application that injects a {@link Clock} or an {@link Executor} by type
 * keeps getting its own bean and does not fail with two candidates once this feature is enabled.
 *
 * <p>Runs after {@link TaskExecutionAutoConfiguration}, which backs off as soon as any {@link
 * Executor} bean exists: the executor of this feature must not take the place of the application's
 * task executor.
 */
@AutoConfiguration(
    after = {
      SpringServicesCoreAutoConfiguration.class,
      ServletWebSecurityAutoConfiguration.class,
      TaskExecutionAutoConfiguration.class
    })
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(
    prefix = "openelements.server-events",
    name = "enabled",
    havingValue = "true")
@EnableConfigurationProperties(ServerEventsProperties.class)
public class ServerEventsAutoConfiguration {

  /** Bean name of the clock the transport measures its deadlines against. */
  public static final String CLOCK_BEAN_NAME = "serverEventsClock";

  /** Bean name of the executor that runs one writer per connection. */
  public static final String EXECUTOR_BEAN_NAME = "serverEventsTaskExecutor";

  private static final Logger LOG = LoggerFactory.getLogger(ServerEventsAutoConfiguration.class);

  /** Creates the auto-configuration. */
  public ServerEventsAutoConfiguration() {}

  /**
   * The clock for heartbeats, stream deadlines and replay ageing. A bean of its own name and no
   * default candidate, so that it never competes with a {@link Clock} of the application.
   *
   * @return the system clock in UTC
   */
  @Bean(name = CLOCK_BEAN_NAME, defaultCandidate = false)
  @ConditionalOnMissingBean(name = CLOCK_BEAN_NAME)
  public Clock serverEventsClock() {
    return Clock.systemUTC();
  }

  /**
   * Runs the writers, one virtual thread per open connection.
   *
   * @return the executor
   */
  @Bean(name = EXECUTOR_BEAN_NAME, defaultCandidate = false)
  @ConditionalOnMissingBean(name = EXECUTOR_BEAN_NAME)
  public SimpleAsyncTaskExecutor serverEventsTaskExecutor() {
    final SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("server-events-");
    executor.setVirtualThreads(true);
    return executor;
  }

  /**
   * The fan-out. Shipped in-memory, which is correct for a single instance only.
   *
   * @return the in-memory event bus
   */
  @Bean
  @ConditionalOnMissingBean
  public EventBus serverEventsEventBus() {
    return new InMemoryEventBus();
  }

  /**
   * The registry, the sequence numbers and the replay buffer of this instance, subscribed to the
   * bus.
   *
   * @param properties the configuration
   * @param clock the clock of this feature
   * @param eventBus the fan-out, shipped or replaced by the application
   * @return the stream
   */
  @Bean
  @ConditionalOnMissingBean
  public ServerEventStream serverEventStream(
      final ServerEventsProperties properties,
      @Qualifier(CLOCK_BEAN_NAME) final Clock clock,
      final EventBus eventBus) {
    final ServerEventStream stream = new ServerEventStream(properties, clock);
    eventBus.subscribe(stream::deliver);
    if (eventBus instanceof InMemoryEventBus) {
      LOG.info(
          "Server events are served at {} with the in-memory event bus. This is correct for a "
              + "single instance only: with more than one instance running, an event published on "
              + "one of them never reaches the clients connected to another. Declare an EventBus "
              + "bean backed by Postgres or Redis to scale out.",
          properties.path());
    } else {
      LOG.info(
          "Server events are served at {} with the event bus {}.",
          properties.path(),
          eventBus.getClass().getName());
    }
    return stream;
  }

  /**
   * The publisher an application injects.
   *
   * @param eventBus the fan-out
   * @param objectMapper measures the size of a delta
   * @param clock the clock of this feature
   * @param properties the configuration
   * @return the publisher
   */
  @Bean
  @ConditionalOnMissingBean
  public ServerEventPublisher serverEventPublisher(
      final EventBus eventBus,
      final ObjectMapper objectMapper,
      @Qualifier(CLOCK_BEAN_NAME) final Clock clock,
      final ServerEventsProperties properties) {
    return new DefaultServerEventPublisher(
        eventBus, objectMapper, clock, properties.maxPayload().toBytes());
  }

  /**
   * The stream and the polling fallback.
   *
   * @param properties the configuration
   * @param stream the registry of this instance
   * @param authService resolves the authenticated subject
   * @param executor the executor of this feature
   * @param clock the clock of this feature
   * @return the controller
   */
  @Bean
  @ConditionalOnMissingBean
  public ServerEventsController serverEventsController(
      final ServerEventsProperties properties,
      final ServerEventStream stream,
      final AuthService authService,
      @Qualifier(EXECUTOR_BEAN_NAME) final Executor executor,
      @Qualifier(CLOCK_BEAN_NAME) final Clock clock) {
    return new ServerEventsController(properties, stream, authService, executor, clock);
  }
}
