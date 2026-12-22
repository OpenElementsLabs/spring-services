package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Whether an {@link Entry} is billable, sent by Clockodo as a number. */
public enum Billability {
  /** The API user may not see whether the entry is billable ({@code -1}). */
  NOT_AVAILABLE(-1),
  /** Not billable ({@code 0}). */
  NOT_BILLABLE(0),
  /** Billable, not yet billed ({@code 1}). */
  BILLABLE(1),
  /** Already billed ({@code 2}). */
  BILLED(2);

  private final int code;

  Billability(final int code) {
    this.code = code;
  }

  /**
   * Returns the billability for the number Clockodo sends.
   *
   * @param code the number from the {@code billable} field
   * @return the matching billability
   * @throws IllegalArgumentException if Clockodo sent a number this client does not know
   */
  @JsonCreator
  static Billability fromCode(final int code) {
    for (final Billability billability : values()) {
      if (billability.code == code) {
        return billability;
      }
    }
    throw new IllegalArgumentException("Unknown Clockodo billability: " + code);
  }
}
