# Webhooks

Webhooks notify external HTTP endpoints about data changes. Every registered, active webhook
receives a JSON `POST` for each create, update and delete performed through an
`AbstractDbBackedDataService`, after the change has been committed.

## How it works

1. A data service publishes `OnObjectCreate`, `OnObjectUpdate` or `OnObjectDelete`
   (see [Data layer](data-layer.md#lifecycle-events)).
2. `WebhookEventListener` receives the event with
   `@TransactionalEventListener(phase = AFTER_COMMIT)`. If the transaction rolls back, nothing is
   sent.
3. `WebhookSender` loads all active webhooks and posts the payload to each URL, one after another.
4. The HTTP status of the call and the call time are stored on the webhook row (`lastStatus`,
   `lastCalledAt`).

Every DTO type is sent to every active webhook. There is no per-webhook filter by type or event.

## Payload

Data events are serialized from `WebhookDataEventPayload`:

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

| Field | Description |
| --- | --- |
| `eventId` | Random UUID per delivery. Use it to detect duplicates. |
| `eventType` | `CREATED`, `UPDATED` or `DELETED`. |
| `dataClass` | The DTO class. |
| `data` | The DTO as JSON. For `UPDATED` it is the state after the update; for `DELETED` it is the DTO of the deleted object. |
| `timestamp` | When the payload was created, as an ISO-8601 string. |

A ping sends only `eventId` and `timestamp`.

The payload is serialized with Spring's default JSON converter, not with a customized
`ObjectMapper` of your application. Every `Instant` in `data` is therefore written as an ISO-8601
string as well. Since 2.0 this replaces the epoch-seconds number used in 1.x, see
[Upgrade to 2.0](../releases/upgrade-to-2.0.md).

!!! warning "Webhooks expose your DTOs"
    `data` is the full DTO of every data service in the application, including library DTOs such
    as `UserDto`. Only register endpoints you trust with that data, and make sure your DTOs do not
    carry secrets.

## Managing webhooks

`WebhookDataService` is a regular data service for `WebhookDto(UUID id, String url, boolean active,
Integer lastStatus, Instant lastCalledAt)`.

```java
WebhookDto hook = webhookDataService.save(
    new WebhookDto(null, "https://hooks.example.com/books", true, null, null));

webhookSender.ping(hook.id());   // sends a ping, updates lastStatus
webhookDataService.findById(hook.id()).map(WebhookDto::lastStatus);

// deactivate without deleting
webhookDataService.save(new WebhookDto(hook.id(), hook.url(), false, hook.lastStatus(), hook.lastCalledAt()));
```

| Method | Behaviour |
| --- | --- |
| `WebhookDataService.findAllActive()` | All webhooks with `active = true`. |
| `WebhookSender.ping(UUID id)` | Posts a ping payload to one webhook, active or not, and records the result. Throws `IllegalArgumentException` for an unknown id. |

### `lastStatus`

| Value | Meaning |
| --- | --- |
| `null` | Never called. |
| HTTP status (`200`, `404`, `500`, ...) | The endpoint answered with this status. |
| `0` | Connection error (unknown host, connection refused, ...). |
| `-1` | Timeout. |

## Configuration

There are no configuration properties. Connect and read timeout are fixed at 10 seconds each, set on
the `RestClient` bean named `webhookRestClient`.

## Caveats

- **No retries, no signature.** A failed call is recorded in `lastStatus` and not retried. Requests
  carry no signature or authentication header; use a hard-to-guess URL or a secret in the URL, and
  HTTPS.
- **Delivery is synchronous.** `WebhookSender` declares its per-webhook method `@Async`, but calls it
  from within the same bean, so Spring's async proxy is not involved. Calls are made one after
  another on the thread that committed the transaction, after the commit. With many webhooks or
  slow endpoints this delays the response of the request that changed the data, by up to 10 seconds
  per unreachable endpoint.
- **Recording the status is itself a data change.** The status is written through
  `WebhookDataService.save(...)`, which publishes an `OnObjectUpdate<WebhookDto>`. Expect
  [audit-log](audit-log.md) entries for `WebhookDto` after deliveries.
- **No-op updates send nothing.** An update that changes nothing publishes no event and therefore
  no webhook call.
- **Settings are not sent.** Changes through `SettingsDataService` or direct repository calls do not
  publish events.
- The library ships no REST endpoint for managing webhooks. If you add one, restrict it to
  administrators: a webhook URL decides where your data is sent.
