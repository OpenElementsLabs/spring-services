# SCIM

`spring-services-scim` lets your identity provider manage the [users](../core/users.md) of your
application. Without it, a user appears when they first log in and is never removed. With it, your
identity provider creates users **in advance**, keeps them up to date, and **locks them out** when they
leave.

SCIM 2.0 is the standard protocol for this ([RFC 7644](https://www.rfc-editor.org/rfc/rfc7644)). The
module adds the server side; the identity provider is the client.

## Quick start

### 1. Add the module and set a token

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-scim</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module.

Generate a long random token, for example with `openssl rand -hex 32`. Setting it turns the module on:

=== "application.properties"

    ```properties
    openelements.scim.token=${SCIM_TOKEN}
    ```

=== "application.yaml"

    ```yaml
    openelements:
      scim:
        token: ${SCIM_TOKEN}
    ```

The module uses the `users` table with the columns `deleted` and `deleted_at`. If your database is
older than version 1.4, apply the [1.4 migration](../releases/upgrade-to-1.4.md) first.

### 2. Configure your identity provider

Add a SCIM 2.0 provider or provisioning target with these values:

| Setting           | Value                                                |
| ----------------- | ---------------------------------------------------- |
| Base URL          | `https://<your-host>/scim/v2`                        |
| Authentication    | Bearer token: the value of `openelements.scim.token` |
| What to provision | Users only, no groups                                |

### 3. Check that it works

```bash
curl -H "Authorization: Bearer $SCIM_TOKEN" https://app.example.com/scim/v2/Users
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
      "userName": "jane",
      "name": { "formatted": "Jane Doe" },
      "displayName": "Jane Doe",
      "emails": [{ "value": "jane@example.com", "primary": true }],
      "active": true,
      "meta": {
        "resourceType": "User",
        "location": "/scim/v2/Users/6f1c2e0a-2d4b-4c1e-9a43-3b7f0d1e5c21"
      }
    }
  ]
}
```

A `401` means the token doesn't match. Now start a sync in your identity provider and call the endpoint
again to see its users.

## How it works

### From SCIM user to local user

SCIM users are normal rows in the library's `users` table:

| SCIM attribute                                        | Local field  | Notes                                            |
| ----------------------------------------------------- | ------------ | ------------------------------------------------ |
| `userName`                                            | `userName`   | Required                                         |
| `externalId`                                          | `externalId` |                                                  |
| `name.formatted`, else `displayName`, else `userName` | `name`       | `givenName` and `familyName` are ignored         |
| `emails`                                              | `email`      | Only one: the primary address, or else the first |
| `active`                                              | `active`     | `true` if missing                                |

Other attributes are ignored.

### First login

A user created by SCIM has no `sub` yet. When they log in for the first time, the library finds their row
by `externalId` or `userName` and links it, instead of creating a second one. For that to work, at least
one of these must match between SCIM and the token:

- the SCIM `externalId` and the token's `sub`, or
- the SCIM `userName` and the token's `preferred_username`.

See [Users](../core/users.md#first-login-finding-or-creating-the-row) for the full lookup.

### Deactivating and deleting

| The identity provider                                     | The library                                                                             |
| --------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| Sets `active` to `false`                                  | Locks the user out. The user stays visible in SCIM.                                     |
| Deletes the user                                          | Locks the user out and marks the row as deleted. The user is no longer visible in SCIM. |
| Sends a `PUT` with `active: true` for a deleted user's id | Restores the user                                                                       |

A row is never really removed, so comments, audit entries and your own data keep their author. What
"locked out" covers is described in [Deactivating users](../core/users.md#deactivating-users).

### Audit log

Every change made through SCIM is recorded in the [audit log](../core/audit-log.md) with the type
`ScimUser`. The acting user is a reserved, inactive user named "SCIM Provisioning"
(`00000000-0000-0000-0000-0000000000cf`), which the module creates at startup.

### Security

`/scim/v2/**` has its own filter chain that accepts only the SCIM token. JWTs and API keys don't work
there, and the SCIM token doesn't work anywhere else.

## Configuration

| Property                  | Default | Description                                                                        |
| ------------------------- | ------- | ---------------------------------------------------------------------------------- |
| `openelements.scim.token` | none    | The token your identity provider sends *(secret)*. Setting it turns the module on. |

To change the token, update it here and in the identity provider at the same time.

## API reference

All requests need `Authorization: Bearer <token>`. `POST` and `PUT` bodies must be sent as
`application/scim+json`.

### Users

| Request                      | Result                               |
| ---------------------------- | ------------------------------------ |
| `GET /scim/v2/Users`         | A list of users, optionally filtered |
| `GET /scim/v2/Users/{id}`    | One user                             |
| `POST /scim/v2/Users`        | Creates a user: `201`                |
| `PUT /scim/v2/Users/{id}`    | Replaces a user's data: `200`        |
| `DELETE /scim/v2/Users/{id}` | Marks a user as deleted: `204`       |

The list supports `startIndex` (from `1`), `count` (default `200`) and exactly two filters:

```text
filter=userName eq "jane"
filter=externalId eq "a1b2c3"
```

### Other endpoints

| Request                                              | Result                                                                      |
| ---------------------------------------------------- | --------------------------------------------------------------------------- |
| `GET /scim/v2/ServiceProviderConfig`                 | What this server supports                                                   |
| `GET /scim/v2/ResourceTypes`, `GET /scim/v2/Schemas` | Description of the `User` resource                                          |
| `GET /scim/v2/Groups`                                | Always an empty list, so that a sync that also asks for groups doesn't fail |
| Creating, changing or deleting groups                | `501`                                                                       |

### Errors

Errors use the SCIM format, not [problem details](../core/problem-details.md):

```json
{
  "schemas": ["urn:ietf:params:scim:api:messages:2.0:Error"],
  "status": "409",
  "scimType": "uniqueness",
  "detail": "A user with userName 'jane' already exists"
}
```

| Status | `scimType`     | Cause                                                                                      |
| ------ | -------------- | ------------------------------------------------------------------------------------------ |
| `400`  | `invalidValue` | `userName` is missing, or the filter isn't supported                                       |
| `401`  |                | The token is missing or wrong                                                              |
| `404`  |                | The user is unknown or deleted                                                             |
| `409`  | `uniqueness`   | `POST` with a `userName` or `externalId` that already exists, even if that user is deleted |
| `501`  |                | A change to groups                                                                         |

Other failures, such as invalid JSON or an unsupported method, are answered as problem details.

## Caveats

**Groups and `PATCH` aren't supported**: Your identity provider must update users with `PUT`. The module was
built for the way [Authentik](https://goauthentik.io/) works, which does. Before you choose another
provider, check that it can work without `PATCH`.

**The token can lock out everyone**: Whoever has it can create, change and deactivate every user. Treat it
like an administrator password.

**An empty token turns the module on but lets nobody in**: `openelements.scim.token=${SCIM_TOKEN:}` with no
variable set activates the endpoints and rejects every request with `401`. To turn the module off, remove
the property.

**Existing users aren't taken over by `POST`**: Someone who logged in before you introduced SCIM already has a
row, so creating them returns `409`. The identity provider has to look the user up with a filter and send a
`PUT`, as Authentik does.

**A `PUT` can fail without a `409`**: Changing `userName` or `externalId` to a value another user has is only
caught by the database and ends as `500`.

**Deleting isn't erasing**: The name and email address stay in the row. For data-protection requests, remove
them yourself.

**Large lists are paged in memory**: Listing without a filter loads all users from the database, whatever
`count` is.
