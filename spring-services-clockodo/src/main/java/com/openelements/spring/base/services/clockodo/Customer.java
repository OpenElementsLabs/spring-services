package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

/**
 * A customer in Clockodo. Every time entry and every project belongs to one.
 *
 * @param id the Clockodo ID of the customer
 * @param name the name of the customer
 * @param number the customer number, or {@code null} if none is set
 * @param active whether the customer is active
 * @param billableDefault whether new entries for this customer are billable by default
 * @param note a note about the customer, or {@code null} if none is set or the API user may not see
 *     it (only owners and managers can)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Customer(
    @JsonProperty("id") long id,
    @JsonProperty("name") String name,
    @JsonProperty("number") @Nullable String number,
    @JsonProperty("active") boolean active,
    @JsonProperty("billable_default") boolean billableDefault,
    @JsonProperty("note") @Nullable String note) {}
