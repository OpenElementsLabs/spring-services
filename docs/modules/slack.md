# Slack

`spring-services-slack` connects your application to a Slack workspace. It has three features, which
you can use independently of each other:

| Feature                  | What it does                                                           | Turn it on with                                       |
| ------------------------ | ---------------------------------------------------------------------- | ----------------------------------------------------- |
| **Send messages**        | Post plain text to a channel as a bot                                  | `open-elements.slack.token`                           |
| **Receive messages**     | Get messages users write in Slack as Spring events                     | `open-elements.slack.events.enabled=true`             |
| **Edit users' messages** | Change the text of a message a user wrote, with that user's permission | `open-elements.slack.user-authorization.enabled=true` |

!!! info "New in 2.1"

    Receiving messages and editing users' messages were added in 2.1. Version 2.0 can only send.

## Quick start

### 1. Add the module

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-slack</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module.

### 2. Send a message

Create a Slack app, give its bot the scope `chat:write`, install it in your workspace and copy the
bot token (`xoxb-...`). Pass the token to your application through an environment variable:

=== "application.properties"

    ```properties
    open-elements.slack.token=${SLACK_BOT_TOKEN}
    ```

=== "application.yaml"

    ```yaml
    open-elements:
      slack:
         token: ${SLACK_BOT_TOKEN}
    ```

Then inject `SlackService`:

```java
@Service
public class OrderNotifier {

    private static final Logger log = LoggerFactory.getLogger(OrderNotifier.class);

    private final SlackService slack;

    public OrderNotifier(SlackService slack) {
        this.slack = slack;
    }

    public void orderPlaced(String orderId) {
        try {
            slack.sendMessage("#orders", "New order " + orderId); // (1)!
        } catch (SlackException e) {
            log.warn("Could not notify Slack about order {}", orderId, e); // (2)!
        }
    }
}
```

1. The first argument is a channel name (`#orders`), a channel id (`C01234ABCDE`), or a user id to
    send a direct message. The bot usually has to be a member of the channel.
1. `SlackException` is unchecked. Catch it when a failed notification must not break the operation
    that triggered it.

### 3. Receive messages (optional)

Turn the feature on and supply the **signing secret** of your Slack app (*Basic Information* in the
app settings):

=== "application.properties"

    ```properties
    open-elements.slack.events.enabled=true
    open-elements.slack.events.signing-secret=${SLACK_SIGNING_SECRET}
    ```

=== "application.yaml"

    ```yaml
    open-elements:
      slack:
        events:
          enabled: true
          signing-secret: ${SLACK_SIGNING_SECRET}
    ```

Start the application, then open *Event Subscriptions* in the Slack app settings:

1. Set the **Request URL** to `https://<your-host>/slack/events`. Slack checks the URL right away, so
    the application must be running and reachable from the internet.

1. Subscribe to the bot events you need:

    | Bot event          | Scope               | Delivers                                                |
    | ------------------ | ------------------- | ------------------------------------------------------- |
    | `app_mention`      | `app_mentions:read` | Messages that mention the bot                           |
    | `message.im`       | `im:history`        | Direct messages to the bot                              |
    | `message.channels` | `channels:history`  | **Every** message in every public channel the bot is in |

Each message now arrives as a Spring event:

```java
@Component
public class SupportBot {

    private final SlackService slack;

    public SupportBot(SlackService slack) {
        this.slack = slack;
    }

    @EventListener
    public void onMessage(SlackMessageReceivedEvent message) {
        if (message.kind() == SlackMessageKind.APP_MENTION) {
            slack.sendMessage(message.channelId(), "Thanks, we're on it.");
        }
    }
}
```

!!! warning "A verified message is still user input"

    The signature proves that a request comes from Slack, not that the author may trigger anything.
    Every member of the workspace can write to the bot. If a message starts an action, check
    `message.userId()` against your own rules first.

### 4. Edit users' messages (optional)

Slack lets only the **author** of a message edit it. To change a user's message, for example to add a
translation below the original, your application needs a token from that user. Each user grants it
once, by opening a link.

**Create the table** for the tokens in your own migrations:

```sql
CREATE TABLE oe_spring_services.slack_user_tokens (
    team_id         VARCHAR(64)  NOT NULL,
    user_id         VARCHAR(64)  NOT NULL,
    encrypted_token BYTEA        NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (team_id, user_id)
);
```

**Set up the Slack app** under *OAuth & Permissions*:

- Add the redirect URL `https://<your-host>/slack/oauth/callback`.
- Add the **user** token scope `chat:write`.
- Leave token rotation **off**. With rotation on, every authorization is rejected.

**Configure the feature.** The client id and secret are under *Basic Information*. Generate the
encryption key with `openssl rand -base64 32`:

=== "application.properties"

    ```properties
    open-elements.slack.user-authorization.enabled=true
    open-elements.slack.user-authorization.client-id=1234.5678
    open-elements.slack.user-authorization.client-secret=${SLACK_CLIENT_SECRET}
    open-elements.slack.user-authorization.public-base-url=https://app.example.com
    open-elements.slack.user-authorization.token-encryption-key=${SLACK_TOKEN_ENCRYPTION_KEY}
    ```

