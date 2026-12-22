# Altcha (Bot protection)

`spring-services-altcha` protects public forms, such as contact or sign-up forms, from bots. It uses
[ALTCHA](https://altcha.org): before a form is sent, the visitor's browser solves a small calculation. A person hardly
notices; sending thousands of forms becomes expensive.

There are no puzzles, no cookies and no external service. Your application creates and checks the tasks itself.

## Quick start

This example protects a contact form.

### 1. Add the module and turn it on

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-altcha</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module.

Generate a secret key with `openssl rand -hex 32`:

=== "application.properties"

    ```properties
    openelements.altcha.enabled=true
    openelements.altcha.hmac-key=${ALTCHA_HMAC_KEY}
    ```

=== "application.yaml"

    ```yaml
    openelements:
      altcha:
         enabled: true
         hmac-key: ${ALTCHA_HMAC_KEY}
    ```

### 2. Add the widget to your form

Install version 3 of the [`altcha`](https://www.npmjs.com/package/altcha) npm package (`npm install altcha@3`), import it
with `import 'altcha';`, and put its element inside the form:

```html
<form action="/api/public/contact" method="post">
  <input name="email" type="email" required>
  <textarea name="message" required></textarea>
  <altcha-widget challenge="/api/altcha/challenge"></altcha-widget>
  <button>Send</button>
</form>
```

The widget fetches a task from your application, solves it, and adds the solution to the form as a field named `altcha`.

### 3. Check the solution

Call `requireVerified` **before** you do anything with the request:

```java
public record ContactRequest(@NotBlank @Email String email, @NotBlank String message) {}
```

```java
@RestController
public class ContactController {

    private final AltchaService altcha;
    private final ContactService contacts;

    public ContactController(AltchaService altcha, ContactService contacts) {
        this.altcha = altcha;
        this.contacts = contacts;
    }

    @PostMapping("/api/public/contact")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void submit(@RequestParam(name = "altcha", required = false) String solution, // (1)!
                       @Valid @ModelAttribute ContactRequest request) {
        altcha.requireVerified(solution); // (2)!
        contacts.handle(request);
    }
}
```

1. `required = false` lets the module answer a missing solution with its own, translated message. If your front end sends
    JSON, add an `altcha` field to the request body instead.
1. Throws if the solution is missing, wrong, expired or already used. The visitor gets a `400`; you don't need to catch
    anything.

### 4. Open the form's endpoint

The module opens only its own path. Your form endpoint still needs a JWT until you open it with a filter chain of your
own:

```java
@Bean
@Order(0)
SecurityFilterChain contactFormChain(HttpSecurity http) throws Exception {
    http.securityMatcher("/api/public/contact")
            .authorizeHttpRequests(auth -> auth
                    .requestMatchers(HttpMethod.POST, "/api/public/contact").permitAll()
                    .anyRequest().denyAll())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable());
    return http.build();
}
```

## How it works

1. The widget requests a **challenge** from `GET /api/altcha/challenge`. The module signs it with your key, so nobody can
    make up their own, and limits it to 10 minutes.
1. The browser tries numbers until it finds the solution, which takes thousands of calculations.
1. The form is sent with the solution. `requireVerified` checks the signature, the expiry time and the solution, which is
    quick.
1. The solution is remembered until it expires, so it can't be sent twice.

### When the check fails

The visitor gets a `400` with a message they can understand. It is in German or English, depending on the browser's
`Accept-Language` header; other languages get English:

```json
{
  "type": "https://open-elements.com/problems/spring-services/altcha-expired",
  "title": "Bot check expired",
  "status": 400,
  "detail": "The check against automated requests has expired. Please reload the page and send the form again.",
  "instance": "/api/public/contact",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

| `type` slug      | Cause                                      |
| ---------------- | ------------------------------------------ |
| `altcha-missing` | The form was sent without a solution       |
| `altcha-invalid` | The solution is wrong or was tampered with |
| `altcha-expired` | The challenge is too old                   |
| `altcha-reused`  | The solution was used before               |

If you turned [problem details](../core/problem-details.md) off, the body is `{"code": "altcha-expired", "message": "..."}`
instead.

### Several instances

Used solutions are remembered in memory, per instance. If you run more than one instance, a solution can be used once on
**each** of them. Provide a shared `ReplayStore` to prevent that, for example in PostgreSQL:

```sql
CREATE TABLE altcha_used (
    signature  VARCHAR(255) PRIMARY KEY,
    expires_at TIMESTAMPTZ  NOT NULL
);
```

```java
@Component
public class JdbcReplayStore implements ReplayStore {

    private final JdbcTemplate jdbc;

    public JdbcReplayStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean markUsed(String signature, Instant expiresAt) {
        jdbc.update("DELETE FROM altcha_used WHERE expires_at < now()");
        int inserted = jdbc.update(
                "INSERT INTO altcha_used (signature, expires_at) VALUES (?, ?) ON CONFLICT DO NOTHING",
                signature, Timestamp.from(expiresAt));
        return inserted == 1; // (1)!
    }
}
```

1. Must be `true` only for the first call with a signature, even if two arrive at the same moment. The primary key takes
    care of that.

All instances must use the same `hmac-key`.

### Adjusting the difficulty

On average, a browser needs `cost × 16^key-prefix-length` calculation steps, about 1.3 million with the defaults. Raising
`key-prefix-length` by one makes it **16 times** harder; raising `cost` changes it proportionally. Test changes on an old
phone, not on your laptop.

## Configuration

| Property                                | Default                         | Description                                                                                                                |
| --------------------------------------- | ------------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| `openelements.altcha.enabled`           | `false`                         | Turns the module on                                                                                                        |
| `openelements.altcha.hmac-key`          | none, **required** when enabled | Key that signs challenges, at least 32 characters *(secret)*. If it's missing or too short, the application doesn't start. |
| `openelements.altcha.expires`           | `PT10M`                         | How long a challenge is valid                                                                                              |
| `openelements.altcha.cost`              | `5000`                          | Calculation steps per attempt                                                                                              |
| `openelements.altcha.key-prefix-length` | `2`                             | How rare a solution is                                                                                                     |
| `openelements.altcha.challenge-path`    | `/api/altcha/challenge`         | Path of the challenge endpoint                                                                                             |

## API reference

Package: `com.openelements.spring.base.services.altcha`

| Type                          | Description                                                                                                                  |
| ----------------------------- | ---------------------------------------------------------------------------------------------------------------------------- |
| `AltchaService`               | `requireVerified(String)` checks a solution or throws. `createChallenge()` returns a new challenge as JSON.                  |
| `AltchaVerificationException` | Thrown by `requireVerified`. `code()` returns the slug, `result()` the reason.                                               |
| `AltchaVerifier`              | `verify(String)` returns a `VerificationResult` instead of throwing: `VERIFIED`, `MISSING`, `INVALID`, `EXPIRED` or `REUSED` |
| `ReplayStore`                 | Remembers used solutions. Declare your own bean to replace the default.                                                      |
| `AltchaExceptionHandler`      | Turns the exception into the `400`. Declare your own bean of this type for another format.                                   |

`GET /api/altcha/challenge` is open to everyone and is never cached. Other methods on this path are rejected.

## Caveats

**Only endpoints that call `requireVerified` are protected**: The module doesn't intercept requests by itself.

**A solution counts as used even if the form then fails**: If your code rejects the request after `requireVerified`, for
example because of a duplicate, sending the form again fails with `altcha-reused`. Validate the input first, as
`@Valid` does above, and let the widget fetch a new challenge after an error.

**It slows bots down, it doesn't stop them**: Someone willing to pay for the computing time gets through. Combine it with
rate limiting for sensitive forms.

**Changing the key invalidates open forms**: Visitors who loaded a form before the change have to reload it.
