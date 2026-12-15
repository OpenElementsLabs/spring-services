package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonCreator;

/** The kind of an {@link Entry}, sent by Clockodo as a number. */
public enum EntryType {
  /** Recorded working time ({@code 1}). */
  TIME(1),
  /** A lump sum with a fixed value ({@code 2}). */
  LUMPSUM_VALUE(2),
  /** A quantity of a lump-sum service ({@code 3}). */
  LUMPSUM_SERVICE(3);

  private final int code;

  EntryType(final int code) {
    this.code = code;
  }

  /**
   * Returns the type for the number Clockodo sends.
   *
   * @param code the number from the {@code type} field
   * @return the matching type
   * @throws IllegalArgumentException if Clockodo sent a number this client does not know
   */
  @JsonCreator
  static EntryType fromCode(final int code) {
    for (final EntryType type : values()) {
      if (type.code == code) {
        return type;
      }
    }
    throw new IllegalArgumentException("Unknown Clockodo entry type: " + code);
  }
}
