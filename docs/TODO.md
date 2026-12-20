# TODO

## ⚠️ Remove Jackson 2 from spring-services-ai — as soon as possible

`spring-services-ai` (spec 029) uses Spring AI's OpenAI module, which calls OpenAI's Java SDK
(`com.openai:openai-java-core`). The SDK is built on **Jackson 2**, so this module — and with it
`spring-services-all` — is the only place where Jackson 2 reaches the runtime classpath, against the
ban of spec 025. This was accepted deliberately to avoid re-implementing the OpenAI client; it must be
undone as soon as one of these is true:

- OpenAI's SDK supports Jackson 3 — watch
  [openai/openai-java#847](https://github.com/openai/openai-java/issues/847) and
  [openai/openai-java#748](https://github.com/openai/openai-java/issues/748); then upgrade
  `spring-ai.version` to a Spring AI release that uses it.
- Spring AI offers an OpenAI chat model without the SDK.
- Spring Boot removes its Jackson 2 support (planned for 4.3) and the coexistence causes problems —
  then switch to a `ChatModel` of our own on `RestClient` + Jackson 3 (spec 029, "Alternatives").

**To undo:** remove the `<includes>` of the `ban-jackson-2-at-runtime` enforcer execution in
`spring-services-ai/pom.xml` and `spring-services-all/pom.xml`, run the build, delete the "Known debt"
note in the README and this entry.

**Check on every Spring AI upgrade:** `./mvnw -pl spring-services-ai dependency:tree -Dincludes=com.fasterxml.jackson.core`.

## Finish the storage module (spring-services-storage)

The module has its auto-configuration and its `openelements.storage.*` namespace. What is still open
is everything below the wiring:

- **Two untested edges remain.** The contract suite covers the interface's promises against all three
  implementations, and the S3 store runs against a real server (`adobe/s3mock`) including its
  multipart path. Not covered: `abortIncompleteUploadsOlderThan` against an actually interrupted
  multipart upload (the S3 test only asserts that nothing pending means nothing reclaimed), and
  `S3ObjectStore`'s abort-on-failure path when the source stream dies mid-upload.
- **`S3ObjectStore` lets raw SDK exceptions escape.** `get`, `size`, `delete` and `list` catch only
  `NoSuchKeyException` (and now 416), so any other `S3Exception` — a refused credential, a missing
  bucket — reaches the caller as an AWS type rather than the `ObjectStoreException` the package
  documents as "thrown when an object-store operation fails". The file store wraps consistently.
  Left alone while fixing the range contract, to keep that change surgical.
- **`InMemoryObjectStore` is public API here, not a test fixture.** Its `failDeletes`, `failPuts`,
  `lastGetOffset` and `lastGetLength` are public mutable fields — fine inside one application, not as
  a published surface. `openelements.storage.type=memory` now makes it selectable in configuration,
  which sharpens the question: either give it a proper test-control API or move it to a test artifact
  and drop the `memory` type.
- **The AWS SDK is a hard dependency.** A consumer that only wants `FileObjectStore` still pulls
  `software.amazon.awssdk:s3`. `optional` would stop that, at the cost of making the S3 path require
  an explicit declaration — and the S3 beans would then need moving into a nested
  `@ConditionalOnClass(S3Client.class)` configuration, since `StorageAutoConfiguration` names
  `S3Client` in a method signature today.
- **Javadoc still describes the origin application.** `ObjectStore`, `FileObjectStore` and
  `InMemoryObjectStore` refer to `OrphanSweep`, to "audio" as the payload, and to Record Store as the
  target — none of which mean anything to a reader of this library. The reasoning behind the prose is
  worth keeping; the nouns are not. (`S3Clients` was cleaned up when it was split out of the former
  `S3Config`.)

**Context:** The module arrived by moving sources in from an application (step 1), then got its
Spring-facing design (step 2). The remainder is the cleanup that neither step needed.

## Property toggles and consumer overridability for core security beans

Per-feature `@ConditionalOnMissingBean` / `@ConditionalOnProperty` for all library beans, so
consumers can register their own `JwtAuthenticationConverter` or disable individual features by
property (e.g. `openelements.security.api-key.enabled=false`). Needs a property-naming convention
and a coherent toggle plan first.

- Module-level guards already exist (`@ConditionalOnClass` on core/email/slack/mcp;
  `@ConditionalOnProperty` on scim/db-backup/search/mcp), absorbed from Spec 014's per-module
  `@AutoConfiguration` guarding.
- Still missing: property toggles and `@ConditionalOnMissingBean` overridability for the **core
  security beans** — the API-key chain and `JwtAuthenticationConverter`. (The earlier note that no
  `@ConditionalOnMissingBean` existed anywhere in the reactor, verified 2026-07-31, no longer holds:
  spec 018's `ApplicationInfoAutoConfiguration` guards its bean that way, and it is the pattern to
  follow here.)

**Context:** Deferred from the `/spec-review` of Spec 011 (security-config-hygiene, done); should
reconcile with the Spec 013/014 autoconfiguration setup.

## Document the test connection-pool sizing convention

Integration tests set `spring.datasource.hikari.maximum-pool-size=30` because `UserProvisioner`
uses `REQUIRES_NEW`, holding two connections per provisioning thread. Production apps need to size
their own pool accordingly (`peak_concurrent_first_logins × 2 + steady-state`).

- The formula is already documented in `README.md` (upgrade-notes section, ~line 245). Remaining
  work is only to lift it into a dedicated "Production Deployment Notes" section.

**Context:** Surfaced while writing integration tests; deferred until a deployment-notes doc
section exists to host it.

**Prerequisite:** A "Production Deployment Notes" documentation section (does not exist yet).

## Spec candidate: test hygiene (over-mocking cleanup)

Findings from documenting all 45 test files (class Javadoc + `@DisplayName` + mock audit, done
after Spec 012). They justify their own spec, to be worked out via `/spec-create` with a preceding
`/grill-me`; the points below are raw findings, **not** a finished design. (A third finding — the
`WebhookEventListener` `eventType` bug — has already been fixed directly, commit `c35ccea`.)

Over-mocking in integration tests:

- `ApiKeyDataServiceIntegrationTest` — `@MockitoBean UserService` in a test that otherwise uses a
  real Postgres via Testcontainers. Should seed a real user via `userRepository.save(...)` so the
  "integration" label is honest.
- `ApiKeyDataServiceIntegrationTest` — `@MockitoBean AuthService` is declared only for transitive
  wiring and never read by the tests. Scope it more tightly or replace it with a no-op
  `SecurityContext` setup.
- `CommentServiceIntegrationTest` — `@MockitoSpyBean UserService` is used only for a single
  `verify(never()).findById(...)` assertion. The N+1 claim can be expressed via the Hibernate
  `Statistics` counter (already used in the same class), making the spy obsolete.

Cosmetic: mocks replaceable with real implementations:

- `SlackServiceTest` + `EmailServiceTest` — `mock(ObjectProvider.class)` with
  `@SuppressWarnings("unchecked")`. `ObjectProvider` is a functional interface —
  `(ObjectProvider<X>) () -> instance` is more readable and avoids the cast.
- `ApiKeyAuthenticationFilterTest` — the `FilterChain` mock is conventional, but a
  "RecordingFilterChain" (a real impl recording calls in a list) would be more robust against
  double-invocation bugs.
- `SecurityConfigRoleTest` — the `ApiKeyDataService` mock is a no-op constructor argument. Replace
  with a no-op impl, or remove via factory extraction (`jwtAuthenticationConverter()` as a static
  helper without the `ApiKeyDataService` dependency).
- `AuditLogDataServiceTest` — `UserRepository` + `ApplicationEventPublisher` are dead mock ballast
  in the reader tests; a reader/writer split of the data services would let both go.

Open grill questions for the spec: are there other integration tests with hidden mocking? Should
the "real beans in integration tests, mocks only in unit tests" convention be captured in
`CLAUDE.md`? Is a general "no `mock(...)` for functional interfaces" rule worth enforcing via
SonarQube/PMD? One spec for everything, or split the cleanup in two?

**Context:** Surfaced during the post-Spec-012 test-documentation pass; deferred because it needs a
`/grill-me` + `/spec-create` cycle before implementation. All findings re-verified against the code
on 2026-07-31.

## Clarify the Authentik `name`-claim guarantee

Confirm whether the Authentik configuration guarantees a `name` claim for every user who signs in.
Concretely: does every Authentik user have a maintained `name` attribute, and is the `profile`
scope mapping in the Authentik provider set so that `name` always ends up in the JWT — or can there
be users (e.g. SSO-imported, freshly created without a profile) whose `name` is missing? If
uncertain, we likely need a server-side fallback (`name ← preferred_username ← sub`) before the JWT
reaches spring-services.

**Context:** Module-usage question that needs investigation before we can rely on the `name`
claim.

## Machine-readable module boundaries — ArchUnit as the option, Spring Modulith rejected

Module boundaries in the reactor are pure convention: plain Maven classpath modules without JPMS
(chosen deliberately, since Spring interacts poorly with JPMS), so every `public` type in
`spring-services-core` is reachable from every other module. The gap that actually matters is
**core-internal**: feature-to-feature dependencies are already impossible at the Maven level, so the
realistic violation is a class in `data` reaching into `services.user` — inside one artifact, where
neither the compiler nor the reactor notices. The intended layering (`data` sits *below*
`services.user`) is written down nowhere; it exists only in the maintainer's head, while the likely
authors of a violation are coding agents and new contributors who cannot know it.

**Spring Modulith was evaluated and rejected** — it adds little over plain ArchUnit here. Verified
by a throwaway spike against `spring-modulith-core` 1.4.13 on this reactor (2026-09-10, reverted):

| Module model | Modules detected | Violations today |
| --- | --- | --- |
| Default (`direct-sub-packages` of `com.openelements.spring.base`) | 11 — including a `services` blob of 129 types spanning 6 Maven modules | 33 (2 cycles + 31 non-exposed-type hits, incl. every feature's own auto-config reaching its own `services.<feature>` package) |
| Fine-grained (every logical package declared a module) | 25 | 4 |
| Features-only (core left unmodularized) | 12 | 0 — adoptable without any refactor, but enforces nothing core-internal |

The four fine-grained violations: cycle `data ↔ events`; cycle
`security → services.apikey → services.user → security`; cycle `security → services.user → security`;
and `mcp → security.apikey.ApiKeyAuthenticationFilter` (non-exposed, because `security` has
sub-packages).

Why it was rejected:

- **No consumer concept.** The reference is explicit — Modulith is *"an opinionated toolkit to build
  domain-driven, modular **applications** with Spring Boot"*; there is no library guidance, and
  `@NamedInterface` opens a package only to *other application modules*, never to external consumers.
  Nothing in a library-side test can police consumer access.
- **The model would permanently disagree with the artifacts.** The Maven modules deliberately do not
  own package subtrees, so a Modulith decomposition never matches the jars — every future reader has
  to hold both models in their head.
- **Cost in main sources.** The annotations live in `package-info.java`, which makes
  `spring-modulith-api` a `provided`-scope compile dependency of ~9 modules; the detection strategy is
  the global property `spring.modulith.detection-strategy` (safe only in test scope — in a library
  `application.properties` it would leak into consumer apps); and 1.4.x is pinned to the Boot 3.5 line
  (Boot 4 requires Modulith 2.x).
- **The two benefits that remain are free elsewhere.** A declared dependency direction and a cycle
  guard are fully expressible in plain ArchUnit; only the `@NamedInterface` "exports list" would be
  lost, and nobody enforces it against consumers anyway.

Recorded mechanics, so nobody has to re-spike: `ApplicationModules.of(String package)` needs no
`@SpringBootApplication`; `verify()` *always* asserts freedom of cycles (`beFreeOfCycles`), so it
cannot be adopted while the two cycles exist; `explicitly-annotated` detection resolves
`@ApplicationModule` at any package depth (not just direct sub-packages); `allowedDependencies`
enforcement works and reports precisely.

**The option for later — a plain ArchUnit test** (ArchUnit 1.5.0, test scope only, no main-source
changes, hosted in `spring-services-all/src/test` where the full classpath is present):

- Write the layering down first — that step is independently useful and the cheapest thing here,
  since agents read `CLAUDE.md`. A rule nobody has stated cannot be verified.
- Rule 1: the declared direction, e.g. no class in `..base.data..` may depend on `..base.services..`.
  The parts that are already clean can be enforced immediately.
- Rule 2: `slices().should().beFreeOfCycles()` — red today because of the two known cycles, so it
  either waits for the cycle repayment below or ships `@Disabled` with that reason.
- An encapsulation rule (`..internal..` unreachable from outside its module) presupposes an
  API/internal split that **does not exist today**: every type in the library is public and flat.
  Unresolved: whether consumer apps already import packages that would become internal (e.g.
  `services.webhook.payload`, `services.scim.model`, `data.image.util`).

**Context:** Surfaced in the `/grill-me` session for Spec 014 (multi-module restructuring), Branch E
(API surface between modules), where JPMS was rejected and Modulith parked as the alternative.
Re-examined in a dedicated `/grill-me` session on 2026-09-10 that ran the spike above and concluded:
no spec, keep ArchUnit as the option, and keep this entry as the record.

## Repay the two package cycles in `spring-services-core` (breaking)

`data ↔ events` and `security ↔ services.user` are real import cycles inside
`spring-services-core`. Spec 014 accepted them as permanent design ("cyclically entangled clusters —
each must stay in one module"); that reading is hereby reversed — they are **debt to be repaid**, and
they are the reason no cycle-based architecture test can be switched on today.

- `data → events`: `AbstractDbBackedDataService` constructs `OnObject{Create,Update,Delete}`;
  `events → data`: every event type is parameterized on `WithId` and calls it.
- `security → services.user` / `services.apikey`: `SecurityConfig` `@Import`s `UserConfig` and
  `ApiKeyConfig` and takes `ApiKeyDataService`; `ApiKeyAuthenticationFilter` uses `ApiKeyDataService`
  and `ApiKeyEntity`. Back: `UserService` depends on `AuthService`, `UserProvisioner` and
  `UserService` on `UserInformation`.
- Repaying it means moving public types (`WithId`, `AuthService`, `UserInformation`) into neutral
  packages, so consumer imports break — this needs its own spec and a release that may break.
  The `SecurityConfig` `@Import` half is the cheap part and may be separable: config wiring belongs
  to the auto-configuration, not to `SecurityConfig`.

**Context:** Split out of the Spring Modulith grill session on 2026-09-10 (previous entry), which
required its own spec to stay non-breaking and therefore could not fix the cycles.

## SCIM Groups + membership

Follow-up A from the SCIM provider split. Spec 015 (SCIM Users provider) shipped without Groups —
today `ScimGroupController` is a 501 stub (`GET /Groups` returns an empty list). Needed:
`GroupEntity` + membership table, `/scim/v2/Groups` (POST/GET/PUT/**PATCH** with PatchOp
add/remove/replace on `members`, DELETE), and `ResolvedPrincipal.groups()` served from
`UserEntityPrincipalDirectory` (returns an empty set today).

- Open design questions from the grill sessions: PATCH mechanics, filter grammar beyond `eq`
  (sw/co/AND/OR), ETag/optimistic concurrency, tenant interaction (one SCIM instance per tenant?),
  Authentik vendor extensions, discovery honesty, and group rename/delete effects on derived roles.

**Context:** Deferred from the grill session of 2026-07-11 that split the SCIM 2.0 provider into
part-specs; Spec 015 (done, PR #33 merged 2026-07-15) deliberately excluded Groups.

## SCIM Group→Role mapping

Follow-up B from the SCIM provider split: configurable derivation of `ResolvedPrincipal.roles()`
from group membership, making USER tokens role-aware. `UserEntityPrincipalDirectory` still returns
empty `roles()`/`groups()`.

- Open design question: whether `revokeAllForSubject` on SCIM deactivation is wanted as an
  additional hard-revoke hook.

**Context:** Deferred from the grill session of 2026-07-11 that split the SCIM 2.0 provider into
part-specs.

**Prerequisite:** SCIM Groups + membership (previous entry) must land first.

## Extract an integration module for API keys, PATs & webhooks

API keys, PATs, and webhooks should move out of `spring-services-core` into a separate optional
feature module, following the feature-module pattern established by Spec 014 and applied again in
Spec 016 (`spring-services-tenant`).

**Context:** Captured as a quick note during general work (no detailed provenance recorded); fits
the Spec 014/016 module-extraction pattern.

## Spec candidate: a property naming convention for the whole reactor

The configuration prefixes are inconsistent and nothing decides which is right. Verified inventory of
every `@ConfigurationProperties` in the reactor:

| Prefix | Module |
| --- | --- |
| `open-elements.email` | `spring-services-email` |
| `open-elements.slack` | `spring-services-slack` |
| `openelements.mcp` | `spring-services-mcp` |
| `openelements.scim` | `spring-services-scim` |
| `openelements.db-backup` | `spring-services-dbbackup` |
| `openelements.meilisearch` | `spring-services-search` |
| `openelements.info` | `spring-services-core` (spec 018) |

Two spellings of the vendor prefix (5:2 for `openelements`), and the leaf name follows neither the module name
(`dbbackup` → `db-backup`) nor the technology consistently (`search` → `meilisearch`, i.e. the
implementation leaks into the configuration surface).

This needs its own spec, because it is a coordinated rename across modules:

- Decide the vendor prefix (`openelements` is the majority, 5:2) and the leaf-naming rule — module
  name or feature name, and whether an implementation may appear in a property name at all.
- Decide the deprecation mechanism. Renaming a property is breaking for every consumer; Spring Boot
  offers `additional-spring-configuration-metadata.json` with `deprecation.replacement`, plus
  `@DeprecatedConfigurationProperty`, so the old names can keep working for one release with a
  warning instead of breaking silently.
- Cover the properties that do not exist yet but are already designed: spec 020's
  `openelements.security.own-client-id` and `openelements.token-exchange.targets.*`.

**Context:** Named as its own spec on 2026-09-10 while planning spec 020 (token exchange), which
needs two new properties and should not settle the convention on its own. The naming question was
previously only a side note in *Property toggles and consumer overridability for core security beans*
and a prerequisite of *Caller groups as a first-class type*; both entries should reference this spec
once it exists.

## Distinguish "delegated, actor known" from "delegated, actor unknown"

Spec 020 answers `CallerOrigin.DELEGATED` whether or not the token names the acting party, and
exposes the actor separately via `findActorSubject()`. That is deliberate for step 1: Keycloak never
supplies an actor, so a distinction in the enum would be an Authentik-only value, and an empty
`findActorSubject()` already carries the information.

Worth revisiting if application code turns out to branch on it — e.g. "a delegated call must name its
actor, otherwise reject". That is an authorization rule, so the decision belongs to whoever needs it:
either an application-side check on `findActorSubject().isEmpty()`, or a library-side constant
(`DELEGATED_ANONYMOUS`?), which would grow the closed enum again.

**Context:** Explicitly deferred out of spec 020 (`design.md`, *Open questions*) on 2026-09-10 —
"muss nicht in step 1".

## Enforce audience validation on the JWT chain (**important**)

The library sets **no** audience validator. Spring Boot only adds one when
`spring.security.oauth2.resourceserver.jwt.audiences` is set — `OAuth2ResourceServerJwtConfiguration.getValidators(...)`
(verified in the Boot 3.5.14 sources) otherwise returns the plain default validator, i.e. issuer and
timestamps only. The library reads just `name`, `email`, `picture`, `preferred_username` and `roles`
today; `aud`, `azp` and `client_id` are untouched claim surface.

**Consequence:** all applications share one Authentik issuer, so backend B accepts a token that was
issued for backend A and simply forwarded. To B it looks like a direct user call — including the
audit-log entry, which names the user. As long as that holds, token exchange (see
`docs/ideas/pat-landschaftsanalyse.md`) is **bypassable**: whoever forwards instead of exchanging gets
through, and any recognition of intermediary systems is a label rather than a control.

**The decision to make:** (a) enforce — fail startup without `audiences`; a breaking change that locks
every application out until its IdP side is configured; (b) document and recommend; (c) ratchet — a
property defaulting to off, a startup warning, mandatory from the next major.

**Two measurements are missing first** (fetch one token per IdP and decode it — not a documentation
exercise):

- What does **authentik** put into an access token's `aud`? Not provable from the docs, and no
  recorded token exists in this repository (not even the spec-015 material taken from real Authentik
  traffic contains `aud`).
- What does the **Keycloak** audience mapper actually write? Keycloak requires an *Audience* protocol
  mapper (on the client or on an assigned client scope, *Included Client Audience* + *Add to access
  token*); without it the access token does not name the resource server. The Keycloak mailing list
  reports the mapper inserting a client's internal **UUID** instead of its client ID — so the value
  must be checked on the token itself.

**Context:** Surfaced in the `/grill-me` session of 2026-09-10 on PAT versus token exchange
(`docs/ideas/pat-landschaftsanalyse.md`). Deliberately not implemented right away because token
exchange is being cleaned up first — the gap stays open until then, which is why this is marked
*important*.

## A dedicated `Authentication` type for the SCIM service principal

`ScimTokenAuthenticationFilter` authenticates the SCIM provisioning caller as a plain
`UsernamePasswordAuthenticationToken` with the `String` principal `ScimServicePrincipal.USER_NAME`
and no authorities — the exact shape `@WithMockUser` produces. The two are therefore
**indistinguishable**, which is why Spec 019 classifies the SCIM caller as
`AuthenticationType.OTHER` rather than giving it a constant of its own.

Making it classifiable needs three things, in two modules:

- an interface or marker owned by `spring-services-core` that the SCIM token implements — `core`
  must not depend on `spring-services-scim` (the dependency runs the other way, and the module is
  optional), so `core` cannot match on the SCIM class;
- a new `AuthenticationType` constant, generic (`SERVICE`) rather than SCIM-specific, so a future
  machine principal fits without extending the enum again;
- a `default`-branch audit in consumer code: adding an enum constant breaks an exhaustive `switch`
  without one. Spec 019's Javadoc declares the set extensible precisely to keep this possible in a
  minor release.

It cannot be retrofitted by inspecting today's authentication — the dedicated token type is the
prerequisite, not an implementation detail.

**Context:** Deliberately parked during the `/grill-me` session for Spec 019 (authentication type
probe) on 2026-09-10: no application logic branches on the SCIM caller today, so the two-module
change and the new public API in `core` were not justified. Spec 019 (`design.md`, D6) records the
reasoning.

## Caller groups as a first-class type (`CallerGroups`)

Group membership from a configurable token claim is the natural counterpart to Spec 017's
`AuthService.getRoles()`: read the claim, trim, de-duplicate, fail closed. A reference
implementation exists in `open-tasks` as `TokenGroupsProvider`.

Unlike roles, groups should probably **not** be a bare `Set<String>`. Spec 017 dropped its
`CallerRoles` value type because a role name is only ever a name, and `Set<String>` composes better.
Groups plausibly carry more — id, display name, nesting — which is what would justify a real type.
That distinction is also what removes the "two `Set<String>` constructor arguments are silently
swappable" hazard: once groups are their own type, roles and groups can no longer be interchanged by
accident.

Open questions before this can become a spec: the property name for the claim (which collides with
the still-unresolved property-naming convention in the *Property toggles* entry above), whether
groups need to reach `SCIM Groups + membership`, and whether an empty/absent claim is distinguishable
from "no caller".

**Context:** Explicitly scoped out of Spec 017 (caller role lookup) at the start of its
`/spec-create` session, to keep that spec purely additive and free of new configuration surface.

**Prerequisite:** A property-naming convention for the library (see *Spec candidate: a property
naming convention for the whole reactor*).

## `spring-services-actuator` module

An optional feature module depending on `spring-boot-starter-actuator` and `spring-services-core`.
It would carry the *transport* concerns that spec 018 deliberately left out: serving the unmodified
CycloneDX SBOM (the form a compliance scanner consumes), a Git/Build `InfoContributor` feeding
`/actuator/info`, and — the reason Actuator is wanted in the first place — health checks and
Prometheus metrics. The parsing and the model stay in core; this module only exposes them.

- Must reuse the same SBOM location probe order as `ApplicationInfoService`, so the parsed view and
  the raw download never describe different files.
- Needs a decision on management port and on securing `/actuator/**`, which no app does today.

**Context:** Split out during the `/grill-me` for spec 018 (application build + SBOM info). Actuator
is wanted "later" for health/Prometheus anyway, so SBOM transport rides along rather than pulling
Micrometer into every consuming application now.

**Prerequisite:** Spec 018 (provides the model this module would expose).

## Build wiring for application build metadata

Spec 018 reads three files that no Open Elements build currently produces. The wiring is a
`java-parent` concern plus one line per application repository:

- ~~`project.build.outputTimestamp` fixed in `java-parent`~~ — **done**: shipped in
  `java-parent` 1.3.0 as the literal `2026-09-10T00:00:00Z`, and this reactor is on it. Verified by
  building the reactor twice and comparing artifact checksums: byte-identical. The parent's comment
  states it explicitly — the value is *not* a build time, it identifies the `java-parent` release an
  artifact was built against; `release.sh` rewrites it per release.
- `spring-boot-maven-plugin:build-info` in `java-parent`'s `pluginManagement`, with
  `additionalProperties` carrying `commit`, activated per application.
- `cyclonedx-maven-plugin` output redirected to
  `${project.build.outputDirectory}/META-INF/sbom/application.cdx.json` for applications.
- `ARG GIT_COMMIT` in the Dockerfiles of `open-crm`, `open-tasks`, `open-expenses`,
  `KnowledgeForge` and `Octobird`, passed into Maven — their `.dockerignore` excludes `.git`, so the
  in-container build produces no Git metadata today.

`META-INF/build-info.properties`, `git.properties` and `META-INF/sbom/*` are single-slot
classpath resources: if two jars ship one, only the first is read. Their generation must therefore
sit in an application-level activation, never in a profile shared with library modules — the same
trap that already forced `generateGitPropertiesFile=false` in `java-parent`'s `full-build` profile.

**Context:** Surfaced during the `/grill-me` for spec 018; deferred because `java-parent` is a
separate repository. Its `outputTimestamp` part has since landed (1.3.0, 2026-09-10); the remaining
bullets — `build-info`, the SBOM output path and `ARG GIT_COMMIT` in the application Dockerfiles —
are still open, and they are what spec 018 actually needs in order to read anything.

## Verify that the ALTCHA challenge chain registers in a real application (spec 023)

`AltchaAutoConfiguration.Web#altchaSecurityFilterChain` is guarded by
`@ConditionalOnBean(HttpSecurity.class)`. `AltchaWebTest` proves it registers under a
`WebApplicationContextRunner`, where the test lists `SecurityAutoConfiguration` explicitly and
`AltchaAutoConfiguration`'s `after` clause orders them. Whether the same holds in a real Spring Boot
application has never been asserted.

While writing spec 024's tests, a `@SpringBootTest` with a real servlet container that excluded
`SpringServicesCoreAutoConfiguration` (to avoid needing a database) reported:

```
AltchaAutoConfiguration.Web#altchaSecurityFilterChain:
   Did not match:
      - @ConditionalOnBean (types: …HttpSecurity; SearchStrategy: all) did not find any beans of
        type …HttpSecurity (OnBeanCondition)
```

even though `HttpSecurity` **is** a registered bean at runtime, and even with `@EnableWebSecurity`
declared on the application class. That test is **not** evidence of a product defect — excluding the
core starter removes exactly the auto-configuration the `after` clause names — but it is also not
evidence that the chain registers. If it does not, the public challenge endpoint sits behind the
default JWT chain and a visitor cannot fetch a challenge at all: a silent, total failure of the
module's purpose.

- Write a `@SpringBootTest(webEnvironment = RANDOM_PORT)` against a full spring-services application
  (Postgres Testcontainer, core starter active, ALTCHA enabled) and assert that `GET` on the
  challenge path answers `200` without authentication.
- If it does not register, replace `@ConditionalOnBean(HttpSecurity.class)` with something that does
  not depend on condition-evaluation ordering — `@ConditionalOnClass` plus injecting `HttpSecurity`,
  or `@ConditionalOnWebApplication` plus `@ConditionalOnDefaultWebSecurity`-style guarding.

**Context:** Surfaced while writing the spec-024 test for "the ALTCHA chain denies a non-GET request
with a `403` problem". That scenario's mechanism — a `denyAll` chain with no access-denied handler,
rendered through the container's `ERROR` dispatch — is covered in core by
`ProblemErrorDispatchIntegrationTest#denyAllWithoutAHandlerYieldsAProblem`, using a chain of the same
shape.

## Shared replay store for the ALTCHA module (spec 023)

`spring-services-altcha` ships only `InMemoryReplayStore`, which accepts a solution once *per
instance*. An application with several instances has to bring its own `ReplayStore`. Once a consumer
needs one, a JPA-backed store (table in `oe_spring_services`, cleanup of expired rows) belongs in the
module, with the SQL in the upgrade guide of that release.

## Shared de-duplication store for incoming Slack events (spec 026)

`SlackEventDeduplicator` remembers processed `event_id`s on the heap for one hour, so Slack's retries
are delivered once *per instance*. With several instances behind a load balancer, a retry that lands on
another instance reaches the listeners a second time. Once a consumer runs more than one instance, a
shared store belongs in the module — most likely the same mechanism as the ALTCHA replay store above,
so the two should be designed together.

**Context:** Deferred in spec 026 ("Open questions"). Slack retries only when it did not get its `200`
within three seconds; with asynchronous listeners that is rare, but a slow start-up or a GC pause is
enough.

## Verify that the Slack events chain registers in a real application (spec 026)

`slackEventsSecurityFilterChain` uses the same `@ConditionalOnBean(HttpSecurity.class)` guard as the
ALTCHA chain and has the same open question (see "Verify that the ALTCHA challenge chain registers in a
real application" above): `SlackEventsWebTest` proves it under a `WebApplicationContextRunner` only. If
it does not register in a real application, Slack's requests hit the default JWT chain and get `401` —
Slack then fails the Request URL verification, so the failure is loud, but the feature does not work.
Answer both with one `@SpringBootTest` and, if needed, one fix.

## Spec candidate: request tracing beyond the minimal trace ID (spec 024)

Spec 024 ships only a placeholder: a `TraceIdResolver` interface, a default resolver (valid incoming
`traceparent`, otherwise a random ID) and a filter that puts the ID into a request attribute and the
MDC. Everything else was decided in the spec-024 grill session but deliberately left for its own spec:

- **`traceresponse` header on every response**, successful or not, in the W3C Trace Context Level 2
  draft format `00-<trace-id>-<span-id>-<flags>`. Without a tracer the span ID is 16 random hex
  characters; the flags are taken from the incoming `traceparent`, otherwise `00`. Must be set before
  the response is committed, so streamed responses carry it too.
- **`openelements.tracing.enabled`** — tracing as a feature of its own, independent of
  `openelements.problem-details.enabled`.
- **`openelements.tracing.accept-incoming-traceparent`** (default `true`) — an untrusted client on
  `/api/external/**`, `/mcp` or a public ALTCHA form can choose its own trace ID and make log
  correlation unreliable (no log injection: the ID is validated as 32 hex characters).
- **Micrometer `Tracer` bridge** (`@ConditionalOnClass`) — take the current trace ID from Micrometer
  Tracing when the application has it.
- **CORS documentation** — the library configures no CORS; a browser frontend on another origin can
  only read `traceresponse` if the application sets `Access-Control-Expose-Headers: traceresponse`.

**Context:** Split out of spec 024 (problem details) during its `/grill-me` so that 024 stays
completable; tracing turned out to be general request infrastructure, not part of the error format.

**Prerequisite:** Spec 024 (`TraceIdResolver` and the trace filter).

## Make `openelements.problem-details.type-base` a required property (spec 024)

Spec 024 defaults `type-base` to `https://open-elements.com/problems/spring-services/`. RFC 9457
recommends dereferenceable type URIs, so that default promises pages at an Open Elements address that
do not exist — and an application that does not set its own base publishes its own types
(`…/spring-services/duplicate-contact`) under a domain that will never document them. The clean
variant is a required property without a default: start-up fails until the application sets its own
base.

**Context:** Decided in the spec-024 `/grill-me`: keep the default for now, because removing it is a
breaking change that needs preparation.

**Prerequisite:** Human-readable pages for the library's standard problem types, and a migration note
in the upgrade guide of the release that drops the default.

## Exception→problem-type mapping and a global problem customizer (spec 024)

Spec 024 lets applications produce typed problems by throwing `ProblemException`, by annotating an
exception with `@ResponseStatus`, or by writing their own `@ExceptionHandler` with the
`ProblemFactory`. Two conveniences were left out:

- **Mapping registry** for exceptions the application does not own (e.g.
  `DataIntegrityViolationException` → `conflict`) without writing a handler. Today such an exception
  becomes `500 internal-error` unless the application handles it.
- **Global customizer** that adds members to every problem (e.g. a tenant ID) without replacing the
  whole `ProblemFactory`.

**Context:** Deferred in the spec-024 `/grill-me` — no consumer needs either today.

## Ask the GovStack common-components maintainer to merge the pinned schema (spec 024)

Spec 024's contract test vendors `govstack-openapi-common.yaml` from
`github.com/jeremi/govstack-api-common` at commit `12b9b1acde9bfaa5a77e26380fa8f9e1f29bb28e`. That
commit exists only on the branch `agent/close-component-lint-gaps`, not on `main` — a force-push or a
deleted branch would make the provenance unverifiable. `main` carries a different file with the same
version `0.1.0-draft` that requires `code` and `timestamp`, contradicting API Design Guide §11.2/§11.4.

- Ask for the branch to be merged to `main` (or tagged).
- Optionally propose a standardised form for query/path/header parameter errors to Guide §11.4, which
  today leaves them to `detail` — spec 024 follows that and emits no `errors[]` entry for them.

**Context:** Found while checking the schema's provenance for spec 024.

## Complete `@NullMarked` coverage and evaluate NullAway

All null annotations in the reactor are already JSpecify (`org.jspecify.annotations`); no
`org.springframework.lang` usage remains. But only 8 of 22 `package-info.java` files carry
`@NullMarked`, so most packages still have unspecified nullness. Next steps: `@NullMarked` on every
package, then evaluate NullAway in the build (ideally managed in `java-parent`). Spring Framework 7
annotates its own API with JSpecify, so NullAway would surface Spring's null contracts where the
library implements or calls Spring APIs.

**Context:** Raised by issue #58 ("Null safety") and deliberately left out of the Spring Boot 4
upgrade spec (025) in its `/grill-me`: 2.0 is the platform upgrade only.

## Rotate the encryption key of Slack user tokens (spec 027)

`JdbcSlackUserTokenStore` encrypts tokens with one key (`open-elements.slack.user-authorization.token-encryption-key`).
Changing it makes every stored token unreadable; the tokens are removed on use and every user has to
authorize again. A key id per row and a list of old keys for decryption would allow rotating without
that. Not needed until a consumer has to rotate.

**Context:** Deferred in spec 027 (non-goal "Rotation of the encryption key").

## Success page of the Slack user authorization (spec 027)

The callback ends on a plain-text page ("Slack authorization complete. You can close this window.").
An application may want its own page or a redirect back into Slack (`slack://open`); a
`success-redirect-url` property would cover both.

**Context:** Open question of spec 027.

## Edit the bot's own Slack messages (spec 027)

`SlackService.updateUserMessage` edits messages of users with their token. Editing the bot's own
messages (for example "Working on it…" replaced by the result) needs only the bot token, but
`sendMessage` does not return the `ts` of the message it posted. Return it (binary-incompatible:
`void` → `String`, or a new method) and add `updateMessage(channelId, ts, text)`.

**Context:** Non-goal of spec 027.

## Conflation of pending server events

Issue #70 §3 specifies conflation — "latest messages win; stale messages are dropped rather than
queued" — for the per-connection outbound queue of `spring-services-server-events`. Spec 028 ships
strict FIFO instead: on overflow the queue is cleared and the client gets `oe:reset`.

What is unresolved is the key, and it is not a detail. Conflating by `(type, objectId)` is the
obvious reading, but it is wrong for an event carrying a `delta`, because dropping one loses
information the client cannot recover by refetching a single id — so a delta would have to be exempt,
and then the queue has two kinds of entry with different rules. Worth doing only once there is a
measured case of a slow client burning its queue on redundant signals; until then the reset recovers
correctly and losslessly.

**Context:** Deferred during `/spec-create` for spec 028 (server events transport), as a deliberate
deviation from issue #70 recorded in that spec's *Deviations from the issue* table.

**Prerequisite:** Spec 028 implemented.
