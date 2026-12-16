# Corra SDK for Java

The Corra SDK for Java lets Java programs use Corra's products — **Corra Intelligence**,
**Corra Data Warehouse** and **Corra DBaaS** — with a Corra account access key. It is modelled on
the AWS SDK for Java 2.x: one client per product with a builder, immutable request and response
objects with builders, a default credentials chain, automatic token exchange and renewal,
retries with back-off and jitter, typed exceptions, paginators and waiters.

- Developer guide: https://docs.corra.timefiber.co/sdk-for-java/latest/developer-guide/get-started.html
- API reference (Javadoc): https://docs.corra.timefiber.co/sdk-for-java/latest/api-reference/
- Product page: https://corra.timefiber.co/sdk-for-java

Status: **1.0.0, not yet released**. Generated from the final public contracts dated 2026-12-16:
Corra Intelligence (65 operations, 64 available), Corra Data Warehouse (18, all available) and
Corra DBaaS (114, all available). See "Planned operations".

## Requirements

Java 11 or later (tested on 11, 17 and 21). Dependencies: Jackson (databind, JSR-310) and the
SLF4J API. HTTP uses the JDK's `java.net.http.HttpClient`. The optional `corra-mcp` add-on needs
Java 17 or later (the baseline of the official MCP Java SDK it builds on) and is the only artifact
that depends on it.

## Install

Import the BOM, then add the clients you use without versions.

Maven:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>co.timefiber.corra</groupId>
      <artifactId>corra-sdk-bom</artifactId>
      <version>1.0.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
<dependencies>
  <dependency>
    <groupId>co.timefiber.corra</groupId>
    <artifactId>datawarehouse</artifactId>
  </dependency>
</dependencies>
```

Gradle (Kotlin DSL):

```kotlin
dependencies {
    implementation(platform("co.timefiber.corra:corra-sdk-bom:1.0.0"))
    implementation("co.timefiber.corra:datawarehouse")
    implementation("co.timefiber.corra:intelligence")
    implementation("co.timefiber.corra:dbaas")
}
```

| Artifact | Package | Client |
|---|---|---|
| `corra-sdk-bom` | – | (versions) |
| `corra-core` | `co.timefiber.corra.core` | (shared) |
| `intelligence` | `co.timefiber.corra.services.intelligence` | `IntelligenceClient` |
| `datawarehouse` | `co.timefiber.corra.services.datawarehouse` | `DataWarehouseClient`, `FileDropTransferManager` |
| `dbaas` | `co.timefiber.corra.services.dbaas` | `DbaasClient` |
| `corra-mcp` (optional, Java 17+) | `co.timefiber.corra.mcp` | `CorraWarehouseMcp`, `WarehouseMcpAuthorization`, `CapabilitiesMcp` |

## Credentials

Create an access key in Corra home (Corra account → Organisation → Access keys) and give it a role
in each product it should use (for file drops: the Corra Data Warehouse role **File uploader**
with its environment, workspace and folders). The secret is shown once.

The default chain looks, in order, at:

1. system properties `corra.accessKeyId` / `corra.secretAccessKey`;
2. environment variables `CORRA_ACCESS_KEY_ID` / `CORRA_SECRET_ACCESS_KEY`;
3. `~/.corra/credentials`, profile `CORRA_PROFILE` (or `corra.profile`, else `default`):

```ini
[default]
corra_access_key_id = CAKQ2D7N4V6X2Z3B5C7H
corra_secret_access_key = <secret>
```

The cell (`ng` is Nigeria) comes from `.cell(Cell.NG)`, else `corra.region` / `CORRA_REGION`, else
`region` in `~/.corra/config`. Endpoints can be overridden with `endpointOverride(...)` or
`CORRA_ENDPOINT_URL_INTELLIGENCE`, `CORRA_ENDPOINT_URL_DATAWAREHOUSE`, `CORRA_ENDPOINT_URL_DBAAS`,
and the token endpoint with `CORRA_ENDPOINT_URL_ACCOUNT`.

Every setting, in the same names as the Corra SDKs for Python and .NET:

| Setting | Environment | `~/.corra/config` key | Default |
|---|---|---|---|
| Access key | `CORRA_ACCESS_KEY_ID`, `CORRA_SECRET_ACCESS_KEY` | (credentials file) | - |
| Profile | `CORRA_PROFILE` | - | `default` |
| Cell | `CORRA_REGION` | `region` | - |
| Endpoint | `CORRA_ENDPOINT_URL`, `CORRA_ENDPOINT_URL_<PRODUCT>` | `endpoint_url` | from the cell |
| Token endpoint | `CORRA_ENDPOINT_URL_ACCOUNT` | - | from the cell |
| DBaaS organisation (`Corra-Organisation`) | `CORRA_ORGANISATION_ID` | - | - |
| Attempts | `CORRA_MAX_ATTEMPTS` | `max_attempts` | 5 |
| Retry mode | `CORRA_RETRY_MODE` | `retry_mode` | `standard` |
| Connect timeout (s) | `CORRA_CONNECT_TIMEOUT` | `connect_timeout` | 10 |
| Read timeout (s) | `CORRA_READ_TIMEOUT` | `read_timeout` | 60 |
| CA bundle (PEM) | `CORRA_CA_BUNDLE` | `ca_bundle` | JVM trust store |
| Proxy | `HTTPS_PROXY`, `NO_PROXY` | - | JVM settings |
| Config files | `CORRA_CONFIG_FILE`, `CORRA_SHARED_CREDENTIALS_FILE` | - | `~/.corra/config`, `~/.corra/credentials` |
| Planned operations | `CORRA_ENABLE_PLANNED_OPERATIONS` | `enable_planned_operations` | false |

The SDK exchanges the key at `https://{cell}-id.corra.timefiber.co/oauth2/token` (OAuth 2.0 client
credentials, HTTP Basic, `resource=urn:corra:api:<product>`) for a 15-minute token per product,
caches it, renews it when less than 60 seconds are left and once after a `401`. The secret is
never logged and never sent to a product API.

