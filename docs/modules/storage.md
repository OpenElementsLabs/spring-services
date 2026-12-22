# Object storage

`spring-services-storage` stores files, such as uploads, documents and images, outside your database. Your code
uses one interface, `ObjectStore`, and a property decides where the files go:

| `openelements.storage.type` | Files are stored                                   | Use it for                    |
| --------------------------- | -------------------------------------------------- | ----------------------------- |
| `s3`                        | In an S3 bucket, at AWS or any compatible provider | Production, several instances |
| `file`                      | In a directory                                     | A single server, development  |
| `memory`                    | In memory, lost on restart                         | Tests                         |

## Quick start

### 1. Add the module

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-storage</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module.

### 2. Choose where to store files

=== "Directory"

    ```properties
    openelements.storage.type=file
    openelements.storage.file.root=/var/lib/my-app/objects
    ```

=== "S3"

    ```properties
    openelements.storage.type=s3
    openelements.storage.s3.endpoint=https://s3.eu-central-1.amazonaws.com
    openelements.storage.s3.region=eu-central-1
    openelements.storage.s3.bucket=my-app-objects
    openelements.storage.s3.access-key=${S3_ACCESS_KEY}
    openelements.storage.s3.secret-key=${S3_SECRET_KEY}
    ```

=== "Memory"

    ```properties
    openelements.storage.type=memory
    ```

Without a type there is no `ObjectStore` bean, and a class that injects one stops the application from starting.

### 3. Store and load files

Each file has a **key**, a text that you choose, such as `invoices/2026/0042.pdf`:

```java
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final ObjectStore store;

    public DocumentController(ObjectStore store) {
        this.store = store;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, UUID> upload(@RequestParam MultipartFile file) throws IOException {
        UUID id = UUID.randomUUID(); // (1)!
        String type = Objects.requireNonNullElse(file.getContentType(), "application/octet-stream");
        store.put("documents/" + id, file.getInputStream(), type); // (2)!
        return Map.of("id", id);
    }

    @GetMapping("/{id}")
    public ResponseEntity<Resource> download(@PathVariable UUID id) {
        try {
            InputStream content = store.get("documents/" + id);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM) // (3)!
                    .body(new InputStreamResource(content)); // (4)!
        } catch (ObjectNotFoundException e) {
            throw new ProblemException(StandardProblemType.NOT_FOUND, "No document " + id);
        }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        store.delete("documents/" + id);
    }
}
```

1. Never use the uploaded file name as the key. Two users may upload `photo.jpg`, and a file name can contain
    anything. Keep the original name in your database.
1. `put` replaces an existing file with the same key.
1. `ObjectStore` can't tell you the content type. Store it in your database if you need it.
1. Spring closes the stream after sending it. When you read a stream yourself, use try-with-resources.

!!! warning "Check who may download"

    The store checks no permissions. In a real application, look up the document in your database first and check
    that the caller may see it.

## How it works

### Large files

Files are streamed, so a large upload doesn't have to fit in memory. The S3 store sends files of 8 MiB and more in
parts and holds one part in memory at a time. Only the `memory` store reads everything into memory.

### No half-written files

A reader never sees an incomplete file. The directory store writes to a temporary file first and moves it into place
when it's complete. S3 shows an object only once its upload has finished.

If the application stops during an upload, the unfinished part stays behind and uses space. Clean up regularly:

```java
@Scheduled(cron = "0 0 3 * * *")
public void cleanUp() {
    store.abortIncompleteUploadsOlderThan(Instant.now().minus(Duration.ofDays(1)));
}
```

### The directory store

Below the configured directory, the store creates `objects/` for files and `uploads/` for unfinished ones. Slashes in a
key become folders. Keys that could escape from the directory, such as `../secret`, are rejected with
`IllegalArgumentException`.

### Bringing your own store

Declare your own `ObjectStore` bean, and the library registers none:

```java
@Bean
ObjectStore objectStore() {
    return new MyObjectStore();
}
```

Leave `openelements.storage.type` unset in that case.

To keep the S3 store but build its connection yourself, for example to use another way of signing in, declare an
`S3Client` bean. Apply the library's settings to it, because many S3-compatible providers need them:

