package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * An entry in Clockodo. Clockodo knows three kinds, told apart by its numeric {@code type} field,
 * and each kind carries its own fields, so each is its own record:
 *
 * <ul>
 *   <li>{@link TimeEntry} ({@code type} 1): recorded working time
 *   <li>{@link LumpSumValueEntry} ({@code type} 2): a lump sum with a fixed amount
 *   <li>{@link LumpSumServiceEntry} ({@code type} 3): a quantity of a lump-sum service
 * </ul>
 *
 * <p>This interface exposes the fields all three share; a {@code switch} over the records gives the
 * rest. An entry of a type this client does not know fails as a {@link ClockodoException}.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
  @JsonSubTypes.Type(value = TimeEntry.class, name = "1"),
  @JsonSubTypes.Type(value = LumpSumValueEntry.class, name = "2"),
  @JsonSubTypes.Type(value = LumpSumServiceEntry.class, name = "3")
})
public sealed interface Entry permits TimeEntry, LumpSumValueEntry, LumpSumServiceEntry {

  /**
   * Returns the Clockodo ID of the entry.
   *
   * @return the ID
   */
  long id();

  /**
   * Returns the ID of the customer the entry is booked on.
   *
   * @return the customer ID
   */
  long customerId();

  /**
   * Returns the ID of the project the entry is booked on.
   *
   * @return the project ID, or {@code null} if the entry has no project
   */
  @Nullable Long projectId();

  /**
   * Returns the ID of the Clockodo user the entry belongs to.
   *
   * @return the user ID
   */
  long userId();

  /**
   * Returns the description of the entry.
   *
   * @return the description, or {@code null} if none is set
   */
  @Nullable String text();

  /**
   * Returns when the entry starts; for a lump sum, the time it is booked on.
   *
   * @return the start
   */
  Instant timeSince();

  /**
   * Returns whether the entry is billable.
   *
   * @return the billability
   */
  Billability billable();
}
