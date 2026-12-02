package com.openelements.spring.base.services.matrix;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Test utility for interacting with a Matrix homeserver through the Matrix Client-Server API.
 *
 * <p>Provides helper operations for managing test users and rooms, including user registration,
 * room creation, and leaving rooms.
 */
public final class MatrixApiTestClient {
  private final RestClient client;

  MatrixApiTestClient(String homeserverUrl, String accessToken) {
    final JdkClientHttpRequestFactory requestFactory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());

    requestFactory.setReadTimeout(Duration.ofSeconds(10));
    final RestClient.Builder builder =
        RestClient.builder()
            .baseUrl(homeserverUrl + "/_matrix/client/v3")
            .requestFactory(requestFactory);
    if (accessToken != null) {
      builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
    }
    this.client = builder.build();
  }

  /** Creates new user and return access token for it. */
  String registerUser(final String username, final String password, final String token) {
    final Map<String, Object> request = Map.of("username", username, "password", password);

    // 1. Get session id
    final String session =
        client
            .post()
            .uri("/register")
            .contentType(MediaType.APPLICATION_JSON)
            .body(request)
            .exchange(
                (req, res) -> {
                  final Map<String, Object> body =
                      res.bodyTo(new ParameterizedTypeReference<>() {});
                  if (body == null || !(body.get("session") instanceof String s)) {
                    throw new IllegalStateException("No UIA session in register response: " + body);
                  }
                  return s;
                });

    // 2. Register user
    final Map<String, Object> response =
        client
            .post()
            .uri("/register")
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                Map.of(
                    "username", username,
                    "password", password,
                    "auth",
                        Map.of(
                            "type", "m.login.registration_token",
                            "token", token,
                            "session", session)))
            .retrieve()
            .body(new ParameterizedTypeReference<>() {});
    return (String) response.get("access_token");
  }

  /** Creates a room as the user (so the user joined) and returns room ID. */
  String createRoom(final String aliasName) {
    final Map<String, Object> response =
        client
            .post()
            .uri("/createRoom")
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("room_alias_name", aliasName, "preset", "private_chat"))
            .retrieve()
            .body(new ParameterizedTypeReference<>() {});
    return (String) response.get("room_id");
  }

  /** Makes user leave a room, e.g. to test sending to a room it is not in. */
  void leaveRoom(final String roomId) {
    client
        .post()
        .uri("/rooms/{roomId}/leave", roomId)
        .contentType(MediaType.APPLICATION_JSON)
        .body(Map.of())
        .retrieve()
        .toBodilessEntity();
  }
}
