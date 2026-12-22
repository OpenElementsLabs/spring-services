package com.openelements.spring.base.services.clockodo;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.ResourceAccessException;

/**
 * Tests {@link ClockodoService} against a WireMock stub of the Clockodo API. The JSON bodies use
 * the snake_case field names and response envelopes of the real API.
 */
@DisplayName("ClockodoService")
class ClockodoServiceTest {

  private static final String API_KEY = "secret-api-key";

  private static WireMockServer wireMockServer;

  private ClockodoService service;

  @BeforeAll
  static void startWireMock() {
    wireMockServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
    wireMockServer.start();
  }

  @AfterAll
  static void stopWireMock() {
    wireMockServer.stop();
  }

  @BeforeEach
  void setUp() {
    wireMockServer.resetAll();
    service = new ClockodoService(properties(wireMockServer.baseUrl()));
  }

  private static ClockodoProperties properties(final String baseUrl) {
    return new ClockodoProperties(
        true, "bot@example.com", API_KEY, "test-app", "dev@example.com", baseUrl);
  }

  @Test
  @DisplayName("Sends the credentials and the application identification")
  void sendsRequiredHeaders() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers")).willReturn(okJson(customers(1, 1))));

    service.getCustomers();

    wireMockServer.verify(
        getRequestedFor(urlPathEqualTo("/v3/customers"))
            .withHeader("X-ClockodoApiUser", equalTo("bot@example.com"))
            .withHeader("X-ClockodoApiKey", equalTo(API_KEY))
            .withHeader("X-Clockodo-External-Application", equalTo("test-app;dev@example.com"))
            .withHeader("Accept", equalTo("application/json")));
  }

  @Test
  @DisplayName("getCustomers() requests every page and returns the items of all pages in order")
  void getCustomersFollowsPaging() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers"))
            .withQueryParam("page", equalTo("1"))
            .willReturn(okJson(customers(1, 2))));
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers"))
            .withQueryParam("page", equalTo("2"))
            .willReturn(okJson(customers(2, 2))));

    final List<Customer> customers = service.getCustomers();

    assertThat(customers).extracting(Customer::id).containsExactly(1L, 2L);
    wireMockServer.verify(2, getRequestedFor(urlPathEqualTo("/v3/customers")));
  }

  @Test
  @DisplayName("getCustomers() returns an empty list when Clockodo reports no pages")
  void getCustomersWithoutAnyCustomer() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers"))
            .willReturn(
                okJson(
                    """
                    {"paging": {"items_per_page": 50, "current_page": 1, "count_pages": 0, "count_items": 0},
                     "data": []}
                    """)));

    assertThat(service.getCustomers()).isEmpty();
  }

  @Test
  @DisplayName("getCustomer(id) maps the fields of the data envelope, null number included")
  void getCustomerMapsFields() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers/7"))
            .willReturn(
                okJson(
                    """
                    {"data": {"id": 7, "name": "ACME", "number": null, "active": true,
                              "billable_default": false, "note": "key account", "color": 3}}
                    """)));

    assertThat(service.getCustomer(7))
        .contains(new Customer(7, "ACME", null, true, false, "key account"));
  }

  @Test
  @DisplayName("getCustomer(id) returns empty on HTTP 404")
  void getCustomerNotFound() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers/99")).willReturn(aResponse().withStatus(404)));

    assertThat(service.getCustomer(99)).isEmpty();
  }

  @Test
  @DisplayName("getProjects() reads /v4/projects and maps the customer ID and completion time")
  void getProjectsMapsFields() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v4/projects"))
            .willReturn(
                okJson(
                    """
                    {"paging": {"count_pages": 1},
                     "data": [{"id": 3, "customers_id": 7, "name": "Website", "number": "P-3",
                               "active": false, "billable_default": true, "completed": true,
                               "completed_at": "2026-11-30T16:00:00Z", "note": null}]}
                    """)));

    assertThat(service.getProjects())
        .containsExactly(
            new Project(
                3,
                7,
                "Website",
                "P-3",
                false,
                true,
                true,
                Instant.parse("2026-11-30T16:00:00Z"),
                null));
  }

  @Test
  @DisplayName("getProject(id) reads /v4/projects/{id}")
  void getProjectById() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v4/projects/3"))
            .willReturn(
                okJson(
                    """
                    {"data": {"id": 3, "customers_id": 7, "name": "Website", "active": true,
                              "billable_default": true, "completed": false, "completed_at": null}}
                    """)));

    assertThat(service.getProject(3)).map(Project::name).contains("Website");
  }

  @Test
  @DisplayName("getServiceTypes() and getServiceType(id) read /v4/services")
  void getServiceTypes() {
    final String service1 =
        """
        {"id": 5, "name": "Development", "number": "S-1", "active": true, "note": null}
        """;
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v4/services"))
            .willReturn(
                okJson("{\"paging\": {\"count_pages\": 1}, \"data\": [" + service1 + "]}")));
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v4/services/5")).willReturn(okJson("{\"data\": " + service1 + "}")));

    final ServiceType expected = new ServiceType(5, "Development", "S-1", true, null);
    assertThat(service.getServiceTypes()).containsExactly(expected);
    assertThat(service.getServiceType(5)).contains(expected);
  }

  @Test
  @DisplayName(
      "getEntries(since, until) sends the range in whole seconds as ISO 8601 UTC and maps each entry type")
  void getEntriesSendsRangeAndMapsEntries() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v2/entries"))
            .withQueryParam("time_since", equalTo("2026-12-01T00:00:00Z"))
            .withQueryParam("time_until", equalTo("2026-12-08T00:00:00Z"))
            .willReturn(
                okJson(
                    """
                    {"paging": {"items_per_page": 1000, "current_page": 1, "count_pages": 1, "count_items": 3},
                     "filter": null,
                     "entries": [
                       {"id": 11, "type": 1, "customers_id": 7, "projects_id": 3, "services_id": 5,
                        "users_id": 2, "text": "Login page", "time_since": "2026-12-01T08:00:00Z",
                        "time_until": "2026-12-01T10:30:00Z", "duration": 9000, "billable": 1},
                       {"id": 12, "type": 1, "customers_id": 7, "projects_id": null, "services_id": 5,
                        "users_id": 2, "text": null, "time_since": "2026-12-07T09:00:00Z",
                        "time_until": null, "duration": null, "billable": -1},
                       {"id": 15, "type": 2, "customers_id": 7, "projects_id": 3, "services_id": 5,
                        "users_id": 2, "text": "Hosting flat fee", "time_since": "2026-12-03T16:00:00Z",
                        "time_until": null, "lumpsum": 250.50, "billable": 1}
                     ]}
                    """)));

    final List<Entry> entries =
        service.getEntries(
            Instant.parse("2026-12-01T00:00:00.750Z"), Instant.parse("2026-12-08T00:00:00Z"));

    assertThat(entries)
        .containsExactly(
            new TimeEntry(
                11,
                7,
                3L,
                5,
                2,
                "Login page",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-01T10:30:00Z"),
                9000L,
                Billability.BILLABLE),
            new TimeEntry(
                12,
                7,
                null,
                5,
                2,
                null,
                Instant.parse("2026-12-07T09:00:00Z"),
                null,
                null,
                Billability.NOT_AVAILABLE),
            new LumpSumValueEntry(
                15,
                7,
                3L,
                5,
                2,
                "Hosting flat fee",
                Instant.parse("2026-12-03T16:00:00Z"),
                new BigDecimal("250.50"),
                Billability.BILLABLE));
  }

  @Test
  @DisplayName("getEntries(since, until) rejects a range whose end is not after its start")
  void getEntriesRejectsEmptyRange() {
    final Instant now = Instant.parse("2026-12-01T00:00:00Z");

    assertThatThrownBy(() -> service.getEntries(now, now))
        .isInstanceOf(IllegalArgumentException.class);
    wireMockServer.verify(0, getRequestedFor(urlPathEqualTo("/v2/entries")));
  }

  @Test
  @DisplayName("getEntry(id) reads the entry envelope of /v2/entries/{id}, lump-sum type included")
  void getEntryById() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v2/entries/13"))
            .willReturn(
                okJson(
                    """
                    {"entry": {"id": 13, "type": 3, "customers_id": 7, "projects_id": null,
                               "users_id": 2, "text": null, "time_since": "2026-12-02T12:00:00Z",
                               "time_until": null, "billable": 2, "lumpsum_services_id": 4,
                               "lumpsum_services_amount": 2}}
                    """)));

    assertThat(service.getEntry(13))
        .contains(
            new LumpSumServiceEntry(
                13,
                7,
                null,
                4,
                2,
                null,
                Instant.parse("2026-12-02T12:00:00Z"),
                new BigDecimal("2"),
                Billability.BILLED));
  }

  @Test
  @DisplayName(
      "An error status becomes a ClockodoException with the status, path and error body, never the API key")
  void errorStatusBecomesClockodoException() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers"))
            .willReturn(
                aResponse()
                    .withStatus(401)
                    .withHeader("Content-Type", "application/json")
                    .withBody(
                        "{\"errors\": [{\"type\": \"General\", \"message\": \"Authentication failed\"}]}")));

    assertThatThrownBy(() -> service.getCustomers())
        .isInstanceOfSatisfying(
            ClockodoException.class, e -> assertThat(e.statusCode()).isEqualTo(OptionalInt.of(401)))
        .hasMessageContaining("GET /v3/customers returned HTTP 401")
        .hasMessageContaining("Authentication failed")
        .hasMessageNotContaining(API_KEY);
  }

  @Test
  @DisplayName("An error status on a single-item read is not mistaken for not-found")
  void errorStatusOnGetById() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers/7")).willReturn(aResponse().withStatus(500)));

    assertThatThrownBy(() -> service.getCustomer(7))
        .isInstanceOfSatisfying(
            ClockodoException.class,
            e -> assertThat(e.statusCode()).isEqualTo(OptionalInt.of(500)));
  }

  @Test
  @DisplayName("A successful by-ID read with an empty body fails as a ClockodoException")
  void emptyBodyOnByIdReadBecomesClockodoException() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers/7")).willReturn(aResponse().withStatus(200)));

    assertThatThrownBy(() -> service.getCustomer(7))
        .isInstanceOfSatisfying(
            ClockodoException.class,
            e -> {
              assertThat(e.statusCode()).isEqualTo(OptionalInt.of(200));
              assertThat(e).hasMessageContaining("empty body");
            });
  }

  @Test
  @DisplayName("A successful list read with an empty body fails as a ClockodoException")
  void emptyBodyOnListReadBecomesClockodoException() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v3/customers")).willReturn(aResponse().withStatus(200)));

    assertThatThrownBy(() -> service.getCustomers())
        .isInstanceOfSatisfying(
            ClockodoException.class,
            e -> {
              assertThat(e.statusCode()).isEqualTo(OptionalInt.of(200));
              assertThat(e).hasMessageContaining("empty body");
            });
  }

  @Test
  @DisplayName("An unknown entry type fails as a ClockodoException without a status code")
  void unreadableResponseBecomesClockodoException() {
    wireMockServer.stubFor(
        get(urlPathEqualTo("/v2/entries/14"))
            .willReturn(
                okJson(
                    """
                    {"entry": {"id": 14, "type": 9, "customers_id": 7, "users_id": 2,
                               "time_since": "2026-12-02T12:00:00Z", "billable": 0}}
                    """)));

    assertThatThrownBy(() -> service.getEntry(14))
        .isInstanceOfSatisfying(ClockodoException.class, e -> assertThat(e.statusCode()).isEmpty());
  }

  @Test
  @DisplayName("An unreachable Clockodo fails as a ClockodoException without a status code")
  void unreachableBecomesClockodoException() throws IOException {
    final int freePort;
    try (ServerSocket socket = new ServerSocket(0)) {
      freePort = socket.getLocalPort();
    }
    final ClockodoService offline = new ClockodoService(properties("http://localhost:" + freePort));

    assertThatThrownBy(offline::getCustomers)
        .isInstanceOfSatisfying(ClockodoException.class, e -> assertThat(e.statusCode()).isEmpty())
        .hasCauseInstanceOf(ResourceAccessException.class);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"api-user", "api-key", "application-name", "contact-email"})
  @DisplayName("Refuses to start without each required property, naming it")
  void requiresEveryCredential(final String missing) {
    final ClockodoProperties properties =
        new ClockodoProperties(
            true,
            missing.equals("api-user") ? null : "bot@example.com",
            missing.equals("api-key") ? " " : API_KEY,
            missing.equals("application-name") ? null : "test-app",
            missing.equals("contact-email") ? "" : "dev@example.com",
            ClockodoProperties.DEFAULT_BASE_URL);

    assertThatThrownBy(() -> new ClockodoService(properties))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("openelements.clockodo." + missing);
  }

  @Test
  @DisplayName("ClockodoProperties.toString() masks the API key")
  void propertiesMaskTheApiKey() {
    assertThat(properties("https://my.clockodo.com/api").toString())
        .doesNotContain(API_KEY)
        .contains("apiKey=****")
        .contains("apiUser=bot@example.com");
  }

  /** A customers page with one customer whose ID equals the page number. */
  private static String customers(final int page, final int countPages) {
    return """
        {"paging": {"items_per_page": 1, "current_page": %d, "count_pages": %d, "count_items": %d},
         "data": [{"id": %d, "name": "Customer %d", "number": null, "active": true,
                   "billable_default": true}]}
        """
        .formatted(page, countPages, countPages, page, page);
  }
}
