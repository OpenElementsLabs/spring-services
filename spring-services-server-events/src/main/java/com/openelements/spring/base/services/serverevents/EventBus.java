package com.openelements.spring.base.services.serverevents;

import java.util.function.Consumer;

/**
 * Fan-out of events to the instances that might hold a connection for them.
 *
 * <p>This is the seam between "something happened somewhere in the deployment" and "deliver it
 * here". {@link InMemoryEventBus} ships as the default and is correct for a <strong>single
 * instance</strong>. An application that runs more than one replaces this bean — over Postgres
 * {@code LISTEN/NOTIFY} or Redis Pub/Sub — without touching the transport.
 *
 * <h2>Contract for an implementation</h2>
 *
 * <ul>
 *   <li>{@link #publish(ServerEvent)} must reach the {@code localDelivery} consumer of
 *       <strong>every</strong> instance, the publishing one included. Each instance then decides
 *       for itself whether it holds a connection the event is addressed to.
 *   <li>Delivery is at-most-once and is not ordered across instances. Events are signals and the
 *       client refetches, so a lost or reordered signal costs a refetch, not correctness.
 *   <li>Sequencing, replay and cursors are <strong>not</strong> the bus's concern. The receiving
 *       instance stamps what arrives.
 *   <li>A payload must survive a 4 KB transport, which is what {@code
 *       openelements.server-events.max-payload} already enforces on the publishing side.
 * </ul>
 */
public interface EventBus {

  /**
   * Hands an event to every instance.
   *
   * @param event the event
   */
  void publish(ServerEvent event);

  /**
   * Registers the delivery hook of this instance.
   *
   * @param localDelivery called for every event that arrives at this instance
   */
  void subscribe(Consumer<ServerEvent> localDelivery);
}