=== "application.yaml"

    ```yaml
    open-elements:
      slack:
        user-authorization:
          enabled: true
          client-id: "1234.5678"
          client-secret: ${SLACK_CLIENT_SECRET}
          public-base-url: https://app.example.com
          token-encryption-key: ${SLACK_TOKEN_ENCRYPTION_KEY}
    ```

**Edit the message** you received. If the user hasn't granted permission yet, send them the link:

```java
@EventListener
public void onMessage(SlackMessageReceivedEvent message) {
    String translated = message.text() + "\n\n" + translate(message.text()); // (1)!
    try {
        slack.updateUserMessage(message, translated);
    } catch (SlackUserAuthorizationRequiredException e) {
        slack.sendMessage(message.userId(),
                "Allow me to add translations to your messages: " + e.authorizationUrl());
    }
}
```

1. The new text **replaces** the old one, so include `message.text()` if you want to keep it.

## How it works

### Sending

`SlackService` calls Slack's `chat.postMessage` with the bot token and waits for the answer. The text
is passed on unchanged.

Without a token the application still starts: a warning is logged, and every `sendMessage` call throws
`SlackException`. You can therefore keep the module in every environment and set the token only where
messages should go out.

### Receiving

1. Slack sends a `POST` to `/slack/events`.
1. The library verifies the request **before** parsing it: the HMAC-SHA256 signature over the raw
    body must match the signing secret, and the timestamp must be within five minutes.
1. If you configured `team-id` or `app-id`, events for other workspaces or apps are rejected.
1. The event is published as a `SlackMessageReceivedEvent` on a separate executor, and Slack gets its
    `200` right away. Your listener can take as long as it needs; if it throws, the error is logged.

Only messages written by people become events. Messages from bots, edits, deletions and "user joined"
notices are dropped, so a listener that answers in the same channel never receives its own answer.

Slack repeats an event when it gets no timely answer. The library remembers event ids for one hour
and delivers each event once per application instance.

### Editing users' messages

1. The user opens `/slack/oauth/authorize` in your application, which redirects to Slack's consent
    dialog.
1. After the user agrees, Slack redirects back to `/slack/oauth/callback`. The library exchanges the
    code for the user's token and stores it **encrypted** (AES-256-GCM).
1. `updateUserMessage` loads the token of the message's author and calls Slack's `chat.update`. Slack
    shows the message as edited.

The token belongs to whoever confirmed the dialog, so a user can only authorize for themselves. If
Slack no longer accepts a token, it is deleted, and the next edit asks for authorization again. With
receiving enabled, you can also subscribe to the bot event `tokens_revoked`, which deletes revoked
tokens right away.

### Paths that are open without a JWT

Slack and the user's browser can't send your identity provider's token, so each feature registers its
own security filter chain ahead of the [default one](../core/security.md). Each chain allows exactly
one method on exactly its own paths and exists only while the feature is enabled:

| Feature   | Open to anonymous callers                                 | Protected by                     |
| --------- | --------------------------------------------------------- | -------------------------------- |
| Receiving | `POST /slack/events`                                      | Slack's request signature        |
| Editing   | `GET /slack/oauth/authorize`, `GET /slack/oauth/callback` | A random state value in a cookie |

## Configuration

### Sending

| Property                    | Default | Description          |
| --------------------------- | ------- | -------------------- |
| `open-elements.slack.token` | none    | Bot token *(secret)* |

### Receiving

All properties start with `open-elements.slack.events.`

| Property         | Default         | Description                                                                                                                       |
| ---------------- | --------------- | --------------------------------------------------------------------------------------------------------------------------------- |
| `enabled`        | `false`         | Turns the feature on                                                                                                              |
| `signing-secret` | none            | Signing secret of the Slack app *(secret)*. Without it, the application starts with a warning and answers every event with `503`. |
| `path`           | `/slack/events` | Path of the endpoint; must match the Request URL in Slack                                                                         |
| `team-id`        | none            | Accept only this workspace. Also applies to user authorizations.                                                                  |
| `app-id`         | none            | Accept only events for this Slack app                                                                                             |

### Editing users' messages

All properties start with `open-elements.slack.user-authorization.`

| Property               | Default            | Description                                                                             |
| ---------------------- | ------------------ | --------------------------------------------------------------------------------------- |
| `enabled`              | `false`            | Turns the feature on                                                                    |
| `client-id`            | none, **required** | Client id of the Slack app                                                              |
| `client-secret`        | none, **required** | Client secret of the Slack app *(secret)*                                               |
| `public-base-url`      | none, **required** | The address users reach your application at, for example `https://app.example.com`      |
| `token-encryption-key` | none, **required** | Base64 of exactly 32 bytes *(secret)*                                                   |
| `path`                 | `/slack/oauth`     | Base path of the two endpoints. If you change it, change the redirect URL in Slack too. |

