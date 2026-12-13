# Security

`spring-services-core` secures every HTTP endpoint of your application by default. It configures
Spring Security with two isolated filter chains: OAuth2/JWT bearer tokens for your regular API, and
read-only API keys for `/api/external/**`. `AuthService` gives your code typed access to the
current caller.

## How it works

The library contributes two `SecurityFilterChain` beans. Each chain accepts exactly one
authentication mechanism, so an API key can never reach a JWT endpoint and a JWT can never
authenticate against an external endpoint.

| Order | Chain | Paths | Authentication | Allowed methods |
| --- | --- | --- | --- | --- |
| 1 | External API chain | `/api/external/**` | `X-API-Key` header only | `GET`, `HEAD`, `OPTIONS` |
| 2 | Default chain | Everything else | `Authorization: Bearer <jwt>` only | All |

On the default chain the following paths are open without authentication:

- `/api/health/**` (liveness and readiness probes)
- `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs`, `/v3/api-docs/**` (OpenAPI UI)
- error dispatches (`DispatcherType.ERROR`), so that an error rendered by the servlet container
  keeps its status instead of turning into a `401`; only active while problem details are enabled

Every other request on the default chain must carry a valid JWT. On the external chain an
`Authorization` header is ignored, and on the default chain an `X-API-Key` header is ignored.

Both chains are stateless REST chains: CSRF protection is disabled. `@EnableMethodSecurity` is
active, so `@PreAuthorize` and the `@Requires*` annotations below work on your beans.

Some optional modules register their own chain with `@Order(0)`, which takes precedence over the
core chains for the paths it matches:

| Module | Paths |
| --- | --- |
| [SCIM](../modules/scim.md) | `/scim/v2/**` |
| [MCP](../modules/mcp.md) | the MCP endpoint |
| [Altcha](../modules/altcha.md) | the challenge path (default `/api/altcha/challenge`) |


API-key authentication is described in [API keys](api-keys.md). The rest of this page covers the JWT
chain and the helpers around it.

## Configuration

### JWT resource server

The default chain uses Spring Security's OAuth2 resource server. The library does not ship issuer or
key settings; your application must tell Spring Boot how to validate tokens, using the standard
Spring Boot properties:

=== "application.properties"
    ```properties
    # Either: discover keys and validate the "iss" claim via OpenID Connect discovery
    spring.security.oauth2.resourceserver.jwt.issuer-uri=https://idp.example.com/application/o/my-app/

    # Or: point directly at the JWK set
    spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://idp.example.com/application/o/my-app/jwks/
    ```
=== "application.yaml"
    ```yaml
    # Either: discover keys and validate the "iss" claim via OpenID Connect discovery
    spring:
      security:
        oauth2:
          resourceserver:
            jwt:
              issuer-uri: https://idp.example.com/application/o/my-app/
              # Or: point directly at the JWK set
              jwk-set-uri: https://idp.example.com/application/o/my-app/jwks/
    ```

Alternatively, declare your own `JwtDecoder` bean. Without one of these, the application context
fails to start because the default chain has no way to decode tokens.

### Library properties

| Property | Default | Description |
| --- | --- | --- |
| `openelements.problem-details.enabled` | `true` | Returns `401` and `403` responses as RFC 9457 problem details. When `false`, a `401` has a plain JSON body and a `403` has an empty body. |

## Roles

The library maps JWT claims to Spring Security authorities:

- Each value of the standard `scope` / `scp` claim becomes a `SCOPE_<value>` authority (Spring
  Security default).
- Each value of the `roles` claim becomes a `ROLE_<value>` authority. The value is used verbatim:
  no case conversion, no filtering.

A token with `"roles": ["APP-ADMIN", "EMPLOYEE"]` therefore yields `ROLE_APP-ADMIN` and
`ROLE_EMPLOYEE`, and `hasRole('APP-ADMIN')` works without further configuration. Your identity
provider has to put the roles into a top-level claim named `roles` as a list of strings.

### `Roles` constants

`com.openelements.spring.base.security.roles.Roles` holds the predefined role names, all without the
`ROLE_` prefix:

| Constant | Value | Issued by |
| --- | --- | --- |
| `ROLE_APP_ADMIN` | `APP-ADMIN` | identity provider (`roles` claim) |
| `ROLE_APP_USER` | `APP-USER` | identity provider |
| `ROLE_IT_ADMIN` | `IT-ADMIN` | identity provider |
| `ROLE_EMPLOYEE` | `EMPLOYEE` | identity provider |
| `ROLE_EXTERNAL` | `EXTERNAL` | identity provider |
| `ROLE_BACKOFFICE` | `BACKOFFICE` | identity provider |
| `ROLE_MANAGEMENT` | `MANAGEMENT` | identity provider |
| `ROLE_API_KEY` | `API_KEY` | API-key filter, for every API-key request |
| `ROLE_ANONYMOUS` | `ANONYMOUS` | Spring Security, for unauthenticated callers on open paths |
| `AUTHORITY_PREFIX` | `ROLE_` | the prefix Spring Security prepends to a role name |

### Role annotations

For each business role there is a shortcut annotation in the same package, usable on methods and
types:

