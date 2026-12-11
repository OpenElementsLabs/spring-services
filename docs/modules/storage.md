# Object storage

`spring-services-storage` provides an `ObjectStore` bean for binary content (uploads, documents,
media) behind one interface, with three implementations: an S3-compatible store, a local
directory and an in-memory store for tests. Writes and reads stream, so large objects are never
held in memory as a whole by the S3 and file stores.

## Installation

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-storage</artifactId>
</dependency>
```

The version comes from the BOM, see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module. It brings in the AWS SDK v2 S3 client
(`software.amazon.awssdk:s3`).

## Activation

All three implementations are on the classpath at once, so the module does not decide by
classpath. `openelements.storage.type` selects one:

- **unset**: nothing is registered, there is no `ObjectStore` bean. Injecting `ObjectStore` then
  fails startup with a missing-bean error.
- **`s3`**: registers an `S3Client` (unless you declare one) and an `S3ObjectStore`.
- **`file`**: registers a `FileObjectStore`.
- **`memory`**: registers an `InMemoryObjectStore`.

Startup fails if the selected type is missing required settings:

| Situation | Failure message contains |
| --- | --- |
| `type=s3` without any `openelements.storage.s3.*` property | `openelements.storage.s3.* must be configured when openelements.storage.type=s3` |
| `type=s3` with a required S3 property missing | `openelements.storage.s3.<name> is required` |
| `type=file` without a root | `openelements.storage.file.root` |

If your application declares its own `ObjectStore` bean, the library registers none, whatever
`type` says (see [Using your own implementation](#using-your-own-implementation)).

## Configuration

| Property | Default | Description |
| --- | --- | --- |
| `openelements.storage.type` | none | `s3`, `file` or `memory`. Unset means no store. |
| `openelements.storage.s3.endpoint` | none | Endpoint URL. Required for `s3`, also for AWS. |
| `openelements.storage.s3.bucket` | none | Bucket that holds every key. Required for `s3`. |
| `openelements.storage.s3.access-key` | none | Access key. Required for `s3`. |
| `openelements.storage.s3.secret-key` | none | Secret key. Required for `s3`. |
| `openelements.storage.s3.region` | `us-east-1` | Region used to sign requests. On AWS it must match the bucket's region; most S3-compatible providers ignore it. |
| `openelements.storage.file.root` | none | Directory the store owns; created if missing. Required for `file`. |

S3, for example AWS or another S3-compatible provider:

```properties
openelements.storage.type=s3
openelements.storage.s3.endpoint=https://s3.eu-central-1.amazonaws.com
openelements.storage.s3.region=eu-central-1
openelements.storage.s3.bucket=my-objects
openelements.storage.s3.access-key=${S3_ACCESS_KEY}
openelements.storage.s3.secret-key=${S3_SECRET_KEY}
```

Local directory:

```properties
openelements.storage.type=file
openelements.storage.file.root=/var/lib/my-app/objects
```

In memory, for tests and local development only (objects are lost on restart):

```properties
openelements.storage.type=memory
```

Keep the S3 credentials in environment variables or a secret manager.

## Usage

Inject `ObjectStore` (package `com.openelements.spring.base.services.storage`):

```java
import com.openelements.spring.base.services.storage.ObjectStore;
import com.openelements.spring.base.services.storage.StoredObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentStorage {

    private final ObjectStore objectStore;

    public DocumentStorage(ObjectStore objectStore) {
        this.objectStore = objectStore;
    }

    public void upload(String key, MultipartFile file) {
        try {
            // The store consumes and closes the stream.
            objectStore.put(key, file.getInputStream(), file.getContentType());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public InputStream open(String key) {
        return objectStore.get(key); // caller closes; ObjectNotFoundException if missing
    }

    public InputStream openRange(String key, long offset, long length) {
        return objectStore.get(key, offset, length);
    }

    public OptionalLong size(String key) {
        return objectStore.size(key); // empty if the object does not exist
    }

    public boolean remove(String key) {
        return objectStore.delete(key); // false if there was nothing to delete
    }

    public List<StoredObject> listInvoices(String customerId) {
        try (var objects = objectStore.list("invoices/" + customerId + "/")) {
            return objects.toList();
        }
    }

    public int cleanUpAbortedUploads() {
        return objectStore.abortIncompleteUploadsOlderThan(Instant.now().minus(Duration.ofDays(1)));
    }
}
```

`MultipartFile.getContentType()` can return `null`; `put` requires a non-null content type, so
supply a fallback such as `application/octet-stream` in real code.

### API reference

| Method | Behaviour |
| --- | --- |
| `put(key, data, contentType)` | Writes the stream under the key, replacing an existing object. The stream is fully read and closed. The length does not need to be known. |
| `get(key)` | Opens the object. The caller closes the stream. Throws `ObjectNotFoundException` if missing. |
| `get(key, offset, length)` | Opens up to `length` bytes starting at `offset`. A range past the end returns the available bytes (possibly none) instead of failing. `length` may be `Long.MAX_VALUE` for "to the end". Negative values throw `IllegalArgumentException`. |
| `size(key)` | Size in bytes, or empty if the object does not exist. A zero-length object returns `0`. |
| `delete(key)` | Deletes the object. Idempotent; returns whether something was removed. |
| `list(prefix)` | Streams `StoredObject(key, size, lastModified)` for every key starting with the prefix. |
| `abortIncompleteUploadsOlderThan(threshold)` | Removes unfinished uploads started before the threshold and returns how many were removed. |

Failures other than a missing object are reported as `ObjectStoreException`. If the source stream
of a `put` throws a `RuntimeException` itself (for example a size limit you enforce), the file
store passes that exception through unchanged.

## Implementations

### S3 (`type=s3`)

- Uses the AWS SDK v2 synchronous client with path-style addressing and the given endpoint, so it
  works with AWS S3 and S3-compatible providers.
- Chunked (`aws-chunked`) request encoding is disabled, because some S3-compatible providers reject
  trailing checksums with `501 NotImplemented`.
- Objects smaller than 8 MiB are uploaded with a single `PutObject`. Larger streams become a
  multipart upload in 8 MiB parts, so at most one part is buffered at a time. A failed multipart
  upload is aborted.
- `delete` issues a `HEAD` request before the delete to report whether the object existed.
- `abortIncompleteUploadsOlderThan` aborts multipart uploads initiated before the threshold. Such
  uploads are invisible to `list` but still use storage.

### File (`type=file`)

- Creates `objects/` and `uploads/` below the configured root. Each key is a file under
  `objects/`; slashes in the key become directories.
- `put` streams into a scratch file under `uploads/` and then moves it into place (atomically where
  the file system supports it), so a reader never sees a half-written object.
- Keys are validated: they must not be empty, start or end with `/`, contain empty, `.` or `..`
  segments, or contain `\`. Invalid keys throw `IllegalArgumentException`, which prevents directory
  traversal.
- The content type passed to `put` is ignored. Store it in your own database if you need it.
- `delete` removes directories that became empty.
- `abortIncompleteUploadsOlderThan` deletes scratch files left by interrupted uploads.

### In memory (`type=memory`)

Keeps every object in a `ConcurrentHashMap` on the heap and reads every `put` fully into memory.
Use it for tests and local development only. `abortIncompleteUploadsOlderThan` always returns `0`.

## Using your own implementation

Declare an `ObjectStore` bean and the library registers no store for any `type`. If `type=s3` is
still set, the library's `S3Client` is still created and the S3 properties are still validated;
leave `type` unset when you do not need it.

```java
@Configuration
public class StorageConfig {

    @Bean
    public ObjectStore objectStore() {
        return new MyObjectStore();
    }
}
```

With `type=s3`, the module also reuses an `S3Client` bean you declare instead of building its own.
The bucket is still taken from `openelements.storage.s3.bucket`, and the other required
`openelements.storage.s3.*` properties must still be set. If you build the client yourself, apply
`S3Clients.withoutChunkedEncoding(builder)` and `forcePathStyle(true)` to match the library's
client.

You can also construct the stores directly, for example in tests:

```java
ObjectStore files = new FileObjectStore(Path.of("build/test-objects"));
ObjectStore memory = new InMemoryObjectStore();
```

## Caveats

- Keys are opaque strings in S3 but paths in the file store. Use keys that are valid in both
  (no leading or trailing `/`, no `..` segments) if you may switch implementations.
- The content type is kept only by the S3 store, and the `ObjectStore` interface has no method to
  read it back.
- `list` returns all matching keys; the file and in-memory stores build the full list in memory
  before streaming it.