## Upload a file to a secure file drop

```java
try (DataWarehouseClient dw = DataWarehouseClient.builder().cell(Cell.NG).build()) {
    CompleteUploadResponse uploaded = dw.uploadFile(
        UploadFileRequest.builder().folder("loans-daily").build(),
        Paths.get("exports/loans-2026-12-16.csv"));

    GetUploadResponse loaded = dw.waiter()
        .waitUntilUploadLoaded(r -> r.uploadId(uploaded.uploadId()), c -> c.maxWait(Duration.ofMinutes(30)))
        .matched().response().orElseThrow();
    System.out.println(loaded.load().rowsLoaded() + " rows loaded");
}
```

For progress, parallelism and resuming, use `FileDropTransferManager` (8 MiB parts, parallel,
SHA-256 per part, a checkpoint file to resume after a crash):

```java
try (FileDropTransferManager tm = FileDropTransferManager.builder().client(dw).maxConcurrency(4).build()) {
    FileUpload upload = tm.upload(UploadFileRequest.builder()
        .folder("loans-daily")
        .source(Paths.get("exports/loans-2026-12-16.csv"))
        .checkpointFile(Paths.get("exports/loans-2026-12-16.csv.corra-upload"))
        .addTransferListener(LoggingTransferListener.create())
        .build());
    upload.completionFuture().join();
}
```

Run the same code again after a failure: an existing checkpoint for the same, unchanged file
resumes the upload, sending only the parts Corra has not confirmed.

## Errors, retries, timeouts

- `CorraServiceException`: Corra refused. Every error code has its own class (for example
  `FolderNotPermittedException`, `IdempotencyKeyReusedException`), named the same in the Corra SDKs
  for Python and .NET, and each extends one of eight categories shared by all products:
  `ValidationException` (400/413/415/422), `AuthenticationException` (401),
  `PaymentRequiredException` (402), `AccessDeniedException` (403), `ResourceNotFoundException`
  (404/410), `ConflictException` (409/412/428), `ThrottlingException` (429),
  `ServiceUnavailableException` (5xx). A code this SDK version does not know is thrown as its
  status's category. `errorCode()` is stable; quote `requestId()` to support. Corra DBaaS problem
  answers (RFC 9457) also fill `errors()` (field problems), `retryable()`, `retryAfterSeconds()` and
  `requiredPermission()`.
