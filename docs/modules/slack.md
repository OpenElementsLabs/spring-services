# Slack

`spring-services-slack` posts plain-text messages to Slack channels as a bot user. It provides a
single `SlackService` bean with one method, `sendMessage(channel, text)`, that wraps the Slack Web
API method `chat.postMessage`. When and why a message is sent is up to your application.

## Installation

Add the module next to `spring-services-core`. The version is managed by the BOM (see
[Installation](../getting-started/installation.md)):

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-slack</artifactId>
</dependency>
```

The module pulls in the official Slack SDK (`com.slack.api:slack-api-client`). If you depend on
`spring-services-all`, the Slack module is already included.

## Activation

The auto-configuration `SlackAutoConfiguration` activates as soon as the module is on the classpath.
It is guarded by `@ConditionalOnClass(com.slack.api.Slack.class)`, so it stays inert if the Slack SDK
has been excluded. There is no `enabled` flag.

What happens depends on the token:

| Token                      | Result                                                                                                                                                                        |
|----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Set and not blank          | A Slack `MethodsClient` bean is created and `SlackService` sends messages.                                                                                                    |
| Missing or blank           | The application still starts. `SlackService` is registered, no `MethodsClient` bean exists, a `WARN` is logged at startup, and every `sendMessage` call throws `SlackException`. |

This lets you keep the module in every environment and configure the token only where Slack
messages should actually go out.

## Configuration

| Property                    | Default | Description                                                     |
|-----------------------------|---------|-----------------------------------------------------------------|
| `open-elements.slack.token` | none    | Slack bot token (`xoxb-…`) used to authenticate API calls.      |

The token is a secret. Supply it through an environment variable or your secret manager and never
commit it:

```properties
open-elements.slack.token=${SLACK_BOT_TOKEN}
```

The token belongs to a Slack app installed in your workspace. Slack requires the `chat:write` scope
for `chat.postMessage`, and the bot usually has to be a member of the target channel; otherwise Slack
answers with an error such as `not_in_channel`, which surfaces as a `SlackException`.

See [Configuration](../getting-started/configuration.md) for how properties are supplied in general.

## Usage

Inject `SlackService` and call `sendMessage`. The channel can be a name (`#general`) or a channel ID
(`C01234ABCDE`); both are passed to Slack unchanged.

```java
import com.openelements.spring.base.services.slack.SlackException;
import com.openelements.spring.base.services.slack.SlackService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class OrderNotifier {

    private static final Logger LOG = LoggerFactory.getLogger(OrderNotifier.class);

    private final SlackService slackService;

    public OrderNotifier(final SlackService slackService) {
        this.slackService = slackService;
    }

    public void orderPlaced(final String orderId, final String orderUrl) {
        try {
            slackService.sendMessage("#orders", "New order " + orderId + ": " + orderUrl);
        } catch (final SlackException e) {
            // A failed notification should not break the business operation.
            LOG.warn("Could not notify Slack about order {}", orderId, e);
        }
    }
}
```

The text is sent as-is. Slack renders URLs in the text as links; the library does not rewrite or
format the text.

## Errors and caveats

`sendMessage` throws:

| Exception              | When                                                                                                         |
|------------------------|--------------------------------------------------------------------------------------------------------------|
| `NullPointerException` | `channel` or `text` is `null`.                                                                               |
| `SlackException`       | No token is configured (message names the property `open-elements.slack.token`).                             |
| `SlackException`       | Slack answers with `ok=false`, for example `channel_not_found`; the Slack error code is in the message.       |
| `SlackException`       | The Slack SDK throws `SlackApiException`, for example `invalid_auth` for a revoked token; set as the cause. |
| `SlackException`       | A network error (`IOException`) occurs; set as the cause.                                                    |

`SlackException` is an unchecked exception.

Further points to keep in mind:

- The call is synchronous: it blocks the calling thread until Slack answers. Move it off the request
  thread (for example with `@Async`) if latency matters.
- There are no retries. A failed message is not queued or resent.
- Only top-level plain-text messages are supported: no threads, no Block Kit, no attachments.
- The library sets no timeouts of its own; the Slack SDK's defaults apply.
