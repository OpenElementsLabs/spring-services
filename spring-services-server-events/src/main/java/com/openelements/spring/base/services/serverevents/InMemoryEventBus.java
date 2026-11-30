package com.openelements.spring.base.services.serverevents;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The event bus of a single instance: {@link #publish(ServerEvent)} hands the event straight to
 * every registered consumer, on the calling thread.
 *
 * <p>Correct for <strong>one</strong> instance only. With a second instance running, an event
 * published on one of them never reaches the clients connected to the other, and nothing fails
 * loudly — which is why the auto-configuration logs the fact at startup.
 */
public class InMemoryEventBus implements EventBus {

  private static final Logger LOG = LoggerFactory.getLogger(InMemoryEventBus.class);

  private final List<Consumer<ServerEvent>> consumers = new CopyOnWriteArrayList<>();

  /** Creates an empty bus. */
  public InMemoryEventBus() {}

  @Override
  public void publish(final ServerEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    for (final Consumer<ServerEvent> consumer : consumers) {
      try {
        consumer.accept(event);
      } catch (final RuntimeException e) {
        LOG.error("A server-event consumer failed for event of type {}", event.type(), e);
      }
    }
  }

  @Override
  public void subscribe(final Consumer<ServerEvent> localDelivery) {
    consumers.add(Objects.requireNonNull(localDelivery, "localDelivery must not be null"));
  }
}
