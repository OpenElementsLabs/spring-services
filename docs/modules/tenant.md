# Multi-tenancy

`spring-services-tenant` keeps the data of several customers ("tenants") apart in one database. Every row
stores which tenant it belongs to, and the module's base classes read and write **only the rows of the
current tenant**. For your code, another tenant's row looks exactly like a row that doesn't exist.

It builds on the [data layer](../core/data-layer.md). Read that page first if you haven't used it yet.

!!! warning "A tenant is a single user by default"

    The tenant id is the token's `sub` claim, so out of the box every **user** is their own tenant. If your
    tenants are organizations with several users, read [Using another tenant id](#using-another-tenant-id)
    before you build on this module.

## Quick start

This example stores books per tenant.

### 1. Add the module

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-tenant</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module. There is nothing to turn on or configure.

### 2. Create the table

Add a `tenant_id` column to every table that holds tenant data:

```sql
CREATE TABLE books (
    id         UUID         PRIMARY KEY,
    tenant_id  VARCHAR(255) NOT NULL,
    title      VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL
);

CREATE INDEX books_tenant_id_idx ON books (tenant_id);
```

### 3. Write the entity and the repository

Extend `AbstractMultitenantEntity`, which adds the tenant id to the usual id and timestamps:

```java
@Entity
@Table(name = "books")
public class BookEntity extends AbstractMultitenantEntity {

    @Column(name = "title", nullable = false)
    private String title;

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
}
```

Extend `RepositoryWithTenantSupport`. It leaves out Spring Data's unfiltered `findAll` and `findById` on
purpose, so nobody can call them by accident:

```java
public interface BookRepository extends RepositoryWithTenantSupport<BookEntity, UUID> {

    Page<BookEntity> findAllByTenantId(String tenantId, Pageable pageable);
}
```

### 4. Write the service

Extend `AbstractMultitenantDbBackedDataService`. The structure is the same as for a normal data service:

```java
public record BookDto(UUID id, String title) implements WithId {}
```

```java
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
    protected BookRepository getRepository() { return repository; }

    @Override
    protected TenantService getTenantService() { return tenantService; }

    @Override
    protected BookEntity createNewEntity() { return new BookEntity(); }

    @Override
    protected BookEntity updateEntity(BookEntity entity, BookDto data) { // (1)!
        entity.setTitle(data.title());
        return entity;
    }

    @Override
    protected BookDto mapToData(BookEntity entity) { // (2)!
        return new BookDto(entity.getId(), entity.getTitle());
    }

    @Override
    public Page<BookDto> findAll(Pageable pageable) { // (3)!
        return repository.findAllByTenantId(getCurrentTenant(), pageable).map(this::mapToData);
    }
}
```

1. Don't set the tenant id here. The base class does it when a row is created.
1. Copy collections, for example with `Set.copyOf(...)`, for the same reason as in the
    [data layer](../core/data-layer.md#caveats).
1. The base class leaves this one to you. Always filter by `getCurrentTenant()`.

### 5. Use it

```java
BookDto created = books.save(new BookDto(null, "Effective Java")); // stored for the current tenant
List<BookDto> mine = books.getAll();                               // only the current tenant's books
Optional<BookDto> other = books.findById(someoneElsesBookId);      // empty
```

## How it works

### Where the tenant id comes from

`TenantService.getCurrentTenant()` asks [`AuthService`](../core/security.md#authservice) who is calling:

| Caller                                       | Tenant id                                         |
| -------------------------------------------- | ------------------------------------------------- |
| JWT request                                  | The `sub` claim                                   |
| Anonymous caller on an open path             | The text `anonymousUser`; see [Caveats](#caveats) |
| API-key request, scheduled job, startup code | None: `IllegalStateException`                     |

### What each operation does

| Operation                             | Behavior                                                  |
| ------------------------------------- | --------------------------------------------------------- |
| Create                                | Stores the current tenant id with the row                 |
| Read                                  | Returns only rows of the current tenant                   |
| Update or delete another tenant's row | `IllegalArgumentException`, the same as for an unknown id |

As a safety net, an entity without a tenant id can't be saved, whichever way you try.

Creating, updating and deleting publish the same [lifecycle events](../core/data-layer.md#lifecycle-events) as
other data services, so the audit log and webhooks work as usual.

### Using another tenant id

Override `getCurrentTenant()` in your data service. This example injects
[`AuthService`](../core/security.md#authservice) and reads the organization from a claim of the token:

```java
@Override
protected String getCurrentTenant() {
    String organization = authService.getPrincipalJwt().getClaimAsString("organization_id");
    if (organization == null || organization.isBlank()) {
        throw new IllegalStateException("The token has no organization_id");
    }
    return organization;
}
```

Always fail when the value is missing, never fall back to a default. Put the method in a base class of your
own if several services need it, so that all of them use the same rule.

## API reference

Package: `com.openelements.spring.base.tenant`

| Type                                           | Description                                                                          |
| ---------------------------------------------- | ------------------------------------------------------------------------------------ |
| `TenantService`                                | `getCurrentTenant()`: the tenant id; never `null` or blank                           |
| `AbstractMultitenantEntity`                    | Base class for entities. Adds `tenantId`, a required column.                         |
| `RepositoryWithTenantSupport<E, UUID>`         | `findAllByTenantId`, `findByIdAndTenantId`, `save`, `delete`                         |
| `AbstractMultitenantDbBackedDataService<E, D>` | Base class for data services                                                         |
| `@EnableTenant`                                | Registers `TenantService` by hand. Only needed if you turned off auto-configuration. |

### Methods to implement

The names differ slightly from the normal [data service](../core/data-layer.md#4-write-the-service):

| Method                                   | Normal data service                   |
| ---------------------------------------- | ------------------------------------- |
| `createNewEntity()`                      | `createDetachedEntity()`              |
| `updateEntity(E, D)`, returns the entity | `updateEntity(E, D)`, returns nothing |
| `mapToData(E)`                           | `toData(E)`                           |
| `getRepository()`                        | the same                              |
| `getTenantService()`                     |                                       |
| `findAll(Pageable)`                      | already implemented                   |

The [hooks](../core/data-layer.md#hooks) `preSave`, `postInsert`, `postUpdate`, `preDelete` and `postDelete` work
the same way.

## Caveats

**Only the base classes protect you**: Your own queries aren't filtered. Every JPQL or native query on a tenant
table needs `tenant_id` in its condition, and a repository that extends `JpaRepository` bypasses the protection
completely.

**Deleting by id publishes no event**: Unlike in the normal data service, `delete(UUID)` and `delete(String)` skip
the hooks and publish no `OnObjectDelete`, so the audit log and webhooks miss the deletion. Use `delete(dto)`:

```java
books.findById(id).ifPresent(books::delete);
```

**Anonymous callers share a tenant**: On a path that is open without a token, all callers belong to the tenant
`anonymousUser` and see each other's data. Use tenant services only behind authentication.

**No tenant in the background**: Scheduled jobs and startup code have no caller, so every call throws
`IllegalStateException`. There is no built-in way to act for a given tenant.

**The library's own data isn't separated**: Tags, settings, comments, users, API keys, webhooks and the audit log are
shared by all tenants. In particular, a [webhook](../core/webhooks.md) receives the changes of **every** tenant.
