package com.openelements.spring.base.services.serverevents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.openelements.spring.base.problem.ProblemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

/** Verifies that every problem this module can produce is a well-formed one. */
@DisplayName("ServerEventsProblemType")
class ServerEventsProblemTypeTest {

  @ParameterizedTest
  @EnumSource(ServerEventsProblemType.class)
  @DisplayName("satisfies the contract of a problem type")
  void satisfiesTheContract(final ServerEventsProblemType type) {
    assertThatCode(() -> ProblemType.validate(type)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("keeps the slugs a client branches on")
  void keepsTheSlugs() {
    assertThat(ServerEventsProblemType.UNSUPPORTED_AUTHENTICATION.slug())
        .isEqualTo("server-events-unsupported-authentication");
    assertThat(ServerEventsProblemType.TOO_MANY_CONNECTIONS.slug())
        .isEqualTo("server-events-too-many-connections");
  }

  @Test
  @DisplayName("maps each problem to the status that describes it")
  void mapsEachProblemToItsStatus() {
    assertThat(ServerEventsProblemType.UNSUPPORTED_AUTHENTICATION.status())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(ServerEventsProblemType.TOO_MANY_CONNECTIONS.status())
        .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
  }
}
