# Webhooks

Webhooks notify other systems about data changes. Every active webhook receives a JSON `POST` for each
create, update and delete made through a [data service](data-layer.md), after the change has been committed.

## Quick start

### 1. Register a webhook

A webhook is a `WebhookDto` with a URL and an `active` flag. Create one through `WebhookDataService`,
then check that the URL is reachable with a ping:

```java
WebhookDto hook = webhookDataService.save(
        new WebhookDto(null, "https://hooks.example.com/books", true, null, null));

webhookSender.ping(hook.id()); // sends a test call and waits for it

Integer status = webhookDataService.findById(hook.id())
        .map(WebhookDto::lastStatus)
        .orElseThrow(); // 200 if the receiver answered OK
```

That's all: from now on, the URL receives every data change in the application.

### 2. Let administrators manage webhooks

The library ships no REST endpoint, so restrict yours to administrators. A webhook URL decides
where your data is sent:

```java
public record WebhookRequest(@NotBlank @URL(protocol = "https") String url) {} // (1)!
```

1. `WebhookDataService` accepts any string as a URL. `@URL` comes from Hibernate Validator, which is
    part of `spring-boot-starter-validation`.

```java
@RestController
@RequestMapping("/api/admin/webhooks")
@RequiresAppAdmin
public class WebhookAdminController {

    private final WebhookDataService webhooks;
    private final WebhookSender sender;

    public WebhookAdminController(WebhookDataService webhooks, WebhookSender sender) {
        this.webhooks = webhooks;
        this.sender = sender;
    }

    @GetMapping
    public List<WebhookDto> list() {
        return webhooks.getAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WebhookDto create(@Valid @RequestBody WebhookRequest request) {
        return webhooks.save(new WebhookDto(null, request.url(), true, null, null));
    }

    @PostMapping("/{id}/ping")
    public WebhookDto ping(@PathVariable UUID id) {
        sender.ping(id);
        return webhooks.findByIdOrThrow(id); // now with lastStatus and lastCalledAt
    }

    @PutMapping("/{id}/active")
    public WebhookDto setActive(@PathVariable UUID id, @RequestBody boolean active) {
        WebhookDto hook = webhooks.findByIdOrThrow(id);
        return webhooks.save(new WebhookDto(id, hook.url(), active, hook.lastStatus(),
                hook.lastCalledAt()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        webhooks.delete(id);
    }
}
```

