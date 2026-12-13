# Problem details

Every error response the library produces or influences is an
[RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem: `Content-Type: application/problem+json`
with a stable, machine-readable `type` URI and a `traceId`. The format follows chapter 11 of the
GovStack API Design Guide, so an application can implement a GovStack building block without
writing an error layer of its own.

```http
HTTP/1.1 409 Conflict
Content-Type: application/problem+json

{
  "type": "https://open-elements.com/problems/spring-services/duplicate-contact",
  "title": "Duplicate contact",
  "status": 409,
  "detail": "A contact with this e-mail address already exists",
  "instance": "/api/contacts",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "existingContactId": "0b6f3c1e-8d9a-4a57-9a43-1b0d1f3e7c21"
}
```

**Clients compare the full `type` URI.** `status` is too coarse to branch on, and `title` is prose.
Slugs are a published contract, as binding as a REST path.

## What is covered

- `401` and `403` from the security filter chains. A `401` keeps its `WWW-Authenticate` header
  (`Bearer` on the JWT chain, `ApiKey realm="external"` on the API-key chain).
- Request validation and request bodies that cannot be parsed.
- `ProblemException`, exceptions annotated with `@ResponseStatus`, and `ResponseStatusException`.
- Unhandled exceptions, which become `500 internal-error`.
- Errors the servlet container raises on its own, such as an unknown path.

SCIM endpoints (`/scim/v2/**`) are deliberately left alone: RFC 7644 defines its own error format.
See [SCIM](../modules/scim.md).

## Configuration

| Property | Default | Description |
| --- | --- | --- |
| `openelements.problem-details.enabled` | `true` | Render errors as problem details. `false` restores the behaviour from before 2.0 (see below). |
| `openelements.problem-details.type-base` | `https://open-elements.com/problems/spring-services/` | Base URI every `type` is resolved against, for the library's types and your own. |
| `openelements.problem-details.include-instance` | `true` | Include the `instance` member (the request path). |

`type-base` must be an absolute URI whose path ends with `/`. Anything else fails startup with a
message naming the property. An application that publishes its own problem documentation sets its
own base, and the library's types move under it.

The `instance` member never includes the query string, because query strings often carry personal
data.

`enabled=false` restores the earlier behaviour in full: the previous JSON `401`, an empty `403`,
Spring Boot's `BasicErrorController`, and the `{code, message}` body of the
[bot-protection module](../modules/altcha.md). The trace filter keeps running, so `traceId` stays in
the log context either way.

## Standard types

`StandardProblemType` has one constant per HTTP error status. The slugs are fixed literals (the
RFC 9110 names in kebab case, not Spring's constant names, which have changed between versions).
Four more constants describe a cause rather than a status:

| Slug | Status | When |
| --- | --- | --- |
| `validation-failed` | 400 | One or more request-body fields failed validation; carries `errors`. |
| `malformed-request` | 400 | The body could not be parsed at all. |
| `invalid-parameter` | 400 | A query, path or header parameter is missing or unusable. |
| `internal-error` | 500 | An unexpected failure. |

A status without a constant, such as `418` or a code outside the registry, yields `http-<code>`.

## Producing your own problem

Define your application's problem types, then throw a `ProblemException`:

```java
public enum CrmProblemType implements ProblemType {

    DUPLICATE_CONTACT("duplicate-contact", HttpStatus.CONFLICT, "Duplicate contact");

    private final String slug;
    private final HttpStatus status;
    private final String title;

    CrmProblemType(String slug, HttpStatus status, String title) {
        this.slug = slug;
        this.status = status;
        this.title = title;
    }

    @Override public String slug() { return slug; }
    @Override public HttpStatus status() { return status; }
    @Override public String title() { return title; }
}
```

```java
throw new ProblemException(
        CrmProblemType.DUPLICATE_CONTACT,
        "A contact with this e-mail address already exists",
        Map.of("existingContactId", existing.id()));
```

No handler is needed. The map becomes additional members of the problem; it must not use the
reserved names `type`, `title`, `status`, `detail`, `instance`, `traceId` or `errors`, nor contain
`null` keys or values. `ProblemException` is not
`final`, so a domain exception can extend it. For a one-off type without an enum, use
`ProblemType.of(slug, status, title)`.

!!! tip "Test your slugs"
    `ProblemType.of(...)` validates the slug, but an enum constant bypasses that check. Call
    `ProblemType.validate(type)` for every value in a unit test, because a typo in a slug is an
    error in a published contract:

    ```java
    @Test
    void problemTypesAreValid() {
        Arrays.stream(CrmProblemType.values()).forEach(ProblemType::validate);
    }
    ```

## Validation errors

Request-body failures become `errors` entries. Each `pointer` addresses the field in the request
the client sent, honouring `@JsonProperty` and `spring.jackson.property-naming-strategy`:

```json
{
  "type": "https://open-elements.com/problems/spring-services/validation-failed",
  "title": "Validation failed",
  "status": 400,
  "errors": [
    { "pointer": "/address/postal_code", "message": "must match \"[0-9]{5}\"" }
  ]
}
```

Query, path and header failures are described in `detail` instead and carry **no** `errors` entry,
because a JSON pointer addresses a location in a document and a parameter has none.

| Failures | Type | Members |
| --- | --- | --- |
| Body only | `validation-failed` | `errors[]` |
| Parameters only | `invalid-parameter` | `detail` |
| Both | `validation-failed` | `errors[]` and `detail` |

!!! warning "Rejected values"
    The library never echoes a rejected value, neither in `detail` nor in an `errors` entry. A Bean
    Validation message template that uses `${validatedValue}` *will* echo it, because the
    interpolated message is passed through as is.

## Overriding

An `@ExceptionHandler` in your application always wins. Inject `ProblemFactory` to build a
consistent body:

```java
@RestControllerAdvice
class SdkExceptionHandler {

    private final ProblemFactory problems;

    SdkExceptionHandler(ProblemFactory problems) {
        this.problems = problems;
    }

    @ExceptionHandler(SdkTimeoutException.class)
    ProblemDetail handle(SdkTimeoutException e, HttpServletRequest request) {
        return problems.create(StandardProblemType.SERVICE_UNAVAILABLE, "Upstream timed out", request);
    }
}
```

There are three override points, in increasing order of reach:

1. **An advice for an exception the library does not map.** Nothing to watch out for.
2. **An advice for a standard Spring MVC exception** such as `MethodArgumentNotValidException`.
   Give it an explicit `@Order`. The library's advice runs at `LOWEST_PRECEDENCE`, which is also the
   default for an advice without one, and on a tie the winner depends on bean registration order.
3. **Your own `ResponseEntityExceptionHandler` subclass.** The library's advice is then not
   registered at all. Unexpected exceptions still become `500 internal-error`.

Declaring your own `ProblemFactory` bean replaces the body everywhere, including the `401` and `403`
written by the security filter chains. A `TraceIdResolver` bean replaces where the trace ID comes
from.

## Trace ID

Every problem carries a `traceId`. The same value is in the SLF4J MDC under `traceId` for the
duration of the request. A valid incoming W3C `traceparent` header is honoured, so a caller that
already traces its request sees its own ID; otherwise one is generated. Add it to your log pattern:

```properties
logging.pattern.level=%5p [${spring.application.name:},%X{traceId:-}]
```

A `5xx` is logged at `ERROR` with its exception and the trace ID. The client only ever receives
`"An unexpected error occurred."`: no exception message, no class name, no stack trace. Ask users to
report the `traceId` and look it up in your logs.

## No HTML error pages

Error responses are `application/problem+json` regardless of the request's `Accept` header,
including for a browser asking for `text/html`. The library serves APIs; an application that needs
HTML error pages must provide its own `ErrorController`.
