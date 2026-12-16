package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A lump sum with a fixed amount ({@code type} 2 in Clockodo), such as a flat fee.
 *
 * @param id the Clockodo ID of the entry
 * @param customerId the ID of the customer the entry is booked on
 * @param projectId the ID of the project the entry is booked on, or {@code null} if none
 * @param serviceId the ID of the {@link ServiceType} the lump sum is booked on
 * @param userId the ID of the Clockodo user the entry belongs to
 * @param text the description of the entry, or {@code null} if none is set
 * @param timeSince the time the lump sum is booked on
 * @param amount the amount, in the currency of the Clockodo account
 * @param billable whether the entry is billable
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LumpSumValueEntry(
    @JsonProperty("id") long id,
    @JsonProperty("customers_id") long customerId,
    @JsonProperty("projects_id") @Nullable Long projectId,
    @JsonProperty("services_id") long serviceId,
    @JsonProperty("users_id") long userId,
    @JsonProperty("text") @Nullable String text,
    @JsonProperty("time_since") Instant timeSince,
    @JsonProperty("lumpsum") BigDecimal amount,
    @JsonProperty("billable") Billability billable)
    implements Entry {}
