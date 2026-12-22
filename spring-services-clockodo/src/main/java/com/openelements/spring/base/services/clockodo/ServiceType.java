package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

/**
 * What Clockodo calls a <em>service</em>: the kind of work a time entry records, such as
 * "Development" or "Consulting".
 *
 * <p>Named {@code ServiceType} rather than {@code Service} so that it does not clash with Spring's
 * {@code @Service} annotation in the code that uses it.
 *
 * @param id the Clockodo ID of the service
 * @param name the name of the service
 * @param number the service number, or {@code null} if none is set
 * @param active whether the service is active
 * @param note a note about the service, or {@code null} if none is set
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ServiceType(
    @JsonProperty("id") long id,
    @JsonProperty("name") String name,
    @JsonProperty("number") @Nullable String number,
    @JsonProperty("active") boolean active,
    @JsonProperty("note") @Nullable String note) {}