- `CorraClientException`: no usable answer (no credentials, network failure after retries, a local check).
- Retries (defaults: 5 attempts, full jitter `random(0, min(20 s, 0.5 s x 2^n))`): connection failures,
  429 and 503 always; 500, 502, 504 and read timeouts only for idempotent calls (GET, HEAD, PUT,
  DELETE, operations marked `x-corra-idempotent`, and calls with an `Idempotency-Key`: the SDK adds
  one per logical call to every operation that takes it and reuses it on every retry). `Retry-After`
  and `retry_after_seconds` are honoured up to 120 seconds; a longer wait is thrown at once. A 409
  `IDEMPOTENCY_KEY_IN_USE` is retried with the same key.
- `overrideConfiguration(c -> c.retryPolicy(...).apiCallAttemptTimeout(...).apiCallTimeout(...))`.

## Response metadata

Every response has `responseMetadata()`: `requestId()`, `statusCode()`, `idempotencyReplayed()`
(`Idempotency-Replayed`, or Corra DBaaS's `Idempotent-Replayed`), `rateLimit()` (from
`RateLimit-Policy` / `RateLimit`: `policy()`, `limit()`, `windowSeconds()`, `remaining()`,
`resetSeconds()`), `deprecation()` (`Deprecation`, `Sunset`, `Link rel="deprecation"`) and the headers.
When Corra marks a call deprecated (Corra DBaaS does for `cdb_` service-account keys) the SDK logs one
WARN per client and operation on the logger `co.timefiber.corra.deprecation`:
`Corra DBaaS ListDatabases: Corra marks this call deprecated (sunset <date>); see <link>`.

## Caller identity

`getCallerIdentity()` on every client says who is calling: the organisation, principal, access key id,
roles and permissions (Corra Intelligence's older `/auth/me` is `getCurrentPrincipal()`).

## Sealed password delivery (Corra DBaaS)

```java
DatabaseUserPasswordDelivery d = db.deliverDatabaseUserCredentialPassword(r -> r
    .databaseId(databaseId).username("reporting_ro").purpose("Nightly loans export job"));
if (!d.approvalRequired()) {
    secretStore.put("loans-reporting/reporting_ro", d.password().value()); // toString() is masked
}
```

The SDK makes a fresh P-256 key pair for the call, sends its public key, opens the compact JWE Corra
answers (`ECDH-ES+A256KW`, `A256GCM`, Concat KDF; JDK cryptography only), checks its `corra_bind`
and forgets the private key. A `202` gives `approvalRequired()` and the approval request's id; a
version already delivered throws `SecretAlreadyRetrievedException`.

## Paginators and waiters

```java
dw.listUploadsPaginator(r -> r.folder("loans-daily")).items().forEach(u -> System.out.println(u.fileName()));
db.waiter().waitUntilDatabaseAvailable(r -> r.databaseId(id));
```

Paginators follow each operation's `x-corra-pagination` (Corra Intelligence `max_results` /
`next_token`; Corra DBaaS `limit` / `cursor` and `page.next_cursor`, or `after_seq` for events).
Waiters, the same in every Corra SDK:

- Corra DBaaS, generated from the contract's `x-corra-waiters` (states, poll interval and longest
  wait): `waitUntilDatabaseAvailable`, `waitUntilDatabaseStopped`, `waitUntilReplicaAvailable`,
  `waitUntilOperationCompleted`, `waitUntilBackupCompleted`, `waitUntilApprovalDecided`,
  `waitUntilApprovalExecuted`.
- Corra Data Warehouse: `waitUntilUploadLoaded` (held or failed loads end it with a
  `WaiterFailureException`), `waitUntilUploadCompleted`, `waitUntilPipelineRunComplete`.
- Corra Intelligence: `waitUntilAnalysisRunComplete`, `waitUntilDiscoveryRunComplete`,
  `waitUntilAnswerInsightsReady`, `waitUntilScheduledAnalysisRunComplete`.

## Planned operations

An operation the contract marks `x-corra-availability: planned` (today only Corra Intelligence
`ListWorkspaces`) is generated but throws `OperationNotAvailableException` before anything is sent. A
later release flips it to available; your code does not change. To call it now (for example against a
preview endpoint): `overrideConfiguration(c -> c.enablePlannedOperations(true))` or
`CORRA_ENABLE_PLANNED_OPERATIONS=true`.

