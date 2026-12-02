package com.openelements.spring.base.services.matrix;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.containers.wait.strategy.WaitAllStrategy;
import org.testcontainers.utility.DockerImageName;

/**
 * Testcontainers implementation for Continuwuity Matrix homeserver.
 *
 * <p>Configures and starts a local Matrix homeserver with federation disabled and registration
 * enabled. Once the homeserver is ready, a default user is automatically registered using the
 * first-run registration token.
 */
public final class ContinuwuityContainer extends GenericContainer<ContinuwuityContainer> {
  private static final DockerImageName IMAGE_NAME =
      DockerImageName.parse("ghcr.io/continuwuity/continuwuity");

  static final String SERVER_NAME = "localhost";
  private final int PORT = 8008;

  private final String registrationToken = "it-registration-token";
  private final String defaultUsername = "admin";
  private final String defaultPassword = "password";
  private String defaultAccessToken;

  ContinuwuityContainer() {
    super(IMAGE_NAME);
    withExposedPorts(8008);
    withEnv("CONTINUWUITY_SERVER_NAME", SERVER_NAME);
    withEnv("CONTINUWUITY_DATABASE_PATH", "/var/lib/continuwuity");
    withEnv("CONTINUWUITY_ADDRESS", "0.0.0.0");
    withEnv("CONTINUWUITY_PORT", String.valueOf(PORT));
    withEnv("CONTINUWUITY_ALLOW_FEDERATION", "false");
    withEnv("CONTINUWUITY_ALLOW_REGISTRATION", "true");
    withEnv("CONTINUWUITY_REGISTRATION_TOKEN", registrationToken);
    withCommand("/sbin/conduwuit");
    waitingFor(
        new WaitAllStrategy()
            .withStrategy(Wait.forHttp("/_matrix/client/versions").forPort(PORT))
            .withStrategy(
                Wait.forLogMessage(
                    ".*registration token.*",
                    1)) // one-time first-account token logs on first startup
            .withStartupTimeout(Duration.ofMinutes(1)));
  }

  /** Base URL to put into {@link MatrixProperties#homeserverUrl()}, on a random host port. */
  String getBaseUrl() {
    return "http://" + getHost() + ":" + getMappedPort(PORT);
  }

  String getDefaultAccessToken() {
    return defaultAccessToken;
  }

  String getDefaultUsername() {
    return defaultUsername;
  }

  String getDefaultPassword() {
    return defaultPassword;
  }

  String getRegistrationToken() {
    return registrationToken;
  }

  /** Registers a default user as soon as the container is ready runs once per container. */
  @Override
  protected void containerIsStarted(
      final com.github.dockerjava.api.command.InspectContainerResponse info) {
    super.containerIsStarted(info);
    this.defaultAccessToken =
        new MatrixApiTestClient(getBaseUrl(), null)
            .registerUser(defaultUsername, defaultPassword, firstAccountToken());
  }

  /** Reads the one-time first-account token that Continuwuity logs on first startup. */
  private String firstAccountToken() {
    final Pattern FIRST_RUN_TOKEN = Pattern.compile("registration token\\W+(\\w+)");
    final Pattern ANSI_COLOURS = Pattern.compile("\u001B\\[[;\\d]*m");

    final String logs = ANSI_COLOURS.matcher(getLogs()).replaceAll("");
    final Matcher matcher = FIRST_RUN_TOKEN.matcher(logs);
    if (!matcher.find()) {
      throw new IllegalStateException(
          "No first-run registration token in homeserver logs:\n" + logs);
    }
    return matcher.group(1);
  }
}
