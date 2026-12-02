/**
 * Sends notification messages to <a href="https://matrix.org/">Matrix</a> rooms as a bot user.
 *
 * <p>The entry point is {@link com.openelements.spring.base.services.matrix.MatrixService}. Inject
 * it and call {@code sendMessage} with a room ID ({@code !id:server}) or a room alias ({@code
 * #alias:server}):
 *
 * <pre>{@code
 * matrixService.sendMessage("#team-alerts:example.org", "Deployment finished");
 * matrixService.sendMessage("#team-alerts:example.org", "**Build failed** on `main`", MessageFormat.MARKDOWN);
 * }</pre>
 *
 * <h2>Configuration</h2>
 *
 * Set in {@link com.openelements.spring.base.services.matrix.MatrixProperties} under the {@code
 * open-elements.matrix} prefix:
 *
 * <pre>{@code
 * open-elements:
 *   matrix:
 *     homeserver-url: https://matrix.example.org   # default: https://matrix.org
 *     access-token: ${MATRIX_ACCESS_TOKEN}
 * }</pre>
 *
 * The bot user must already be a joined member of every target room; this package never joins rooms
 * itself. Without an access token the application still starts, but every send fails with a {@link
 * com.openelements.spring.base.services.matrix.MatrixException}.
 */
package com.openelements.spring.base.services.matrix;
