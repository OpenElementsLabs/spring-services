package com.openelements.spring.base.services.clockodo;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;
import org.springframework.web.client.RestClientException;

/**
 * Read access to the <a href="https://docs.clockodo.com">Clockodo API</a>: customers, projects,
 * services and time entries.
 *
 * <p>Every request is made as the Clockodo user configured in {@link ClockodoProperties}, so the
 * results are limited to what that user may see. List methods follow Clockodo's paging and return
 * all items at once. Methods that read one item by ID return an empty {@link Optional} when
 * Clockodo answers {@code 404}.
 *
 * <p>Usage:
 *
 * <pre>{@code
 * List<Customer> customers = clockodo.getCustomers();
 * List<Entry> lastWeek = clockodo.getEntries(Instant.now().minus(7, ChronoUnit.DAYS), Instant.now());
 * }</pre>
 *
 * <p>Clockodo limits how many requests a user may make. A request over the limit fails with a
 * {@link ClockodoException} whose {@link ClockodoException#statusCode()} is {@code 429}. This
 * client does not retry.
 */
public class ClockodoService {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

  private static final String CUSTOMERS_PATH = "/v3/customers";
  private static final String PROJECTS_PATH = "/v4/projects";
  private static final String SERVICES_PATH = "/v4/services";
  private static final String ENTRIES_PATH = "/v2/entries";

  private final RestClient restClient;

  /**
   * Creates the service for the Clockodo account configured in {@code properties}.
   *
   * @param properties the configuration
   * @throws IllegalStateException if the API user, API key, application name or contact e-mail is
   *     missing or blank
   */
  public ClockodoService(final ClockodoProperties properties) {
    Objects.requireNonNull(properties, "properties must not be null");
    final String apiUser = required(properties.apiUser(), "api-user");
    final String apiKey = required(properties.apiKey(), "api-key");
    final String applicationName = required(properties.applicationName(), "application-name");
    final String contactEmail = required(properties.contactEmail(), "contact-email");

    final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
    final JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(READ_TIMEOUT);

    this.restClient =
        RestClient.builder()
            .requestFactory(requestFactory)
            .baseUrl(properties.baseUrl())
            .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .defaultHeader("X-ClockodoApiUser", apiUser)
            .defaultHeader("X-ClockodoApiKey", apiKey)
            .defaultHeader("X-Clockodo-External-Application", applicationName + ";" + contactEmail)
            .build();
  }

  /**
   * Returns all customers.
   *
   * @return the customers, in Clockodo's order
   * @throws ClockodoException if a request fails
   */
  public List<Customer> getCustomers() {
    return getAllPages(
        CUSTOMERS_PATH, Map.of(), new ParameterizedTypeReference<Page<Customer>>() {});
  }

  /**
   * Returns one customer.
   *
   * @param id the Clockodo ID of the customer
   * @return the customer, or empty if Clockodo knows no customer with this ID
   * @throws ClockodoException if the request fails
   */
  public Optional<Customer> getCustomer(final long id) {
    return getById(CUSTOMERS_PATH, id, new ParameterizedTypeReference<Single<Customer>>() {});
  }

  /**
   * Returns all projects.
   *
   * @return the projects, in Clockodo's order
   * @throws ClockodoException if a request fails
   */
  public List<Project> getProjects() {
    return getAllPages(PROJECTS_PATH, Map.of(), new ParameterizedTypeReference<Page<Project>>() {});
  }

  /**
   * Returns one project.
   *
   * @param id the Clockodo ID of the project
   * @return the project, or empty if Clockodo knows no project with this ID
   * @throws ClockodoException if the request fails
   */
  public Optional<Project> getProject(final long id) {
    return getById(PROJECTS_PATH, id, new ParameterizedTypeReference<Single<Project>>() {});
  }

  /**
   * Returns all services, the kinds of work entries can record.
   *
   * @return the services, in Clockodo's order
   * @throws ClockodoException if a request fails
   */
  public List<ServiceType> getServiceTypes() {
    return getAllPages(
        SERVICES_PATH, Map.of(), new ParameterizedTypeReference<Page<ServiceType>>() {});
  }

  /**
   * Returns one service.
   *
   * @param id the Clockodo ID of the service
   * @return the service, or empty if Clockodo knows no service with this ID
   * @throws ClockodoException if the request fails
   */
  public Optional<ServiceType> getServiceType(final long id) {
    return getById(SERVICES_PATH, id, new ParameterizedTypeReference<Single<ServiceType>>() {});
  }