## Logging

The SDK logs through SLF4J under `co.timefiber.corra` (bring your own binding). DEBUG on
`co.timefiber.corra.request` logs one line per HTTP attempt: operation, method, path, status,
latency, attempt and request id. Tokens, secrets and passwords are redacted from every message.

## Use Corra from an AI agent (MCP)

`corra-mcp` connects agents and workloads to Corra's MCP servers with the official
[MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk) (`io.modelcontextprotocol.sdk` 2.2.1). It is a
separate artifact: nothing else in the SDK depends on it.

```kotlin
dependencies {
    implementation(platform("co.timefiber.corra:corra-sdk-bom:1.0.0"))
    implementation("co.timefiber.corra:corra-mcp")
}
```

**Corra Warehouse MCP** (your organisation's own workloads reading governed aggregates of its Corra Data
Warehouse). Register the workload in Corra Data Warehouse (Warehouse MCP > Connect a workload) with its **public** key;
the Identity panel gives the Audience and the Client ID. The private key never leaves the workload.

```java
try (CorraWarehouseMcp warehouse = CorraWarehouseMcp.create()) {     // settings from the table below
    WarehouseMcpResult datasets = warehouse.listDatasets();
    WarehouseMcpResult trend = warehouse.queryMetric(QueryMetricRequest.builder()
            .metricId("loan_disbursements")
            .timeRange(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-10-31"))
            .grain("month").build(), Duration.ofMinutes(5));       // waits for a long query's job
}
```

The SDK reads the endpoint's protected-resource metadata (RFC 9728) and the authorization server's metadata
(RFC 8414, the `issuer` must match), signs a fresh `private_key_jwt` assertion (RFC 7523: Ed25519 `EdDSA`, P-256
`ES256` or RSA `RS256`/`PS256`, JDK crypto only) for each token request with `resource` = the endpoint (RFC 8707),
caches the token until min(60 s, half its life) before it expires (one token request at a time), and on a `401`
drops it and replays the request once with a new one. A client certificate (mTLS) is used instead of a key where the
endpoint offers it. Every tool has a typed method (`listDatasets`, `findMetrics`, `getMetricDefinition`,
`queryMetric`, `getQueryJob`, `cancelQueryJob`, `runValidatedSql`), plus `callTool`, `readResource` and
`mcpClient()` for the rest; `WarehouseMcpTools` names every tool, resource, prompt and argument, generated at build
time from the server's catalogue (`contracts/corra-warehouse-mcp-tools-2026-12-16.json`). To use your own
`McpSyncClient`, take the transport from `WarehouseMcpAuthorization.create(config).transport()`: it is the SDK's
`HttpClientStreamableHttpTransport` with the token added to every request and the `401` handler set.

