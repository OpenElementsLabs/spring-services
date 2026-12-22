# Problem details

Problem details give every error response of your application the same shape. Instead of a mix of
Spring's default error JSON, empty bodies and HTML pages, each error is an
[RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem (`Content-Type: application/problem+json`)
with a stable, machine-readable `type` URI and a `traceId` that links the response to your logs. This
covers the library's own errors, Spring's errors and the errors you raise. The format follows chapter
11 of the GovStack API Design Guide, so an application can implement a GovStack building block
without writing an error layer of its own.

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

| Member        | Meaning                                                          |
| ------------- | ---------------------------------------------------------------- |
| `type`        | What went wrong, as a URI. **Clients branch on this.**           |
| `title`       | A short, human-readable summary of the type                      |
| `status`      | The HTTP status, repeated in the body                            |
| `detail`      | An explanation of this particular occurrence                     |
| `instance`    | The request path, without the query string                       |
| `traceId`     | The ID to look up in your logs                                   |
| anything else | Extra members your application adds, such as `existingContactId` |

## Quick start

### 1. Throw a standard problem

For common cases, throw a `ProblemException` with one of the library's standard types. No exception
handler is needed:

```java
@GetMapping("/api/books/{id}")
public BookDto get(@PathVariable UUID id) {
    return books.findById(id)
            .orElseThrow(() -> new ProblemException(StandardProblemType.NOT_FOUND, "No book " + id));
}
```

```json
{
  "type": "https://open-elements.com/problems/spring-services/not-found",
  "title": "Not Found",
  "status": 404,
  "detail": "No book 6f1c2a9e-4b7d-4e0a-9c3f-2d8b5a1e7f40",
  "instance": "/api/books/6f1c2a9e-4b7d-4e0a-9c3f-2d8b5a1e7f40",
  "traceId": "a3ce929d0e0e47364bf92f3577b34da6"
}
```

### 2. Define your own problem types

When clients need to tell one error apart from others with the same status, give it its own type.
Define your types as an enum that implements `ProblemType`:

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

Then throw it, optionally with extra members that help the client react:

```java
throw new ProblemException(
        CrmProblemType.DUPLICATE_CONTACT,
        "A contact with this e-mail address already exists",
        Map.of("existingContactId", existing.id()));
```

The `type` URI is the configured base plus the slug:
`https://open-elements.com/problems/spring-services/duplicate-contact`.

Add a unit test that checks your slugs. An enum isn't validated automatically, and a typo in a slug
is a mistake in a published contract:

```java
@Test
void problemTypesAreValid() {
    Arrays.stream(CrmProblemType.values()).forEach(ProblemType::validate);
}
```

### 3. Handle problems in the client

Compare the **full `type` URI**, never `title` (it's prose and may change) and not only `status` (one
status covers many causes):

```typescript
const response = await fetch("/api/contacts", { method: "POST", body, headers });
if (!response.ok) {
  const problem = await response.json();
  switch (problem.type) {
    case "https://open-elements.com/problems/spring-services/duplicate-contact":
      openExisting(problem.existingContactId);
      break;
    case "https://open-elements.com/problems/spring-services/validation-failed":
      showFieldErrors(problem.errors);
      break;
    default:
      showError(`Something went wrong (reference ${problem.traceId})`);
  }
}
```

Treat slugs like REST paths: once clients rely on one, don't rename it.

## How it works

### Which error becomes which problem

| Error                                                                 | Status            | `type` slug                                                      |
| --------------------------------------------------------------------- | ----------------- | ---------------------------------------------------------------- |
| No token, or an invalid one (default chain)                           | `401`             | `unauthorized`, with `WWW-Authenticate: Bearer`                  |
| No API key, or an unknown one (`/api/external/**`)                    | `401`             | `unauthorized`, with `WWW-Authenticate: ApiKey realm="external"` |
| Denied by the security chain, `@PreAuthorize` or user deactivation    | `403`             | `forbidden`                                                      |
| Request body fails Bean Validation                                    | `400`             | `validation-failed`, with `errors`                               |
| Query, path or header parameter missing or invalid                    | `400`             | `invalid-parameter`                                              |
| Request body can't be parsed                                          | `400`             | `malformed-request`                                              |
| `ProblemException`                                                    | its type's status | its type's slug                                                  |
| Exception annotated `@ResponseStatus`                                 | that status       | standard slug for the status; `reason` becomes `detail`          |
| `ResponseStatusException` and other Spring `ErrorResponse` exceptions | their status      | standard slug for the status; their detail is kept               |
| Unknown path and other errors raised by the servlet container         | that status       | standard slug, for example `not-found`                           |
| **Any other exception**                                               | `500`             | `internal-error`                                                 |

The last row includes exceptions such as `IllegalArgumentException` and `IllegalStateException`,
which the [data layer](data-layer.md#returning-404-from-a-rest-controller) throws for unknown ids. Map
those to a better status yourself.

### Standard types

`StandardProblemType` has one constant per HTTP error status, for example `NOT_FOUND` (`not-found`),
`CONFLICT` (`conflict`) and `SERVICE_UNAVAILABLE` (`service-unavailable`). The slugs are the RFC 9110
names in kebab case, written out as fixed text, so they don't change when Spring renames its own
`HttpStatus` constants (as it did between versions).

Four more constants describe a cause rather than a status:

| Constant            | Slug                | Status | When                                                     |
| ------------------- | ------------------- | ------ | -------------------------------------------------------- |
| `VALIDATION_FAILED` | `validation-failed` | `400`  | Request-body fields failed validation; carries `errors`  |
| `MALFORMED_REQUEST` | `malformed-request` | `400`  | The body couldn't be parsed at all                       |
| `INVALID_PARAMETER` | `invalid-parameter` | `400`  | A query, path or header parameter is missing or unusable |
| `INTERNAL_ERROR`    | `internal-error`    | `500`  | An unexpected failure                                    |

A status without a constant, such as `418` or a code outside the registry, gets the slug
`http-<code>`, for example `http-418`.

### Validation errors

When the request body fails validation, each failure becomes an entry in `errors`. Its `pointer`
addresses the field **as the client sent it**, respecting `@JsonProperty` and
`spring.jackson.property-naming-strategy`:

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

Query, path and header parameters have no location in a JSON document, so their failures are
described in `detail` instead and add no `errors` entry:

| What failed     | `type`              | Members               |
| --------------- | ------------------- | --------------------- |
| Body only       | `validation-failed` | `errors`              |
| Parameters only | `invalid-parameter` | `detail`              |
| Both            | `validation-failed` | `errors` and `detail` |

### Trace ID

Every problem carries a `traceId`. The same value is in the SLF4J MDC under `traceId` while the
request runs, so you can find all log lines of a failed request:

```properties
logging.pattern.level=%5p [${spring.application.name:},%X{traceId:-}]
```

If the request has a valid W3C `traceparent` header, its trace ID is used, so a caller that already
traces its requests sees its own ID. Otherwise a random one is generated.

### What the client never sees

A `500` is logged at `ERROR` with the full exception and the trace ID. The client only ever receives
the detail `"An unexpected error occurred."`: no exception message, no class name, no stack trace.
Ask users to report the `traceId` so you can find the exception in your logs.

The library also never repeats a rejected value from validation, in neither `detail` nor `errors`.

### No HTML error pages

Errors are `application/problem+json` whatever the request's `Accept` header says, even for a browser
asking for `text/html`. The library is made for APIs; if you need HTML error pages, provide your own
`ErrorController`.

## Customizing

### Handling an exception yourself

An `@ExceptionHandler` in your application always wins. Inject `ProblemFactory` so that your
response has the same shape, `traceId` included:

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

What to watch out for depends on which exception you handle:

| You handle                                                                 | What to know                                                                                                                                                                                                   |
| -------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| An exception the library doesn't map specially                             | Nothing; your handler simply wins.                                                                                                                                                                             |
| A standard Spring MVC exception, such as `MethodArgumentNotValidException` | Give your advice an explicit `@Order`. The library's advice runs at `LOWEST_PRECEDENCE`, which is also the default for an advice without `@Order`, and on a tie the winner depends on bean registration order. |
| Everything, with your own `ResponseEntityExceptionHandler` subclass        | The library's advice is not registered at all. Unexpected exceptions still become `500 internal-error`.                                                                                                        |

### Replacing parts

| Declare a bean of type                                   | Effect                                                                                                     |
| -------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| `ProblemFactory`                                         | Replaces how every problem body is built, including the `401` and `403` written by the security chains     |
| `TraceIdResolver` (`com.openelements.spring.base.trace`) | Replaces where the trace ID comes from, for example to use your tracing system's ID                        |
| `ErrorController`                                        | Replaces the library's handling of errors raised by the servlet container, for example to serve HTML pages |

### Using your own type URIs

If you publish documentation for your problem types, set `type-base` to its address. **All** types
then move under it, the library's included:

```properties
openelements.problem-details.type-base=https://api.example.com/problems/
```

`not-found` then becomes `https://api.example.com/problems/not-found`. Changing the base changes every
`type` URI, so treat it like a breaking API change for existing clients.

## Configuration

| Property                                        | Default                                               | Description                                                                                                                                                              |
| ----------------------------------------------- | ----------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `openelements.problem-details.enabled`          | `true`                                                | `false` turns problem details off; see below.                                                                                                                            |
| `openelements.problem-details.type-base`        | `https://open-elements.com/problems/spring-services/` | Base URI that every slug is appended to. Must be an absolute URI ending with `/`; anything else stops the application from starting, with a message naming the property. |
| `openelements.problem-details.include-instance` | `true`                                                | `false` leaves out the `instance` member.                                                                                                                                |

With `enabled=false` you get exactly the behavior from before 2.0: the previous JSON body for `401`,
an empty body for `403`, Spring Boot's `BasicErrorController`, and the `{code, message}` body of the
[ALTCHA module](../modules/altcha.md). The trace filter keeps running either way, so `traceId` stays
in your log lines.

## API reference

| Type                  | Description                                                                                                                                                                            |
| --------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ProblemException`    | Throw it to answer with a problem. Constructors: `(type)`, `(type, detail)`, `(type, detail, Map<String, ?> properties)`. Not `final`, so your own exceptions can extend it.           |
| `ProblemType`         | Interface with `slug()`, `status()` and `title()`. `ProblemType.of(slug, status, title)` creates a one-off type and validates it; `ProblemType.validate(type)` checks an existing one. |
| `StandardProblemType` | The library's types: one per HTTP error status, plus the four cause types above                                                                                                        |
| `ProblemFactory`      | Builds problem bodies: `create(type, detail, request)` and `create(exception, request)`                                                                                                |
| `TraceIdResolver`     | Decides the trace ID of a request: `String resolve(HttpServletRequest)`                                                                                                                |

A valid slug is lowercase kebab case: it starts with a letter and contains only letters, digits and
single hyphens (`duplicate-contact`, `quota-exceeded-2`). The status must be a `4xx` or `5xx`, and the
title must not be blank.

## Caveats

**Some member names are reserved**: `type`, `title`, `status`, `detail`, `instance`, `traceId` and `errors`
belong to the library. Using one of them as an extra member, or passing `null` as a value, makes the
`ProblemException` constructor itself throw, and the client gets a `500`.

**`detail` is public**: Whatever you pass to `ProblemException` reaches the client. The library hides the
messages of unexpected exceptions only.

**Type URIs are a contract**: Renaming a slug or changing `type-base` breaks clients that compare `type`.

**SCIM has its own format**: Errors from the [SCIM endpoints](../modules/scim.md#errors) follow the SCIM standard
instead.