If a required value is missing, the application still starts. A warning names the missing properties,
the endpoints answer `503`, and `updateUserMessage` throws `SlackException`.

!!! tip "Environment variables"

    Spring Boot drops the dashes when it maps environment variables, so
    `open-elements.slack.token` can be set as `OPENELEMENTS_SLACK_TOKEN`.

## API reference

### `SlackService`

Package: `com.openelements.spring.base.services.slack`

| Method                                                              | Description                                |
| ------------------------------------------------------------------- | ------------------------------------------ |
| `sendMessage(String channel, String text)`                          | Posts a message as the bot.                |
| `updateUserMessage(SlackMessageReceivedEvent message, String text)` | Replaces the text of a user's message.     |
| `isUserAuthorized(String teamId, String userId)`                    | Whether a token is stored for the user.    |
| `userAuthorizationUrl()`                                            | The link a user opens to grant permission. |

All methods throw `NullPointerException` for `null` arguments. The last three throw `SlackException`
while editing is not enabled or not fully configured.

### Exceptions

| Exception                                 | When                                                                                                                                                                                |
| ----------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `SlackException`                          | No token is configured, Slack answers with an error such as `channel_not_found`, or the network fails                                                                               |
| `SlackUserAuthorizationRequiredException` | The author hasn't granted permission, or Slack no longer accepts their token. `authorizationUrl()` returns the link to send. A subclass of `SlackException`, so **catch it first**. |

### `SlackMessageReceivedEvent`

Package: `com.openelements.spring.base.services.slack.events`

| Component       | Description                                                              |
| --------------- | ------------------------------------------------------------------------ |
| `kind()`        | `SlackMessageKind.APP_MENTION` or `SlackMessageKind.MESSAGE`             |
| `text()`        | The message in Slack's markup; a mention looks like `<@U123>`            |
| `userId()`      | The author                                                               |
| `channelId()`   | Where the message was written. Pass it to `sendMessage` to answer there. |
| `channelType()` | `channel`, `group`, `im` or `mpim`; `null` for `APP_MENTION`             |
| `teamId()`      | The workspace                                                            |
| `ts()`          | Slack's timestamp, which identifies the message in its channel           |
| `threadTs()`    | The `ts` of the thread's first message, or `null` outside a thread       |
| `eventId()`     | Slack's id of the event                                                  |
| `eventTime()`   | When Slack created the event, as an `Instant`                            |

### Error responses

The endpoints answer with [problem details](../core/problem-details.md), or with an empty body when
problem details are turned off:

| Status | `type` slug                               | Cause                                                                                                        |
| ------ | ----------------------------------------- | ------------------------------------------------------------------------------------------------------------ |
| `401`  | `slack-signature-invalid`                 | Wrong signature, old timestamp, or another workspace or app                                                  |
| `413`  | `slack-event-too-large`                   | Event larger than 1 MiB                                                                                      |
| `503`  | `slack-events-not-configured`             | No signing secret                                                                                            |
| `400`  | `slack-user-authorization-rejected`       | The user cancelled, started in another browser, took longer than 10 minutes, or belongs to another workspace |
| `502`  | `slack-user-authorization-failed`         | Slack issued no usable token, for example because token rotation is on                                       |
| `503`  | `slack-user-authorization-not-configured` | A required property is missing                                                                               |

The log line for a rejected request names the exact reason. The response deliberately doesn't.

### Beans you can replace

| Bean                                | Replace it to                                                                                                                                                      |
| ----------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `SlackUserTokenStore`               | Keep user tokens elsewhere, for example in a secret store. The table is then not needed. Never store tokens in plain text; `SlackTokenCipher` does the encryption. |
| `SlackEventDeduplicator`            | Change how long event ids are remembered                                                                                                                           |
| `slackEventsTaskExecutor` (by name) | Control the threads that run your listeners                                                                                                                        |

## Caveats

**Plain text only**: Messages have no Block Kit, no attachments and no thread replies. A bot answer to a
message in a thread appears in the channel, not in the thread.

**Sending blocks and isn't retried**: `sendMessage` waits for Slack and sends once. A failed message is
not queued. Call it from a background thread if response time matters.

**A mention can arrive twice**: If the Slack app subscribes to both `app_mention` and `message.channels`,
a mention in a channel is delivered once as `APP_MENTION` and once as `MESSAGE`. Check `kind()`.

**Repeated events with several instances**: Event ids are remembered per instance, in memory. A repeat
that reaches a different instance is delivered again. Make listeners safe to run twice.

**Editing drops rich formatting**: Only formatting that is part of the text survives, such as `*bold*`,
mentions and links. Anything Slack keeps apart from the text is removed.

**User tokens are powerful**: A stored token can post and edit as that user wherever they can write.
Protect the encryption key accordingly.

**Changing the encryption key signs everyone out**: Tokens that can't be decrypted are deleted, and each
user has to authorize again.

**The default token store needs PostgreSQL**: It uses `INSERT ... ON CONFLICT`. On another database,
provide your own `SlackUserTokenStore` bean.
