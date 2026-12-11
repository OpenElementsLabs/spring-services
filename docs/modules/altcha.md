# Bot protection (ALTCHA)

`spring-services-altcha` protects endpoints that accept requests without authentication, such as
contact or sign-up forms, with [ALTCHA](https://altcha.org): a proof of work the browser solves
before submitting. It is self-hosted, needs no external service and sets no cookies. The module
serves signed challenges and verifies the solutions; each solution is accepted once.

## Installation

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-altcha</artifactId>
</dependency>
```

The version comes from the BOM, see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module. It brings in the ALTCHA Java library
(`org.altcha:altcha`, protocol v2 with PBKDF2/SHA-256), which matches the `altcha` 3.x browser
widget.

## Activation

The module is off by default, also when it is on the classpath. It activates only with
`openelements.altcha.enabled=true`. While disabled, none of its beans exist and no HMAC key is
needed.

When enabled:

- `openelements.altcha.hmac-key` must be set to at least 32 characters. Otherwise startup fails
  with `openelements.altcha.hmac-key must be set to a secret of at least 32 characters (or remove
  openelements.altcha.enabled=true)`.
- The beans `ReplayStore`, `AltchaVerifier` and `AltchaService` are registered. Each one backs off
  if you declare a bean of the same type.
- In a servlet web application, the challenge endpoint and an exception handler for failed checks
  are registered.
- If Spring Security is configured, a security filter chain for exactly the challenge path is
  registered ahead of the library's default JWT chain. It permits anonymous `GET` and denies every
  other method on that path.

## Configuration

| Property | Default | Description |
| --- | --- | --- |
| `openelements.altcha.enabled` | `false` | Activates the module. |
| `openelements.altcha.hmac-key` | none | Secret that signs the challenges, at least 32 characters. Required when enabled. |
| `openelements.altcha.expires` | `PT10M` | How long a challenge can be solved and submitted. |
| `openelements.altcha.cost` | `5000` | PBKDF2 iterations per attempt. |
| `openelements.altcha.key-prefix-length` | `2` | Length of the key prefix the browser has to find, in hex characters. |
| `openelements.altcha.challenge-path` | `/api/altcha/challenge` | Path of the challenge endpoint. |

The average work per challenge is `cost × 16^key-prefix-length` PBKDF2 iterations. Raising either
value makes automated submissions more expensive and slows the widget down for real visitors.

```properties
openelements.altcha.enabled=true
openelements.altcha.hmac-key=${ALTCHA_HMAC_KEY}
```

Generate the key randomly (for example `openssl rand -hex 32`) and keep it in an environment
variable or a secret manager. Changing it invalidates challenges that are still open.

## Usage

### 1. Frontend

The page loads the `altcha` 3.x widget itself (npm or a CDN); the module does not serve it. Place
the widget inside the form and point its challenge URL at the challenge path,
`/api/altcha/challenge` by default. The widget fetches a challenge, solves it in the browser and
puts the solution, a Base64 payload, into the form field `altcha`. Refer to the ALTCHA widget
documentation for the exact attribute names of your widget version.

The challenge endpoint returns the challenge as JSON with `Cache-Control: no-store`:

```http
GET /api/altcha/challenge HTTP/1.1
```

### 2. Verify the payload in your endpoint

Call `AltchaService.requireVerified(payload)` before processing the request. It returns normally
for a valid, unused solution and marks it as used. Otherwise it throws
`AltchaVerificationException`, which the module turns into a `400` response.

```java
import com.openelements.spring.base.services.altcha.AltchaService;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ContactController {

    private final AltchaService altchaService;
    private final ContactService contactService;

    public ContactController(AltchaService altchaService, ContactService contactService) {
        this.altchaService = altchaService;
        this.contactService = contactService;
    }

    @PostMapping("/api/public/contact")
    public ResponseEntity<Void> submit(
            @RequestParam(name = "altcha", required = false) @Nullable String altcha,
            @ModelAttribute ContactForm form) {
        altchaService.requireVerified(altcha);
        contactService.handle(form);
        return ResponseEntity.accepted().build();
    }
}
```

`requireVerified` accepts `null`, which results in `altcha-missing`. If your frontend sends JSON,
read the `altcha` value from the request body instead and pass it the same way.

### 3. Make your endpoint reachable without login

The module opens only the challenge path. Your form endpoint is covered by the library's default
JWT chain, which requires authentication (see [Security](../core/security.md)). Register a chain
for the public endpoint yourself, ordered before the default chain:

```java
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class PublicFormSecurityConfig {

    @Bean
    @Order(0)
    public SecurityFilterChain publicFormFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/api/public/contact")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/public/contact").permitAll()
                        .anyRequest().denyAll())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable());
        return http.build();
    }
}
```

### Checking without an exception

`AltchaVerifier.verify(payload)` returns a `VerificationResult` (`VERIFIED`, `MISSING`,
`INVALID`, `EXPIRED`, `REUSED`) instead of throwing. A `VERIFIED` result also marks the challenge
as used.

```java
AltchaVerifier.VerificationResult result = altchaVerifier.verify(payload);
if (!result.verified()) {
    // custom handling
}
```

## Error responses

A failed check is always `400 Bad Request`. The stable identifier is one of:

| Code | Cause |
| --- | --- |
| `altcha-missing` | No payload: the widget did not run or the field is missing. |
| `altcha-invalid` | Payload not parseable, wrong signature or wrong solution. |
| `altcha-expired` | The challenge is older than `openelements.altcha.expires`. |
| `altcha-reused` | The solution was already accepted once. |

The message for the visitor is localised from the request locale (`Accept-Language` with Spring's
default locale resolution). English and German are included; any other language gets English.

The body depends on whether [problem details](../core/problem-details.md) are enabled.

**Problem details enabled** (`openelements.problem-details.enabled`, the default): an RFC 9457
problem with `Content-Type: application/problem+json`. The code is the last segment of `type`,
the localised message is `detail`.

```http
HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{
  "type": "https://open-elements.com/problems/spring-services/altcha-missing",
  "title": "Bot check missing",
  "status": 400,
  "detail": "The check against automated requests is missing. Please wait until the box \"I'm not a robot\" is ticked and send the form again.",
  "instance": "/api/public/contact",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

The `type` prefix follows `openelements.problem-details.type-base`, and `instance` is omitted with
`openelements.problem-details.include-instance=false`. The titles are `Bot check missing`,
`Bot check invalid`, `Bot check expired` and `Bot check reused`, always in English.

**Problem details disabled** (`openelements.problem-details.enabled=false`): a plain JSON object.

```http
HTTP/1.1 400 Bad Request
Content-Type: application/json

{
  "code": "altcha-missing",
  "message": "The check against automated requests is missing. Please wait until the box \"I'm not a robot\" is ticked and send the form again."
}
```

Clients that need to work with both settings can branch on `code`, or on the last path segment of
`type`.

The exception handler applies to all controllers. To use a different error format, declare your
own bean of type `AltchaExceptionHandler`; the module's handler then backs off.

## Replay protection

Each accepted solution is remembered in a `ReplayStore` until its challenge expires, and a second
submission is rejected with `altcha-reused`.

The default `InMemoryReplayStore` keeps the entries on the heap. It is correct for a single
instance only: with several instances, a solution accepted by one instance is accepted again by
another. In that case, provide a shared store. `markUsed` must be atomic and return `true` only
for the first call per signature.

```java
import com.openelements.spring.base.services.altcha.ReplayStore;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class JdbcReplayStore implements ReplayStore {

    private final JdbcTemplate jdbcTemplate;

    public JdbcReplayStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean markUsed(String signature, Instant expiresAt) {
        jdbcTemplate.update("DELETE FROM altcha_used WHERE expires_at < now()");
        int inserted = jdbcTemplate.update(
                "INSERT INTO altcha_used (signature, expires_at) VALUES (?, ?) "
                        + "ON CONFLICT (signature) DO NOTHING",
                signature, Timestamp.from(expiresAt));
        return inserted == 1;
    }
}
```

This example targets PostgreSQL and needs a table `altcha_used (signature VARCHAR PRIMARY KEY,
expires_at TIMESTAMP WITH TIME ZONE NOT NULL)` created by your own migrations.

## Caveats

- The module verifies only what you pass to `requireVerified`. An endpoint that does not call it is
  not protected.
- The challenge filter chain is registered only when Spring Security is active. Without it, the
  challenge endpoint is reachable as any other controller.
- Proof of work makes mass submissions expensive; it does not stop a determined attacker who is
  willing to spend the computing time. Combine it with rate limiting where needed.
