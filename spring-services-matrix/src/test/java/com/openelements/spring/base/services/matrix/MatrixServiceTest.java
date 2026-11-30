package com.openelements.spring.base.services.matrix;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
public class MatrixServiceTest {
  @Container static final ContinuwuityContainer homeserver = new ContinuwuityContainer();

  private MatrixApiTestClient apiTestClient;
  private MatrixService matrixService;

  @BeforeEach
  void setup() {
    matrixService =
        new MatrixService(
            new MatrixProperties(homeserver.getBaseUrl(), homeserver.getDefaultAccessToken()));

    apiTestClient =
        new MatrixApiTestClient(homeserver.getBaseUrl(), homeserver.getDefaultAccessToken());
  }

  @Test
  void sendsPlainMessageToRoom() {
    var room = apiTestClient.createRoom("test");
    assertThatCode(() -> matrixService.sendMessage(room, "Hello Matrix"))
        .doesNotThrowAnyException();
  }

  @Test
  void failsForRoomTheBotIsNotIn() {
    final String roomId = apiTestClient.createRoom("temp");
    apiTestClient.leaveRoom(roomId); // leave the room

    assertThatThrownBy(() -> matrixService.sendMessage(roomId, "Hello Matrix"))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("M_FORBIDDEN");
  }

  @Test
  void failsForUnknownAlias() {
    assertThatThrownBy(() -> matrixService.sendMessage("#does-not-exist:localhost", "Hello Matrix"))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("M_NOT_FOUND");
  }

  @Test
  void failsWithInvalidToken() {
    final String roomId = apiTestClient.createRoom("demo");
    final MatrixService wrongToken =
        new MatrixService(new MatrixProperties(homeserver.getBaseUrl(), "invalid-access-token"));

    assertThatThrownBy(() -> wrongToken.sendMessage(roomId, "Hello Matrix"))
        .isInstanceOf(MatrixException.class)
        .hasMessageContaining("HTTP 401")
        .hasMessageContaining("M_UNKNOWN_TOKEN");
  }
}
