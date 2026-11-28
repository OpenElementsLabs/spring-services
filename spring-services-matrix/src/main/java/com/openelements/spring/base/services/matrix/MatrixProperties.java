package com.openelements.spring.base.services.matrix;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration properties for the Matrix messaging service, bound from the {@code open-elements.matrix} prefix.
 *
 * <p>{@link MatrixService} uses these properties to authenticate as a bot user against a Matrix
 * homeserver through the Matrix Client-Server API. The bot user must already be a joined
 * member of every room it sends messages to.
 *
 * <p>If no access token is set, the application still starts and the {@link MatrixService}
 * bean is still registered. A warning is logged at startup, and every send attempt fails
 * fast with a {@link MatrixException}.
 *
 * <p>Example configuration:
 * <pre>{@code
 * open-elements:
 *   matrix:
 *     homeserver-url: https://matrix.example.org
 *     access-token: ${MATRIX_ACCESS_TOKEN}
 * }</pre>
 *
 * @param homeserverUrl base URL of the Matrix homeserver's Client-Server API,
 *                      for example {@code https://matrix.example.org}, without the {@code /_matrix} path.
 *                      This must be the host that actually serves the API. Defaults to {@code https://matrix.org}.
 * @param accessToken access token of the bot user that sends the messages. If it is {@code null} or blank,
 *                    the Matrix integration counts as not configured.
 */
@ConfigurationProperties(prefix = "open-elements.matrix")
public record MatrixProperties (@DefaultValue("https://matrix.org") String homeserverUrl, String accessToken) {

}
