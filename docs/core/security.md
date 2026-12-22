# Security

`spring-services-core` secures **every HTTP endpoint** of your application as soon as it's on the
classpath. Your regular API accepts OAuth2 access tokens (JWTs) from your identity provider, and
endpoints under `/api/external/**` accept read-only [API keys](api-keys.md). `AuthService` tells your
code who is calling and with which roles.

## Quick start

### 1. Point the library at your identity provider

The library validates JWTs with Spring Security's OAuth2 resource server, but it doesn't know your
identity provider. Tell Spring Boot where to find it, with the standard Spring Boot properties:

=== "application.properties"

    ```properties
    # Recommended: discovers the signing keys and checks the "iss" claim
    spring.security.oauth2.resourceserver.jwt.issuer-uri=https://idp.example.com/application/o/my-app/

    # Recommended (when the token contains an "aud" claim): also check that the token was issued for this API
    spring.security.oauth2.resourceserver.jwt.audiences=my-app
    ```

=== "application.yaml"

    ```yaml
    spring:
      security:
        oauth2:
          resourceserver:
            jwt:
              # Recommended: discovers the signing keys and checks the "iss" claim
              issuer-uri: https://idp.example.com/application/o/my-app/
              # Recommended (when the token contains an "aud" claim): also check that the token was issued for this API
              audiences: my-app
    ```

Instead of `issuer-uri` you can set `jwk-set-uri` to the identity provider's key endpoint, or declare
your own `JwtDecoder` bean. **Without one of these, the application doesn't start**, because the
library's security chain has no way to check tokens.

### 2. Protect endpoints with roles

Every endpoint already requires a valid token. To also require a role, use one of the library's
annotations or a plain `@PreAuthorize`:

```java
@RestController
@RequestMapping("/api/reports")
public class ReportController {
 
    @GetMapping
    @RequiresManagement // only callers whose token has the MANAGEMENT role
    public List<ReportDto> list() {
        return reportService.findAll();
    }
 
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('MANAGEMENT', 'BACKOFFICE')")
    public void delete(@PathVariable UUID id) {
        reportService.delete(id);
    }
}
```

Roles come from a top-level `roles` claim in the token, a list of strings:

```json
{
  "sub": "8f14e45f-ceea-467a-9575-5a1c3f2e7b90",
  "name": "Jane Doe",
  "roles": ["APP-USER", "MANAGEMENT"]
}
```

Configure your identity provider to add this claim. Some providers put roles elsewhere by default (for
example in `realm_access.roles`), and those are not picked up.

### 3. Find out who is calling

Inject `AuthService` to read the caller's identity and roles in your code:

```java
@Service
public class NoteService {
 
    private final AuthService authService;
 
    public NoteService(AuthService authService) {
        this.authService = authService;
    }
 
    public String currentAuthor() {
        return authService.getUserInformation()
                .map(UserInformation::userName)
                .orElseThrow(() -> new IllegalStateException("Notes need a signed-in user"));
    }
 
    public boolean canSeeFinance() {
        Set<String> roles = authService.getRoles();
        return roles.contains(Roles.ROLE_MANAGEMENT) || roles.contains(Roles.ROLE_BACKOFFICE);
    }
}
```

If you need the caller's database row, for example for a foreign key or to respect deactivation, use
`UserService` instead; see [Users](users.md).

## How it works

### Two separate filter chains

The library registers two Spring Security filter chains. Each accepts **exactly one** way of
authenticating, so an API key can never reach a JWT endpoint and a JWT is never accepted on an
external endpoint:

| Order | Chain              | Paths              | Accepts                            | Allowed methods          |
| ----- | ------------------ | ------------------ | ---------------------------------- | ------------------------ |
| 1     | External API chain | `/api/external/**` | `X-API-Key` header only            | `GET`, `HEAD`, `OPTIONS` |
| 2     | Default chain      | Everything else    | `Authorization: Bearer <jwt>` only | All                      |

On the external chain an `Authorization` header is ignored; on the default chain an `X-API-Key`
header is ignored. API keys are covered on their own page: [API keys](api-keys.md). The rest of this
page is about the default chain.

### What is open without a token

On the default chain, these paths can be called without a token:

| Path                                                                    | Why                                                                                                                                                                             |
| ----------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `/api/health/**`                                                        | Liveness and readiness probes                                                                                                                                                   |
| `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs`, `/v3/api-docs/**` | OpenAPI UI and specification                                                                                                                                                    |
| Error dispatches                                                        | So that an error raised by the servlet container keeps its status (a `429`, say) instead of turning into a `401`. Only while [problem details](problem-details.md) are enabled. |

