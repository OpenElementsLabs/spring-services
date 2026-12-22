package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Recorded working time ({@code type} 1 in Clockodo).
 *
 * @param id the Clockodo ID of the entry
 * @param customerId the ID of the customer the entry is booked on
 * @param projectId the ID of the project the entry is booked on, or {@code null} if none
 * @param serviceId the ID of the {@link ServiceType} the time was spent on
 * @param userId the ID of the Clockodo user the entry belongs to
 * @param text the description of the entry, or {@code null} if none is set
 * @param timeSince when the entry starts
 * @param timeUntil when the entry ends, or {@code null} while its clock is still running
 * @param durationSeconds the duration in seconds, or {@code null} while the clock is still running
 * @param billable whether the entry is billable
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TimeEntry(
    @JsonProperty("id") long id,
    @JsonProperty("customers_id") long customerId,
    @JsonProperty("projects_id") @Nullable Long projectId,
    @JsonProperty("services_id") long serviceId,
    @JsonProperty("users_id") long userId,
    @JsonProperty("text") @Nullable String text,
    @JsonProperty("time_since") Instant timeSince,
    @JsonProperty("time_until") @Nullable Instant timeUntil,
    @JsonProperty("duration") @Nullable Long durationSeconds,
    @JsonProperty("billable") Billability billable)
    implements Entry {}