  /**
   * Returns all entries of the API user's visible users that overlap the given time range.
   *
   * <p>Clockodo accepts whole seconds only; both bounds are truncated to seconds.
   *
   * @param since the start of the range
   * @param until the end of the range, after {@code since}
   * @return the entries, in Clockodo's order
   * @throws IllegalArgumentException if {@code until} is not after {@code since}
   * @throws ClockodoException if a request fails
   */
  public List<Entry> getEntries(final Instant since, final Instant until) {
    Objects.requireNonNull(since, "since must not be null");
    Objects.requireNonNull(until, "until must not be null");
    if (!until.isAfter(since)) {
      throw new IllegalArgumentException("until must be after since");
    }
    final Map<String, String> query =
        Map.of("time_since", formatInstant(since), "time_until", formatInstant(until));
    return getAllPages(ENTRIES_PATH, query, new ParameterizedTypeReference<Page<Entry>>() {});
  }

  /**
   * Returns one entry.
   *
   * @param id the Clockodo ID of the entry
   * @return the entry, or empty if Clockodo knows no entry with this ID
   * @throws ClockodoException if the request fails
   */
  public Optional<Entry> getEntry(final long id) {
    return getById(ENTRIES_PATH, id, new ParameterizedTypeReference<Single<Entry>>() {});
  }

  /** Requests every page of a list endpoint, starting at page 1, and returns all items. */
  private <T> List<T> getAllPages(
      final String path,
      final Map<String, String> query,
      final ParameterizedTypeReference<Page<T>> pageType) {
    final List<T> items = new ArrayList<>();
    int page = 1;
    int countPages;
    do {
      final Page<T> response = getPage(path, query, page, pageType);
      items.addAll(response.data());
      countPages = response.paging().countPages();
      page++;
    } while (page <= countPages);
    return List.copyOf(items);
  }

  private <T> Page<T> getPage(
      final String path,
      final Map<String, String> query,
      final int page,
      final ParameterizedTypeReference<Page<T>> pageType) {
    try {
      return restClient
          .get()
          .uri(
              uriBuilder -> {
                uriBuilder.path(path).queryParam("page", page);
                query.forEach(uriBuilder::queryParam);
                return uriBuilder.build();
              })
          .exchangeForRequiredValue(
              (request, response) -> {
                if (!response.getStatusCode().is2xxSuccessful()) {
                  throw errorFor(request, response);
                }
                return requiredBody(request, response, pageType);
              });
    } catch (final RestClientException e) {
      throw new ClockodoException("GET " + path + " failed: " + e.getMessage(), e);
    }
  }

  private <T> Optional<T> getById(
      final String path, final long id, final ParameterizedTypeReference<Single<T>> responseType) {
    try {
      return restClient
          .get()
          .uri(path + "/{id}", id)
          .exchangeForRequiredValue(
              (request, response) -> {
                if (response.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                  return Optional.empty();
                }
                if (!response.getStatusCode().is2xxSuccessful()) {
                  throw errorFor(request, response);
                }
                return Optional.of(requiredBody(request, response, responseType).data());
              });
    } catch (final RestClientException e) {
      throw new ClockodoException("GET " + path + "/" + id + " failed: " + e.getMessage(), e);
    }
  }

  /** Reads the body of a successful response; an empty one is an error, not a {@code null}. */
  private static <T> T requiredBody(
      final HttpRequest request,
      final ConvertibleClientHttpResponse response,
      final ParameterizedTypeReference<T> type)
      throws IOException {
    final T body = response.bodyTo(type);
    if (body == null) {
      final int status = response.getStatusCode().value();
      throw new ClockodoException(
          status,
          "%s %s returned HTTP %d with an empty body"
              .formatted(request.getMethod(), request.getURI().getPath(), status));
    }
    return body;
  }

  /**
   * Builds the exception for an error status. The message names method, path and status, and
   * carries the body as text. Clockodo's error bodies come in more than one shape (its documented
   * {@code {"error": {...}}} and, for a failed authentication, {@code {"errors": [...]}}), so the
   * body is not parsed.
   */
  private static ClockodoException errorFor(
      final HttpRequest request, final ConvertibleClientHttpResponse response) throws IOException {
    final int status = response.getStatusCode().value();
    final String body = response.bodyTo(String.class);
    return new ClockodoException(
        status,
        "%s %s returned HTTP %d: %s"
            .formatted(request.getMethod(), request.getURI().getPath(), status, body));
  }

  private static String required(final @Nullable String value, final String property) {
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(
          "open-elements.clockodo." + property + " must be set when Clockodo is enabled");
    }
    return value;
  }

  private static String formatInstant(final Instant instant) {
    return DateTimeFormatter.ISO_INSTANT.format(instant.truncatedTo(ChronoUnit.SECONDS));
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Paging(@JsonProperty("count_pages") int countPages) {}

  /**
   * A page of a list endpoint. Entries come under {@code entries}, everything else under {@code
   * data}.
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  record Page<T>(
      @JsonProperty("paging") Paging paging,
      @JsonProperty("data") @JsonAlias("entries") List<T> data) {}

  /** One item. An entry comes under {@code entry}, everything else under {@code data}. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  record Single<T>(@JsonProperty("data") @JsonAlias("entry") T data) {}
}
