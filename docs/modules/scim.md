# SCIM

`spring-services-scim` turns your application into a SCIM 2.0 service provider (RFC 7643 / RFC 7644)
for users. An identity provider can create, read, update, list and deactivate users in the
library's user table before those people ever log in. Groups are not provisioned; the module
answers group reads with an empty list so a users-only sync does not fail.

## Installation

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-scim</artifactId>
</dependency>
```

The version comes from the BOM, see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module. It has no third-party dependency beyond
`spring-services-core`.

## Activation

The module is inert until `openelements.scim.token` is set. Without the property, no SCIM bean,
controller or security filter chain is registered and `/scim/v2/**` is not served by this module.

When the token is set, the module registers:

- a dedicated security filter chain for `/scim/v2/**`, ordered ahead of the library's default JWT
  chain, that accepts only the static SCIM token;
- the discovery, `Users` and `Groups` endpoints described below;
- a startup runner that inserts a reserved, inactive "SCIM service principal" user row (fixed id
  `00000000-0000-0000-0000-0000000000cf`, `userName` `scim`) if it does not exist yet. Every write
  made over SCIM is recorded in the [audit log](../core/audit-log.md) with this user as the actor.

The module relies on the user table and audit log from `spring-services-core`, so the library's
schema must be in place (see [Data layer](../core/data-layer.md)).

## Configuration

| Property | Default | Description |
| --- | --- | --- |
| `openelements.scim.token` | none | Static bearer token the identity provider sends on every SCIM request. Setting it activates the module. |

The token is a shared secret. Provide it from an environment variable or a secret manager:

```properties
openelements.scim.token=${SCIM_TOKEN}
```

To rotate it, change the property and the token configured in the identity provider. The server
keeps no other state about the token.

## Connecting an identity provider

Configure a SCIM 2.0 provisioning target in your identity provider with:

| Setting | Value |
| --- | --- |
| Base URL | `https://<your-app-host>/scim/v2` |
| Authentication | Bearer token / OAuth bearer token |
| Token | The value of `openelements.scim.token` |
| Content type | `application/scim+json` |
| Provisioned objects | Users only |

Make sure any reverse proxy in front of the application forwards the `Authorization` header.

The module was built against the request dialect of Authentik's SCIM provider (it updates users
with `PUT`, not `PATCH`). No other identity provider is documented as tested. Providers that
require `PATCH` or group provisioning will not work with the current feature set.

## Endpoints

All endpoints live under `/scim/v2` and respond with `application/scim+json`. Request bodies for
`POST` and `PUT` must be sent as `application/scim+json`.

| Method and path | Result |
| --- | --- |
| `GET /scim/v2/ServiceProviderConfig` | Capabilities: `filter` supported (`maxResults` 200); `patch`, `bulk`, `sort`, `etag`, `changePassword` not supported; authentication scheme `oauthbearertoken`. |
| `GET /scim/v2/ResourceTypes` | The `User` resource type. |
| `GET /scim/v2/Schemas` | The core `User` schema with `userName`, `externalId`, `displayName`, `active`. |
| `POST /scim/v2/Users` | Creates a user. `201 Created` with a `Location` header. |
| `GET /scim/v2/Users/{id}` | Returns a user. `404` for unknown or soft-deleted users. |
| `GET /scim/v2/Users` | Lists users, optionally filtered and paged. |
| `PUT /scim/v2/Users/{id}` | Full replace of the user's mutable fields. |
| `DELETE /scim/v2/Users/{id}` | Soft delete. `204 No Content`. |
| `GET /scim/v2/Groups` | Always an empty `ListResponse`. |
| `POST`, `PUT`, `PATCH`, `DELETE` on `/scim/v2/Groups/**` | `501 Not Implemented`. |

`PATCH /scim/v2/Users/{id}` has no handler; `ServiceProviderConfig` advertises `patch` as
unsupported.

### Filtering and paging

`GET /scim/v2/Users` supports exactly two filter expressions:

```text
userName eq "alice"
externalId eq "a1b2c3"
```

Values are matched exactly. Any other filter returns `400` with `scimType` `invalidValue`.

Paging uses `startIndex` (1-based, default `1`, values below 1 are treated as 1) and `count`
(default `200`). Results are ordered by user id. The list never contains soft-deleted users, the
library's System user or the SCIM service principal.

```http
GET /scim/v2/Users?filter=userName%20eq%20%22alice%22 HTTP/1.1
Authorization: Bearer <token>
```

```json
{
  "schemas": ["urn:ietf:params:scim:api:messages:2.0:ListResponse"],
  "totalResults": 1,
  "startIndex": 1,
  "itemsPerPage": 1,
  "Resources": [
    {
      "schemas": ["urn:ietf:params:scim:schemas:core:2.0:User"],
      "id": "6f1c2e0a-2d4b-4c1e-9a43-3b7f0d1e5c21",
      "externalId": "a1b2c3",
      "userName": "alice",
      "name": { "formatted": "Alice Example" },
      "displayName": "Alice Example",
      "emails": [{ "value": "alice@example.com", "primary": true }],
      "active": true,
      "meta": { "resourceType": "User", "location": "/scim/v2/Users/6f1c2e0a-2d4b-4c1e-9a43-3b7f0d1e5c21" }
    }
  ]
}
```

### Creating a user

```http
POST /scim/v2/Users HTTP/1.1
Authorization: Bearer <token>
Content-Type: application/scim+json

{
  "schemas": ["urn:ietf:params:scim:schemas:core:2.0:User"],
  "externalId": "a1b2c3",
  "userName": "alice",
  "name": { "formatted": "Alice Example", "givenName": "Alice", "familyName": "Example" },
  "emails": [{ "value": "alice@example.com", "primary": true, "type": "work" }],
  "active": true
}
```

`userName` is required. If a user with the same `externalId` or `userName` already exists, the
request fails with `409 Conflict` and `scimType` `uniqueness`; existing rows are not adopted. The
existence check includes soft-deleted users.

## Mapping onto the user model

SCIM users are rows of the library's `UserEntity` (see [Users](../core/users.md)).

| SCIM attribute | `UserEntity` field | Notes |
| --- | --- | --- |
| `id` | `id` | Server-assigned UUID. |
| `externalId` | `externalId` | On `PUT`, only overwritten when the request carries a value. |
| `userName` | `userName` | Required. |
| `name.formatted`, else `displayName`, else `userName` | `name` | `givenName` and `familyName` are accepted but not stored. |
| `emails` | `email` | Only one address is stored: the entry with `primary: true`, otherwise the first entry. `type` is not stored. |
| `active` | `active` | Defaults to `true` when omitted. |

On output, `name.formatted` and `displayName` both carry the stored `name`, and `emails` contains
the stored address as the primary entry. Attributes the module does not model are ignored on input.

SCIM never reads or writes `sub`. A provisioned user has no `sub` until the person logs in with a
JWT for the first time; the login then correlates to the existing row by `externalId` or
`userName` instead of creating a new one. Setting `active` to `false` blocks the user on every
authentication path (see [Users](../core/users.md)).

## Soft delete

`DELETE /scim/v2/Users/{id}` does not remove the row. It sets `active = false`, `deleted = true`
and `deletedAt` to the current time, so foreign keys from your data (audit entries, comments,
ownership) stay valid. A soft-deleted user is absent from `GET` and list responses, and a second
`DELETE` returns `404`.

A `PUT` to a soft-deleted user's id still succeeds. With `active: true` it restores the user
(`deleted = false`, `deletedAt` cleared); with `active: false` the user stays deleted.

## Errors

Errors raised by the SCIM endpoints use the RFC 7644 error envelope, not the library's
[problem details](../core/problem-details.md) format. `status` is a string, as the RFC requires.

```json
{
  "schemas": ["urn:ietf:params:scim:api:messages:2.0:Error"],
  "status": "409",
  "scimType": "uniqueness",
  "detail": "A user with userName 'alice' already exists"
}
```

| Status | `scimType` | Cause |
| --- | --- | --- |
| `400` | `invalidValue` | Missing or blank `userName`, unsupported filter. |
| `401` | none | Missing or wrong token. Also sets `WWW-Authenticate: Bearer`. |
| `404` | none | Unknown or soft-deleted user. |
| `409` | `uniqueness` | `POST` with an existing `externalId` or `userName`. |
| `501` | none | Group writes. |

Only these cases are rendered by the module. Errors produced by Spring MVC itself before a SCIM
handler runs, such as an unsupported HTTP method, an unsupported content type or an unparseable
body, go through the application's normal error handling.

## Security

- The SCIM chain authenticates only the static token, compared in constant time. A JWT or API key
  is not accepted on `/scim/v2/**`, and the SCIM token is not accepted on any other path.
- The chain is stateless and has CSRF protection disabled, as is usual for token-authenticated
  APIs.
- Any holder of the token can create, change and deactivate every user. Treat it like an
  administrator credential and use a long random value.

## Caveats

- `PATCH` on users and all group writes are not supported.
- `PUT` does not check uniqueness before saving. A `PUT` that changes `userName` or `externalId`
  to a value another user already has is rejected by the database's unique constraint and does
  not produce a SCIM `409`.
- Listing without a filter loads all users from the database and pages in memory. `count` has no
  upper bound.
- `meta.location` is a relative path (`/scim/v2/Users/{id}`), not an absolute URL.
