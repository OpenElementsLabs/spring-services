# Multi-tenancy

`spring-services-tenant` adds row-level multi-tenancy: every tenant-scoped table has a `tenant_id`
column in a shared schema, and the provided base classes write and read only the rows of the
current tenant. There is no schema-per-tenant or database-per-tenant mode.

## Installation

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-tenant</artifactId>
</dependency>
```

The version comes from the BOM, see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module. It has no third-party dependency beyond
`spring-services-core`.

## Activation

The module activates as soon as it is on the classpath. There is no property and no condition: its
auto-configuration registers one `TenantService` bean.

`@EnableTenant` imports the same configuration explicitly. You only need it when you have excluded
the library's auto-configuration and wire features by hand:

```java
@SpringBootApplication
@EnableTenant
public class MyApplication {
    public static void main(String[] args) {
        SpringApplication.run(MyApplication.class, args);
    }
}
```

The module creates no tables. Isolation applies only to your own entities that use the
tenant-aware base classes below.

## Configuration

The module has no configuration properties.

## Where the tenant id comes from

`TenantService.getCurrentTenant()` returns the name of the authenticated principal, as resolved by
`AuthService.getPrincipal()` (see [Security](../core/security.md)):

| Authentication | Tenant id |
| --- | --- |
| JWT | The `sub` claim. |
| Principal that is a `String` or a Spring `AuthenticatedPrincipal` | Its name. |

The tenant id is therefore one per authenticated subject. To group several users into one tenant,
your identity provider has to issue the shared tenant identifier as `sub`.

`getCurrentTenant()` throws `IllegalStateException` when there is no authentication, when the
principal's name is `null` or blank, or when the principal type is not one of the above. There is
no default tenant and no way to switch tenants inside a request.

!!! warning "API-key and anonymous requests"
    API-key authentication places the API key entity as principal, which `AuthService.getPrincipal()`
    does not convert. Calling a tenant-aware service on an API-key request fails with
    `IllegalStateException`.

    On a `permitAll` path, Spring Security binds an anonymous authentication whose principal is the
    string `anonymousUser`. A tenant-aware service called there does not fail: it reads and writes
    the rows of a tenant named `anonymousUser`. Use tenant-aware services only on JWT-authenticated
    paths.

## Usage

A tenant-scoped feature consists of an entity, a repository and a data service. They mirror the
non-tenant abstractions described in [Data layer](../core/data-layer.md).

### Entity

Extend `AbstractMultitenantEntity`. It inherits the UUID id and `created_at` / `updated_at`
timestamps from `AbstractEntity` and adds a non-null `tenantId` column (`tenant_id` with Spring
Boot's default naming).

```java
import com.openelements.spring.base.tenant.AbstractMultitenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "books")
public class BookEntity extends AbstractMultitenantEntity {

    @Column(name = "title", nullable = false)
    private String title;

    public String getTitle() { return title; }

    public void setTitle(String title) { this.title = title; }
}
```

The library ships no migrations. Create the table with your own Flyway or Liquibase script:

```sql
CREATE TABLE books (
    id         UUID PRIMARY KEY,
    tenant_id  VARCHAR(255) NOT NULL,
    title      VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX books_tenant_id_idx ON books (tenant_id);
```

`AbstractMultitenantEntity` has a `@PrePersist` / `@PreUpdate` guard that throws
`IllegalStateException("Tenant ID must be set before persisting")` if `tenantId` is `null`. The
guard method is `final`, so subclasses cannot switch it off.

### Repository

Extend `RepositoryWithTenantSupport`. It deliberately does not extend `JpaRepository`: it exposes
only `findAllByTenantId`, `findByIdAndTenantId`, `save` and `delete`, so there is no unfiltered
`findById` or `findAll` to call by mistake. Add further queries only if they filter by tenant.

```java
import com.openelements.spring.base.tenant.RepositoryWithTenantSupport;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface BookRepository extends RepositoryWithTenantSupport<BookEntity, UUID> {

    Page<BookEntity> findAllByTenantId(String tenantId, Pageable pageable);
}
```

### Data service

Extend `AbstractMultitenantDbBackedDataService`. On insert it sets `tenantId` from
`TenantService`; reads, updates and deletes go through `findByIdAndTenantId` /
`findAllByTenantId`. A row of another tenant behaves exactly like a row that does not exist.

The base class does not implement `findAll(Pageable)` from `DbBackedDataService`; implement it
with a tenant-filtered query.

```java
import com.openelements.spring.base.data.WithId;
import java.util.UUID;

public record BookDto(UUID id, String title) implements WithId {}
```

```java
import com.openelements.spring.base.tenant.AbstractMultitenantDbBackedDataService;
import com.openelements.spring.base.tenant.RepositoryWithTenantSupport;
import com.openelements.spring.base.tenant.TenantService;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
public class BookDataService extends AbstractMultitenantDbBackedDataService<BookEntity, BookDto> {

    private final BookRepository repository;
    private final TenantService tenantService;

    public BookDataService(ApplicationEventPublisher eventPublisher, BookRepository repository,
            TenantService tenantService) {
        super(eventPublisher);
        this.repository = repository;
        this.tenantService = tenantService;
    }

    @Override
    protected RepositoryWithTenantSupport<BookEntity, UUID> getRepository() {
        return repository;
    }

    @Override
    protected TenantService getTenantService() {
        return tenantService;
    }

    @Override
    protected BookDto mapToData(BookEntity entity) {
        return new BookDto(entity.getId(), entity.getTitle());
    }

    @Override
    protected BookEntity updateEntity(BookEntity entity, BookDto data) {
        entity.setTitle(data.title());
        return entity;
    }

    @Override
    protected BookEntity createNewEntity() {
        return new BookEntity();
    }

    @Override
    public Page<BookDto> findAll(Pageable pageable) {
        return repository.findAllByTenantId(getCurrentTenant(), pageable).map(this::mapToData);
    }
}
```

Callers use it like any other data service:

```java
BookDto created = bookDataService.save(new BookDto(null, "Effective Java")); // tenant id assigned
List<BookDto> mine = bookDataService.getAll();                              // current tenant only
Optional<BookDto> other = bookDataService.findById(idOfAnotherTenantsBook);  // empty
```

`updateEntity` must not touch the id, the tenant id or the timestamps. `mapToData` must return a
snapshot that shares no mutable state with the entity, because it is also used to capture the
state before an update.

### Behaviour

- The service class is `@Transactional`.
- `save` with an id that does not exist for the current tenant throws `IllegalArgumentException`.
  So does `delete` for an unknown id or a DTO without id.
- Lifecycle events: insert publishes `OnObjectCreate`, an update publishes `OnObjectUpdate` with
  the previous and the new state (nothing if the DTOs are equal), and `delete(dto)` publishes
  `OnObjectDelete`. Hooks `preSave`, `preDelete`, `postInsert`, `postUpdate` and `postDelete` can
  be overridden.

## Caveats

- `delete(UUID)` and `delete(String)` remove the row but do not call `preDelete` and do not
  publish `OnObjectDelete`. Use `delete(dto)` when listeners (webhooks, audit log, search) must see
  the deletion.
- Isolation is enforced only by the base classes. Native queries, JPQL you write yourself, or a
  repository that extends `JpaRepository` bypass it.
- `TenantService` is registered without a `@ConditionalOnMissingBean` guard, so it cannot be
  replaced by declaring your own bean. To change how the tenant id is resolved for a single
  service, override `getCurrentTenant()` in that service.
- The library's own features (tags, settings, comments, webhooks, API keys, users) are not
  tenant-scoped.