| Annotation | Equivalent to |
| --- | --- |
| `@RequiresAppAdmin` | `@PreAuthorize("hasRole('APP-ADMIN')")` |
| `@RequiresAppUser` | `@PreAuthorize("hasRole('APP-USER')")` |
| `@RequiresItAdmin` | `@PreAuthorize("hasRole('IT-ADMIN')")` |
| `@RequiresEmployee` | `@PreAuthorize("hasRole('EMPLOYEE')")` |
| `@RequiresExternal` | `@PreAuthorize("hasRole('EXTERNAL')")` |
| `@RequiresBackoffice` | `@PreAuthorize("hasRole('BACKOFFICE')")` |
| `@RequiresManagement` | `@PreAuthorize("hasRole('MANAGEMENT')")` |

```java
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    @GetMapping
    @RequiresManagement
    public List<ReportDto> list() {
        // only callers whose JWT "roles" claim contains MANAGEMENT get here
    }
}
```

!!! warning "Role names are not proof of the authentication mechanism"
    The `roles` claim is mapped unfiltered. A JWT whose `roles` claim contains `API_KEY` or
    `ANONYMOUS` produces exactly the same authority as the API-key filter or the anonymous filter.
    Use the role to decide *what* a caller may do, never to infer *how* the caller authenticated.
    To tell the mechanisms apart, inspect the type of the principal (see `getPrincipalObject()`).

## Usage: `AuthService`

`com.openelements.spring.base.security.AuthService` is a Spring bean that wraps the current
`SecurityContext`. Call it from request threads. Except where noted, the methods throw
`IllegalStateException` when the expected authentication state is missing, because that indicates a
programming error rather than a failed login (failed logins are rejected earlier by the filter
chain).

| Method | Returns | Behaviour |
| --- | --- | --- |
| `getAuthentication()` | `Authentication` | The current authentication. Throws if there is none. |
| `findAuthentication()` | `Optional<Authentication>` | The current authentication, or empty. Never throws. Use from code that may run without an authenticated caller. |
| `getRoles()` | `Set<String>` | Role names without the `ROLE_` prefix, directly comparable with the `Roles` constants. `SCOPE_*` authorities are excluded. Never throws; returns an empty set when there is no authentication. The set is immutable. |
| `getPrincipalObject()` | `Object` | The raw principal: a `Jwt` for bearer requests, an `ApiKeyEntity` for API-key requests, a `String` for other tokens (for example `"anonymousUser"`). Throws if there is no principal. |
| `getPrincipalJwt()` | `Jwt` | The JWT principal. Throws if the request was not authenticated with a JWT. |
| `getPrincipal()` | `AuthenticatedPrincipal` | The principal adapted to `AuthenticatedPrincipal`. For a JWT, `getName()` returns the `sub` claim; for a `String` principal, the string itself. Throws for any other principal type, including an `ApiKeyEntity`. |
| `getUserInformation()` | `Optional<UserInformation>` | Typed view of the JWT claims (see below). Empty for non-JWT principals such as API keys. Throws if there is no authentication at all, or if the JWT has no `sub` claim. |

`AuthService` does not offer methods such as `isAuthenticated()` or `getAuthenticationType()`. Use
`findAuthentication()` and check the principal type instead:

```java
boolean isJwtCaller = authService.findAuthentication()
    .map(Authentication::getPrincipal)
    .filter(Jwt.class::isInstance)
    .isPresent();
```

### `UserInformation`

`getUserInformation()` returns a `UserInformation` record built from the JWT:

| Component | Source | Notes |
| --- | --- | --- |
| `id` | `sub` claim | Never null or blank. |
| `name` | `name` claim | May be null. |
| `email` | `email` claim | May be null. |
| `avatarUrl` | `picture` claim | Null if the claim is absent or blank. |
| `userName` | `preferred_username`, falling back to `email`, then `sub` | Never null or blank. |
| `externalId` | `sub` claim | Same value as `id`. |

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
            .orElseThrow(() -> new IllegalStateException("Notes require a logged-in user"));
    }

    public boolean canSeeFinance() {
        Set<String> roles = authService.getRoles();
        return roles.contains(Roles.ROLE_MANAGEMENT) || roles.contains(Roles.ROLE_BACKOFFICE);
    }
}
```

If you need the user's local database row (for foreign keys, deactivation checks), use
`UserService` instead; see [Users](users.md).

## Error responses

| Situation | Status | `WWW-Authenticate` |
| --- | --- | --- |
| Default chain, missing or invalid JWT | `401` | `Bearer` |
| External chain, missing or unknown API key | `401` | `ApiKey realm="external"` |
| External chain, valid key but non-read method | `403` | none |
| `@PreAuthorize` / `@Requires*` denies the call | `403` | none |
| Deactivated user (see [Users](users.md#deactivation)) | `403` | none |

With `openelements.problem-details.enabled=true` (the default) these responses are
`application/problem+json` problem details; see [Problem details](problem-details.md). With the
property set to `false`, a `401` has the body
`{"status": 401, "error": "Unauthorized", "message": "<reason>"}` and a `403` has an empty body.

## Caveats

- **You cannot replace the core chains piecemeal.** Both chains are plain `@Bean` methods without
  `@ConditionalOnMissingBean`. To protect additional paths differently, register your own
  `SecurityFilterChain` with a `securityMatcher` and an `@Order` lower than `1`.
- **No sessions, no CSRF.** The chains are meant for token-based API clients. Do not serve
  cookie-authenticated browser forms through them.
- **The default chain catches everything.** Any path not matched by an earlier chain requires a
  JWT, including static resources. Open additional public paths with your own, earlier-ordered
  chain.
