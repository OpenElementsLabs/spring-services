/**
 * Reads customers, projects, services and time entries from <a
 * href="https://www.clockodo.com">Clockodo</a>.
 *
 * <p>The entry point is {@link com.openelements.spring.base.services.clockodo.ClockodoService}:
 *
 * <pre>{@code
 * List<Customer> customers = clockodo.getCustomers();
 * Optional<Project> project = clockodo.getProject(42);
 * List<Entry> entries = clockodo.getEntries(since, until);
 * }</pre>
 *
 * <h2>Configuration</h2>
 *
 * The module is off by default. Set in {@link
 * com.openelements.spring.base.services.clockodo.ClockodoProperties} under the {@code
 * open-elements.clockodo} prefix:
 *
 * <pre>{@code
 * open-elements:
 *   clockodo:
 *     enabled: true
 *     api-user: bot@example.com
 *     api-key: ${CLOCKODO_API_KEY}
 *     application-name: my-app
 *     contact-email: dev@example.com
 * }</pre>
 *
 * When enabled, all four of {@code api-user}, {@code api-key}, {@code application-name} and {@code
 * contact-email} are required; start-up fails without them.
 *
 * <p>Null-marked package (JSpecify): every type is non-null unless annotated {@link
 * org.jspecify.annotations.Nullable}.
 */
@NullMarked
package com.openelements.spring.base.services.clockodo;

import org.jspecify.annotations.NullMarked;