**Every other path needs a valid JWT**, including static files and Actuator endpoints. See
[Caveats](#caveats) for how to open more paths.

### Chains added by optional modules

Some optional modules register their own chain with `@Order(0)`, so it runs before the core chains
for the paths it matches. Each one exists only while its feature is enabled:

| Module                                                | Paths                                                        | Accepts                                       |
| ----------------------------------------------------- | ------------------------------------------------------------ | --------------------------------------------- |
| [SCIM](../modules/scim.md)                            | `/scim/v2/**`                                                | SCIM bearer token                             |
| [MCP](../modules/mcp.md)                              | `/mcp`, `/mcp/**`                                            | API key                                       |
| [ALTCHA](../modules/altcha.md)                        | Challenge path, default `/api/altcha/challenge`              | Anonymous `GET`                               |
| [Slack](../modules/slack.md): incoming messages       | Events path, default `/slack/events`                         | Anonymous `POST`, verified by Slack signature |
| [Slack](../modules/slack.md): editing users' messages | Default `/slack/oauth/authorize` and `/slack/oauth/callback` | Anonymous `GET`                               |

### From token to roles

When a JWT is accepted, its claims become Spring Security authorities:

| Claim           | Becomes                                                                              | Example                                     |
| --------------- | ------------------------------------------------------------------------------------ | ------------------------------------------- |
| `roles`         | `ROLE_<value>` for each entry, used exactly as written: no case change, no filtering | `"roles": ["APP-ADMIN"]` → `ROLE_APP-ADMIN` |
| `scope` / `scp` | `SCOPE_<value>` for each entry (Spring Security's default)                           | `"scope": "read"` → `SCOPE_read`            |

That is why `hasRole('APP-ADMIN')` and the `@Requires*` annotations work without any further
configuration.

### Error responses

| Situation                                                    | Status | `WWW-Authenticate` header |
| ------------------------------------------------------------ | ------ | ------------------------- |
| Default chain: no token, or an invalid or expired token      | `401`  | `Bearer`                  |
| External chain: no API key, or an unknown one                | `401`  | `ApiKey realm="external"` |
| External chain: valid key, but a write method                | `403`  | none                      |
| `@PreAuthorize` or a `@Requires*` annotation denies the call | `403`  | none                      |
| Deactivated user (see [Users](users.md#deactivating-users))  | `403`  | none                      |

By default these responses are `application/problem+json` [problem details](problem-details.md). With
`openelements.problem-details.enabled=false`, a `401` has the body
`{"status": 401, "error": "Unauthorized", "message": "<reason>"}` and a `403` has an empty body.

Both chains are stateless: no HTTP session, no CSRF protection. `@EnableMethodSecurity` is active, so
`@PreAuthorize` and the `@Requires*` annotations work on any of your beans, not only controllers.

## Configuration

| Property                                                | Default | Description                                                                                                              |
| ------------------------------------------------------- | ------- | ------------------------------------------------------------------------------------------------------------------------ |
| `spring.security.oauth2.resourceserver.jwt.issuer-uri`  | none    | Your identity provider's issuer. Signing keys are discovered from it, and the token's `iss` claim is checked against it. |
| `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` | none    | Alternative to `issuer-uri`: the URL of the signing keys.                                                                |
| `spring.security.oauth2.resourceserver.jwt.audiences`   | none    | Accepted values for the token's `aud` claim. Recommended.                                                                |
| `openelements.problem-details.enabled`                  | `true`  | Answers `401` and `403` with problem details. `false` restores the older JSON `401` and empty `403`.                     |

The `spring.security.*` properties are standard Spring Boot properties. See the
[Spring Boot reference](https://docs.spring.io/spring-boot/reference/web/spring-security.html#web.security.oauth2.server)
for all options.

## API reference

### `AuthService`

`com.openelements.spring.base.security.AuthService` is a Spring bean that reads the current request's
security context. Methods that expect a certain kind of caller throw `IllegalStateException` when that
caller is missing. That signals a bug in your code, not a failed login: failed logins are already
rejected by the filter chain.

| Method                 | Returns                     | Behavior                                                                                                                                                                                       |
| ---------------------- | --------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `getUserInformation()` | `Optional<UserInformation>` | The JWT's user claims (see below). Empty for other callers, such as API keys or anonymous callers on open paths. Throws if there is no authentication at all, or if the JWT has no `sub`.      |
| `getRoles()`           | `Set<String>`               | Role names **without** the `ROLE_` prefix, so you can compare them with the `Roles` constants. Excludes `SCOPE_*` authorities. Immutable. Never throws; empty when there is no authentication. |
| `findAuthentication()` | `Optional<Authentication>`  | The current authentication, or empty. Never throws.                                                                                                                                            |
| `getAuthentication()`  | `Authentication`            | The current authentication. Throws if there is none.                                                                                                                                           |
| `getPrincipalObject()` | `Object`                    | The raw principal: a `Jwt` for token requests, an `ApiKeyEntity` for API-key requests, the string `"anonymousUser"` for anonymous callers on open paths. Throws if there is none.              |
| `getPrincipalJwt()`    | `Jwt`                       | The token itself, for reading claims the library doesn't map. Throws if the request wasn't authenticated with a JWT.                                                                           |
| `getPrincipal()`       | `AuthenticatedPrincipal`    | The principal with a `getName()`: the `sub` claim for a JWT, the string itself for a string principal. Throws for anything else, including API keys.                                           |

There is no `isAuthenticated()` method. To check whether the caller signed in with a JWT, check the
principal's type:

```java
boolean signedIn = authService.findAuthentication()
        .map(Authentication::getPrincipal)
        .filter(Jwt.class::isInstance)
        .isPresent();
```

Don't use `findAuthentication().isPresent()` for this: on open paths, anonymous callers have an
authentication too.

### `UserInformation`

The record returned by `getUserInformation()`:

| Component    | From claim                                     | Notes                                   |
| ------------ | ---------------------------------------------- | --------------------------------------- |
| `id`         | `sub`                                          | Never empty                             |
| `name`       | `name`                                         | May be `null`                           |
| `email`      | `email`                                        | May be `null`                           |
| `avatarUrl`  | `picture`                                      | `null` if the claim is missing or blank |
| `userName`   | `preferred_username`, else `email`, else `sub` | Never empty                             |
| `externalId` | `sub`                                          | Same value as `id`                      |

### `Roles`

`com.openelements.spring.base.security.roles.Roles` holds the predefined role names, all **without**
the `ROLE_` prefix:

| Constant           | Value        | Comes from                                           |
| ------------------ | ------------ | ---------------------------------------------------- |
| `ROLE_APP_ADMIN`   | `APP-ADMIN`  | Identity provider (`roles` claim)                    |
| `ROLE_APP_USER`    | `APP-USER`   | Identity provider                                    |
| `ROLE_IT_ADMIN`    | `IT-ADMIN`   | Identity provider                                    |
| `ROLE_EMPLOYEE`    | `EMPLOYEE`   | Identity provider                                    |
| `ROLE_EXTERNAL`    | `EXTERNAL`   | Identity provider                                    |
| `ROLE_BACKOFFICE`  | `BACKOFFICE` | Identity provider                                    |
| `ROLE_MANAGEMENT`  | `MANAGEMENT` | Identity provider                                    |
| `ROLE_API_KEY`     | `API_KEY`    | The API-key filter, for every API-key request        |
| `ROLE_ANONYMOUS`   | `ANONYMOUS`  | Spring Security, for anonymous callers on open paths |
| `AUTHORITY_PREFIX` | `ROLE_`      | The prefix Spring Security adds to role names        |

You aren't limited to these roles: any value in the `roles` claim works with `hasRole(...)`.

### Role annotations

One shortcut annotation per business role, in the same package. Use them on methods or on whole
classes:

| Annotation            | Same as                                  |
| --------------------- | ---------------------------------------- |
| `@RequiresAppAdmin`   | `@PreAuthorize("hasRole('APP-ADMIN')")`  |
| `@RequiresAppUser`    | `@PreAuthorize("hasRole('APP-USER')")`   |
| `@RequiresItAdmin`    | `@PreAuthorize("hasRole('IT-ADMIN')")`   |
| `@RequiresEmployee`   | `@PreAuthorize("hasRole('EMPLOYEE')")`   |
| `@RequiresExternal`   | `@PreAuthorize("hasRole('EXTERNAL')")`   |
| `@RequiresBackoffice` | `@PreAuthorize("hasRole('BACKOFFICE')")` |
| `@RequiresManagement` | `@PreAuthorize("hasRole('MANAGEMENT')")` |

## Caveats

**Every path you don't open needs a JWT**: The default chain catches everything that no earlier chain matched, including static files,
`/favicon.ico` and Actuator endpoints. To open more paths, add your own chain with a
`securityMatcher` and an `@Order` lower than `1`. Make sure its paths don't overlap with the
module chains listed above:

```java
@Bean
@Order(0)
SecurityFilterChain publicContentChain(HttpSecurity http) throws Exception {
    http.securityMatcher("/public/**", "/favicon.ico")
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
            .csrf(csrf -> csrf.disable());
    return http.build();
}
```

**The core chains can't be replaced one by one**: Both chains are always registered; declaring a bean with the same purpose doesn't make them back off. To treat some paths differently, add an earlier chain as shown above.

**The audience isn't checked unless you configure it** :With only `issuer-uri`, any valid token from your identity provider is accepted, including tokens issued for a different application. Set
`spring.security.oauth2.resourceserver.jwt.audiences` so that only tokens meant for this API
get through.

**Browser apps on another origin need CORS.**: The library's chains don't configure CORS. A browser sends a preflight `OPTIONS` request without a token, and the default chain rejects it with `401`. If a front end on another origin
calls your API, declare a `CorsConfigurationSource` bean and check the preflight with your front
end.

**A role name doesn't prove how someone signed in**: The `roles` claim is mapped without filtering. A JWT whose `roles` contains `API_KEY` or `ANONYMOUS` produces exactly the same authority as the API-key filter or anonymous access. Use
roles to decide *what* a caller may do, never *how* they authenticated. To tell the two apart,
check the type of `getPrincipalObject()`.

**No sessions, no CSRF** : The chains are made for API clients that send a token with every request. Don't serve
cookie-based browser logins or HTML forms through them.