```java
@Bean
S3Client s3Client() {
    return S3Clients.withoutChunkedEncoding(S3Client.builder())
            .forcePathStyle(true)
            .region(Region.EU_CENTRAL_1)
            .build();
}
```

All required `openelements.storage.s3.*` properties must still be set, even those your client doesn't use.

## Configuration

| Property                             | Default                       | Description                                 |
| ------------------------------------ | ----------------------------- | ------------------------------------------- |
| `openelements.storage.type`          | none                          | `s3`, `file` or `memory`                    |
| `openelements.storage.file.root`     | none, **required** for `file` | Directory for the files; created if missing |
| `openelements.storage.s3.endpoint`   | none, **required** for `s3`   | Address of the S3 service, also for AWS     |
| `openelements.storage.s3.bucket`     | none, **required** for `s3`   | The bucket. It must exist already.          |
| `openelements.storage.s3.access-key` | none, **required** for `s3`   | Access key *(secret)*                       |
| `openelements.storage.s3.secret-key` | none, **required** for `s3`   | Secret key *(secret)*                       |
| `openelements.storage.s3.region`     | `us-east-1`                   | Must match the bucket's region at AWS       |

If a required property is missing, the application doesn't start, and the message names the property.

## API reference

Package: `com.openelements.spring.base.services.storage`

### `ObjectStore`

| Method                                                  | Description                                                                                        |
| ------------------------------------------------------- | -------------------------------------------------------------------------------------------------- |
| `put(String key, InputStream data, String contentType)` | Stores a file. `contentType` must not be `null`.                                                   |
| `get(String key)`                                       | Opens a file. Close the stream when you're done.                                                   |
| `get(String key, long offset, long length)`             | Opens a part of a file. Returns fewer bytes if the file ends earlier.                              |
| `size(String key)`                                      | Size in bytes as an `OptionalLong`; empty if the file doesn't exist                                |
| `delete(String key)`                                    | Deletes a file. Returns `false` if there was none.                                                 |
| `list(String prefix)`                                   | A stream of `StoredObject` (`key`, `size`, `lastModified`) for all keys that start with the prefix |
| `abortIncompleteUploadsOlderThan(Instant threshold)`    | Removes unfinished uploads and returns how many                                                    |

### Exceptions

| Exception                    | When                                                                                                              |
| ---------------------------- | ----------------------------------------------------------------------------------------------------------------- |
| `ObjectNotFoundException`    | `get` for a key that doesn't exist                                                                                |
| `IllegalArgumentException`   | A negative offset or length, or a key the directory store can't use                                               |
| `ObjectStoreException`       | The directory store can't read or write. For S3: the uploaded stream can't be read, or an upload in parts failed. |
| The AWS SDK's `SdkException` | Most other S3 failures, such as wrong credentials or a missing bucket                                             |

All are unchecked.

### Classes you can create yourself

| Class                 | Constructor                                         |
| --------------------- | --------------------------------------------------- |
| `FileObjectStore`     | `new FileObjectStore(Path root)`                    |
| `InMemoryObjectStore` | `new InMemoryObjectStore()`, handy in unit tests    |
| `S3ObjectStore`       | `new S3ObjectStore(S3Client client, String bucket)` |

## Caveats

**S3 errors are only partly translated**: The S3 store passes most AWS exceptions on as they are. If you catch
`ObjectStoreException` alone, you miss them. Catch `SdkException` too where failures matter.

**Keys that work in S3 may fail in a directory**: The directory store rejects keys that are empty, start or end with
`/`, or contain `\`, `//`, or a `.` or `..` segment. Stick to simple keys if you might switch.

**The content type is easily lost**: Only S3 keeps it, and `ObjectStore` has no method to read it.

**A directory isn't shared**: With several instances, each one sees only its own files unless the directory is on a
shared volume. Use S3 there.

**Files and database don't share a transaction**: If your transaction is rolled back after `put`, the file stays. If you
delete the file first and the database change then fails, the file is gone. Store the file before the database row,
and delete it after the commit.

**`type=memory` is for tests only**: All files are lost when the application stops.