For brevity, the example doesn't map unknown ids to `404`; see
[Data layer](data-layer.md#returning-404-from-a-rest-controller) for that.

### 3. Receive the calls

Your receiver gets a JSON body like this for every change:

```json
{
  "eventId": "6f1c0c2e-5a7e-4c38-9d55-1b0f3b1a9e21",
  "eventType": "UPDATED",
  "dataClass": "com.example.books.BookDto",
  "data": {
    "id": "0b6e4c1a-3f1d-4a8e-8f0a-6d3c2b1a0e9f",
    "title": "Effective Java",
    "author": "Joshua Bloch"
  },
  "timestamp": "2026-01-02T03:04:05.123456Z"
}
```

Tips for writing the receiver:

- **Answer quickly with a `2xx`.** The sender waits up to 10 seconds; do slow work in the background.
- **Filter by `dataClass`.** You receive changes for *every* type, not just the ones you care
    about.
- **Don't rely on the order of calls.** Calls run in parallel, so an `UPDATED` can arrive before the
    matching `CREATED`. Compare `timestamp` if order matters.
- **Check the URL secret.** Calls carry no signature, so put a hard-to-guess secret in the URL
    (`https://hooks.example.com/books/7Hq2...`) and reject calls without it.

## How it works

### From change to call

1. A data service saves a change and publishes `OnObjectCreate`, `OnObjectUpdate` or
    `OnObjectDelete` (see [Data layer](data-layer.md#lifecycle-events)).
1. `WebhookEventListener` waits until the transaction has **committed**. If it rolls back, nothing
    is sent.
1. `WebhookSender` loads all active webhooks and hands one call per webhook to its own executor,
    `webhookTaskExecutor`, which runs each call on a new virtual thread.
1. The request that made the change continues right away; it doesn't wait for any receiver.
1. When a call finishes, its result is stored on the webhook as `lastStatus` and `lastCalledAt`.

Every active webhook receives every change. There is no filter by type or event per webhook.

!!! info "Changed in 2.1"

    Up to 2.0, calls ran one after another on the thread that saved the data, so a slow receiver
    delayed the request that made the change, by up to 20 seconds per unreachable URL. Recording the
    result also published an `OnObjectUpdate<WebhookDto>`, which created an audit entry for every
    delivery. Neither happens anymore. See [Upgrade to 2.1](../releases/upgrade-to-2.1.md).

### Payload

| Field       | Description                                                                                    |
| ----------- | ---------------------------------------------------------------------------------------------- |
| `eventId`   | A random UUID per change. Every webhook receives the same `eventId` for the same change.       |
| `eventType` | `CREATED`, `UPDATED` or `DELETED`                                                              |
| `dataClass` | The fully qualified name of the DTO class                                                      |
| `data`      | The DTO as JSON. For `UPDATED`, the state after the change; for `DELETED`, the deleted object. |
| `timestamp` | When the call was prepared, after the commit, as an ISO-8601 string                            |

A ping sends only `eventId` and `timestamp`.

The payload is written with Spring's default JSON settings, not with your application's own
`ObjectMapper` configuration. Every date and time in `data`, like `timestamp`, is an ISO-8601
string. In 1.x, `Instant` values were numbers of seconds; see
[Upgrade to 2.0](../releases/upgrade-to-2.0.md).

### Ping

`WebhookSender.ping(id)` sends a ping payload to one webhook, active or not, and records the
result. Unlike data events, it runs **on the calling thread**, so `lastStatus` is up to date as soon
as `ping` returns.

### `lastStatus`

| Value                                  | Meaning                                                              |
| -------------------------------------- | -------------------------------------------------------------------- |
| `null`                                 | Never called                                                         |
| HTTP status (`200`, `404`, `500`, ...) | The receiver answered with this status                               |
| `0`                                    | Connection error: unknown host, connection refused, invalid URL, ... |
| `-1`                                   | Timeout                                                              |

Recording the result changes only `lastStatus` and `lastCalledAt`. It publishes no event, so it
creates no audit entry and doesn't trigger webhooks itself.

## Configuration

There are no configuration properties. Connect and read timeouts are fixed at 10 seconds each.

| Bean                  | Purpose                                                                                                                                                                      |
| --------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `webhookRestClient`   | The `RestClient` that sends the calls, with the 10-second timeouts                                                                                                           |
| `webhookTaskExecutor` | The executor that runs data-event calls on virtual threads. Never injected into your own `Executor` injection points, so Spring Boot's default task executor stays in place. |

## API reference

### `WebhookDataService`

A regular [data service](data-layer.md#using-the-service) for `WebhookDto`, plus:

| Method                                              | Behavior                                                                                                       |
| --------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| `findAllActive()`                                   | All webhooks with `active = true`                                                                              |
| `recordCall(UUID id, int status, Instant calledAt)` | Stores the result of a call. Used by `WebhookSender`; does nothing if the webhook was deleted in the meantime. |

### `WebhookSender`

| Method          | Behavior                                                                                                                                        |
| --------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `ping(UUID id)` | Sends a ping to one webhook, active or not, on the calling thread, and records the result. Throws `IllegalArgumentException` for an unknown id. |

### `WebhookDto`

| Component      | Type      | Description                                              |
| -------------- | --------- | -------------------------------------------------------- |
| `id`           | `UUID`    |                                                          |
| `url`          | `String`  | Where calls are sent                                     |
| `active`       | `boolean` | Only active webhooks receive data events                 |
| `lastStatus`   | `Integer` | Result of the last call; see [`lastStatus`](#laststatus) |
| `lastCalledAt` | `Instant` | Time of the last call                                    |

### Table `oe_spring_services.webhooks`

See [Database](database.md) for the full SQL.

| Column                           | Type                        | Rules                 |
| -------------------------------- | --------------------------- | --------------------- |
| `id`, `created_at`, `updated_at` |                             | From `AbstractEntity` |
| `url`                            | text, up to 2048 characters | Required              |
| `active`                         | boolean                     | Required              |
| `last_status`                    | integer                     | Optional              |
| `last_called_at`                 | timestamp                   | Optional              |

## Caveats

**Webhooks send all your data**: `data` is the full DTO of *every* data service in the application: your own, and the library's
tags, comments and webhooks. Comments include their author's name and email address, and a new
or changed webhook sends its own URL, secret included, to every other webhook. Register only
receivers you trust with all of it, and keep secrets out of your DTOs.

**One attempt, no retries, no signature**: A failed call is recorded in `lastStatus` and never repeated. Requests carry no signature or authentication header. Use HTTPS and a secret in the URL, and watch `lastStatus` to notice broken
receivers.

**Calls are lost when the application stops**: Calls wait in memory only. If the application stops or crashes after a commit but before a call has been sent, that call is gone. Webhooks are a notification, not a guaranteed delivery.

**Calls can arrive out of order**: Each call runs on its own thread, so two quick changes to the same object, or calls to several
webhooks, can arrive in any order.

**There is no limit on parallel calls**: Every change starts one call per active webhook at once. A bulk import of 1,000 objects with
three webhooks starts 3,000 calls almost at the same time, which your receivers have to cope
with.

**Only data services trigger webhooks**: Updates that changed nothing, [settings](settings.md), [users](users.md),
[API keys](api-keys.md) and direct repository calls send nothing. Neither do events you publish yourself
outside a transaction.

**Anyone who can manage webhooks can make your server call any URL**: That includes addresses inside your own network. Restrict webhook management to administrators, and consider allowing only known hosts.
