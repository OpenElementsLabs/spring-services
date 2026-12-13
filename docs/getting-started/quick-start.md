# Quick start

spring-services is a Spring Boot starter: adding the dependency is enough. This page walks through
what the library expects from your application and what it adds to it.

## 1. Add the dependency

Add `spring-services-all`, or `spring-services-core` plus the modules you need, as described in
[Installation](installation.md).

## 2. Keep your application class as it is

You don't need `@Import`, `@EntityScan` or `@EnableJpaRepositories`. The library registers its own
package to the ones Spring Boot scans, so your entities and repositories and the library's are found:

```java
@SpringBootApplication
public class MyApplication {

    public static void main(String[] args) {
        SpringApplication.run(MyApplication.class, args);
    }
}
```

!!! warning "Your own `@EntityScan` replaces the default"
    If your application declares `@EntityScan("com.example...")`, Spring Boot no longer scans the
    library's entities. Add the library's root package:
    `@EntityScan({"com.example...", "com.openelements.spring.base"})`.

## 3. Configure the database and identity provider

The library stores its data through Spring Data JPA in the database schema `oe_spring_services`,
sharing your application's `DataSource` and transaction manager. It ships **no runtime
migrations**: the tables are created and changed by your own Flyway or Liquibase migrations.
[Database](../core/database.md) explains how to set up the schema for a new application, and the
[upgrade guides](../releases/index.md) contain the SQL for each release that changes it.

Incoming requests are authenticated as an OAuth2 resource server. Point Spring Security at your
identity provider:

=== "application.properties"
    ```properties
    spring.datasource.url=jdbc:postgresql://localhost:5432/myapp
    spring.datasource.username=myapp
    spring.datasource.password=${DB_PASSWORD}

    spring.security.oauth2.resourceserver.jwt.issuer-uri=https://auth.example.org/application/o/myapp/
    ```

=== "application.yaml"
    ```yaml
    spring:
        datasource:
            url: jdbc:postgresql://localhost:5432/myapp 
            username: myapp
            password: ${DB_PASSWORD}
        security:
            oauth2:
                resourceserver:
                    jwt:
                        issuer-uri: https://auth.example.org/application/o/myapp/
    ```

!!! warning "All endpoints require authentication by default"
    Once the library is active, every request needs a valid JWT, including requests to your own
    controllers. The exceptions are:

    - `/api/health/**` and the Swagger UI / OpenAPI paths, which are public.
    - `/api/external/**`, which accepts API keys instead of JWTs and allows read-only
      requests (`GET`, `HEAD`, `OPTIONS`) only.


See [Security](../core/security.md) for the filter chains and how JWT roles are mapped.

## 4. Use the services

Inject what you need. For example, the current caller and their roles:

```java
@RestController
class ProfileController {

    private final AuthService authService;

    ProfileController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/api/me/roles")
    Set<String> roles() {
        return authService.getRoles();
    }
}
```

Errors thrown from your controllers are rendered as RFC 9457 problem details automatically. Throw a
`ProblemException` with your own problem type to produce a specific one; see
[Problem details](../core/problem-details.md).

## 5. Turn on optional modules

Modules that call external systems or change your security setup are off until you configure them.
Each module page lists its properties; the [configuration overview](configuration.md) has them all
in one place.

!!! warning "Secrets"
    Tokens, keys and passwords (`master-key`, `api-token`, `hmac-key`, the SCIM token, storage
    credentials) must come from environment variables or a secret manager, never from committed
    configuration files.

## Explicit wiring

If you prefer to opt out of auto-configuration, `@Import(FullSpringServiceConfig.class)` still
works. You can also import individual feature configurations, for example `SecurityConfig`,
`TagConfig`, `WebhookConfig`, `SettingsConfig` or `ApiKeyConfig`.