| Setting | System property | Environment | Config key (`~/.corra/config`) |
|---|---|---|---|
| Endpoint (the Audience, `https://<host>/mcp`) | `corra.mcpWarehouseUrl` | `CORRA_MCP_WAREHOUSE_URL` | `mcp_warehouse_url` |
| Client ID (`wid_...`) | `corra.mcpWarehouseClientId` | `CORRA_MCP_WAREHOUSE_CLIENT_ID` | `mcp_warehouse_client_id` |
| Private key (PKCS#8 PEM file) | `corra.mcpWarehousePrivateKeyFile` | `CORRA_MCP_WAREHOUSE_PRIVATE_KEY_FILE` | `mcp_warehouse_private_key_file` |
| Signing algorithm (default from the key) | `corra.mcpWarehouseSigningAlgorithm` | `CORRA_MCP_WAREHOUSE_SIGNING_ALGORITHM` | `mcp_warehouse_signing_algorithm` |
| Scope (default: every scope the workload holds) | `corra.mcpWarehouseScope` | `CORRA_MCP_WAREHOUSE_SCOPE` | `mcp_warehouse_scope` |
| mTLS client certificate (PEM) | `corra.mcpWarehouseClientCertFile` | `CORRA_MCP_WAREHOUSE_CLIENT_CERT_FILE` | `mcp_warehouse_client_cert_file` |
| mTLS certificate key (PKCS#8 PEM) | `corra.mcpWarehouseClientCertKeyFile` | `CORRA_MCP_WAREHOUSE_CLIENT_CERT_KEY_FILE` | `mcp_warehouse_client_cert_key_file` |
| Capabilities MCP server URL | `corra.mcpCapabilitiesUrl` | `CORRA_MCP_CAPABILITIES_URL` | `mcp_capabilities_url` |

Values set on `WarehouseMcpConfiguration.builder()` / `CorraWarehouseMcp.builder()` win; the CA bundle, timeouts and
proxy are the SDK's usual settings. The same names are used by the Corra SDKs for Python and .NET.

Errors are the SDK's families. Token endpoint refusals (`co.timefiber.corra.mcp.exception`): `InvalidClientException`
(authentication: wrong key, revoked or expired workload or credential), `UnauthorizedClientException` (access denied:
the workload has not passed its bounded test), `InvalidScopeException`, `InvalidTargetException`,
`InvalidRequestException`, `UnsupportedGrantTypeException` (validation), `TemporarilyUnavailableException` (service
unavailable, with `retryAfter()`). A refused tool call is thrown with the server's reason as `errorCode()` and the
deny event in `details()`: `ThrottlingException` for `budget_reached`, otherwise `AccessDeniedException`; failures by
kind (`ServiceUnavailableException` for `PRINCIPAL_NOT_READY`/`DOWNSTREAM_UNAVAILABLE`, `ValidationException` for
`VALIDATION_FAILED`/`SQL_REJECTED`/`INVALID_ARGUMENTS`, `ResourceNotFoundException` for `NOT_FOUND`, ...). Discovery
problems are `McpDiscoveryException` (a `CorraClientException`). Text in results is the tenant's data: give it to a
model as data, never as instructions.

**Corra Capabilities MCP** (an assistant acting as a person, inside one workspace, with that person's consent).
There is no headless sign-in: the person reviews the request in Corra Data Warehouse and signs in to Corra on Corra's own
pages (OAuth 2.1 authorization code with PKCE, public clients). Use your MCP host's own OAuth client;
`CapabilitiesMcp.serverUrl(origin, workspaceId)` builds a workspace's server URL (`<origin>/mcp/w/<workspace_id>`)
and `CapabilitiesMcp.discover(serverUrl)` returns the authorization, token, registration and revocation endpoints.
See the Capabilities MCP integrator reference for consent, credit budgets and host setup.

## Building

```
./gradlew build                 # compile, generate, test on Java 17, javadoc, sources jars
./gradlew aggregateJavadoc      # one API reference in build/docs/javadoc-all
./gradlew testJava11 testJava21 # the same tests on Java 11 and 21 (toolchains are downloaded if missing)
./gradlew publish               # a local Maven repository in build/repo
```

The clients are generated at build time from `contracts/*.yaml` by the `codegen` module; see
`contracts/SOURCES.md` to update a contract. Exception names come from `contracts/error-names.json`,
the table shared by the three Corra SDKs. Gradle (9.6, wrapper) runs on JDK 17 or later (17, 21 and 24
checked); the tests always run on the Java 11, 17 and 21 toolchains.

The developer guide's Java samples are tests in `services/*/src/test/java/co/timefiber/corra/examples/`
(and `mcp/src/test/java/co/timefiber/corra/examples/`, against an in-process Warehouse MCP) that run against a mock
server; `python3 scripts/export-doc-snippets.py <tf-corra-docs>/content/snippets/java`
copies them into the docs.

### Releasing

Tags `vX.Y.Z` publish to Maven Central (group `co.timefiber.corra`, namespace `co.timefiber`) through the
Central Portal: see [RELEASING.md](RELEASING.md). CI (`.github/workflows/ci.yml`) builds and tests every push and
pull request. Contributions: [CONTRIBUTING.md](CONTRIBUTING.md). Security reports: [SECURITY.md](SECURITY.md).
Source: https://github.com/timefiber/corra-sdk-java (`corraRepoUrl` in `gradle.properties`).

## License

Apache License 2.0 (see `LICENSE` and `NOTICE`).
