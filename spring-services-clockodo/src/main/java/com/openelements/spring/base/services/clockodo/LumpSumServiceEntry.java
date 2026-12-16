package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A quantity of a lump-sum service ({@code type} 3 in Clockodo), such as "3 site visits". It
 * references a lump-sum service, which has its own price per unit, instead of a {@link
 * ServiceType}.
 *
 * @param id the Clockodo ID of the entry
 * @param customerId the ID of the customer the entry is booked on
 * @param projectId the ID of the project the entry is booked on, or {@code null} if none
 * @param lumpSumServiceId the ID of the lump-sum service
 * @param userId the ID of the Clockodo user the entry belongs to
 * @param text the description of the entry, or {@code null} if none is set
 * @param timeSince the time the entry is booked on
 * @param quantity how many units of the lump-sum service are booked
 * @param billable whether the entry is billable
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LumpSumServiceEntry(
    @JsonProperty("id") long id,
    @JsonProperty("customers_id") long customerId,
    @JsonProperty("projects_id") @Nullable Long projectId,
    @JsonProperty("lumpsum_services_id") long lumpSumServiceId,
    @JsonProperty("users_id") long userId,
    @JsonProperty("text") @Nullable String text,
    @JsonProperty("time_since") Instant timeSince,
    @JsonProperty("lumpsum_services_amount") BigDecimal quantity,
    @JsonProperty("billable") Billability billable)
    implements Entry {}
