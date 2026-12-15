package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A project in Clockodo. Every project belongs to one {@link Customer}.
 *
 * @param id the Clockodo ID of the project
 * @param customerId the ID of the customer the project belongs to
 * @param name the name of the project
 * @param number the project number, or {@code null} if none is set
 * @param active whether the project is active
 * @param billableDefault whether new entries for this project are billable by default
 * @param completed whether the project is completed
 * @param completedAt when the project was completed, or {@code null} if it is not
 * @param note a note about the project, or {@code null} if none is set or the API user may not see
 *     it
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Project(
    @JsonProperty("id") long id,
    @JsonProperty("customers_id") long customerId,
    @JsonProperty("name") String name,
    @JsonProperty("number") @Nullable String number,
    @JsonProperty("active") boolean active,
    @JsonProperty("billable_default") boolean billableDefault,
    @JsonProperty("completed") boolean completed,
    @JsonProperty("completed_at") @Nullable Instant completedAt,
    @JsonProperty("note") @Nullable String note) {}
