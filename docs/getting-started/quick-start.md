# Quick start

`spring-services` is a Spring Boot starter: adding the dependency is enough. This page walks through
what the library expects from your application and what it adds to it.

## 1. Add the dependency

Add `spring-services-all`, or `spring-services-core` plus the modules you need, as described in
[Installation](installation.md).

## 2. Keep your application class as it is

You don't need `@Import`, `@EntityScan` or `@EnableJpaRepositories`. The library adds its own
package to the ones Spring Boot scans, so both your entities and repositories and the library's are found:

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

### Create the tables

The library stores its data in your application's database, in its own schema `oe_spring_services`. Without
its tables, the application doesn't start. How you create them depends on the environment:

| Environment                                   | How the tables are created          |
| --------------------------------------------- | ----------------------------------- |
| Local development and tests                   | Hibernate creates them for you      |
| Production, and any database you want to keep | Your Flyway or Liquibase migrations |

**For development**, let Hibernate create the schema and the tables:

=== "application.properties"

    ```properties
    spring.jpa.hibernate.ddl-auto=update
    spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true
    ```

=== "application.yaml"

    ```yaml
    spring:
      jpa:
        hibernate:
          ddl-auto: update
        properties:
          hibernate.hbm2ddl.create_namespaces: true
    ```

The second property is needed because Hibernate creates tables, but not schemas, by default. With
`create-drop` instead of `update`, the tables are deleted again when the application stops, which suits
tests.

**For production**, copy the [SQL script](../core/database.md#sql-for-a-new-database) into your first
migration, and let Hibernate only check the tables:

=== "application.properties"

    ```properties
    spring.jpa.hibernate.ddl-auto=validate
    ```

=== "application.yaml"

    ```yaml
    spring:
      jpa:
        hibernate:
          ddl-auto: validate
    ```

!!! warning "Don't use `update` or `create-drop` in production"

    `create-drop` deletes your data. `update` doesn't remove or rename anything and can't move existing data,
    so it can't replace the migrations in the [upgrade guides](../releases/index.md).

### Connect the database and the identity provider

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

    Some optional modules add paths of their own; see
    [Security](../core/security.md#chains-added-by-optional-modules).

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

Most modules that call external systems or open new paths are off until you configure them.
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
