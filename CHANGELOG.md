# Changelog

All notable changes to the Corra SDK for Java. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.0.0] - 2026-12-16

First public release.

### Changed (contract fixes before release)

- Corra Data Warehouse: a pipeline operation's `result()` is typed (`PipelineOperationResult`: `runId()` for
  `getPipelineRun`, `runtimeRunId()`) and so is `error()` (`code`, `message`).
- Corra Intelligence: `createScheduledAnalysis`, `updateScheduledAnalysis` (needs `version`) and `previewSchedule`
  take typed members (`ScheduleSource`, `ScheduleTiming`, `ScheduleThreshold`, `ScheduleGlobalFilter`); the
  recurrence stays JSON (one of the five recurrence shapes; weekday is 1-7).
- Corra DBaaS: `quotePrice`, `planDatabase`, `planRestore` and `planBackupPolicyChange` are retried like reads.

### Changed (regenerated from the final contracts)
- Contracts: Corra Intelligence c7744e1a (65 operations, 64 available; `ListWorkspaces` planned),
  Corra DBaaS 1.0.0-alpha.33 b25b658 (114, all available), Corra Data Warehouse 272e04b (18, all
  available: sources, files, marts, pipelines and pipeline runs added).
- Exceptions: eight shared categories in `co.timefiber.corra.core.exception`; per-code classes named by
  the table shared with the Python and .NET SDKs (a code colliding with a core name gets the prefix
  `Code`, e.g. `CodeConflictException`, replacing the former product-prefix rule); unknown codes are
  thrown as their status's category. FastAPI request validation is `REQUEST_VALIDATION_FAILED`.
- Retries: base delay 0.5 s; `x-corra-idempotent` operations retried like reads; `IDEMPOTENCY_KEY_IN_USE`
  retried with the same key; a `Retry-After` over 120 s is thrown at once.
- Paginators from `x-corra-pagination` (Corra Intelligence `max_results` / `next_token`).
- Corra DBaaS waiters are generated from `x-corra-waiters`; `waitUntilOperationComplete` is now
  `waitUntilOperationCompleted`, `waitUntilBackupSucceeded` is `waitUntilBackupCompleted`.
- `waitUntilUploadLoaded` ends with a `WaiterFailureException` when the load is held or failed.

### Added (MCP add-on)
- `corra-mcp` (optional artifact in the BOM, Java 17+, on the official MCP Java SDK `io.modelcontextprotocol.sdk`
  2.2.1): connect agents to the Corra Warehouse MCP with OAuth client credentials (`private_key_jwt` signed with JDK
  crypto: `EdDSA`, `ES256`, `RS256`, `PS256`; or mTLS), RFC 9728 / RFC 8414 discovery with `resource` and `issuer`
  checks, a token cache renewed min(60 s, half its life) before expiry with one request at a time, and a `401` replay
  with a new token (`WarehouseMcpAuthorization` plugs into `HttpClientStreamableHttpTransport`).
- `CorraWarehouseMcp`: a typed method per tool (`listDatasets`, `findMetrics`, `getMetricDefinition`, `queryMetric`
  with job polling, `getQueryJob`, `cancelQueryJob`, `runValidatedSql`), `readResource`, `callTool`.
- `WarehouseMcpTools`: tool, resource, prompt and argument names generated at build time from the Warehouse MCP
  catalogue (`contracts/corra-warehouse-mcp-tools-2026-12-16.json`, sha256 in `contracts/SOURCES.md`).
- Settings `CORRA_MCP_WAREHOUSE_URL`, `_CLIENT_ID`, `_PRIVATE_KEY_FILE`, `_SIGNING_ALGORITHM`, `_SCOPE`,
  `_CLIENT_CERT_FILE`, `_CLIENT_CERT_KEY_FILE` and `CORRA_MCP_CAPABILITIES_URL` (also `~/.corra/config` keys and
  `corra.mcp...` system properties), the same as in the Corra SDKs for Python and .NET.
- Errors in the SDK's families: token endpoint refusals (`InvalidClientException`, `UnauthorizedClientException`,
  `InvalidScopeException`, `TemporarilyUnavailableException`, ...), tool denials (`AccessDeniedException`,
  `ThrottlingException` for `budget_reached`) and failures by kind; `McpDiscoveryException`.
- `CapabilitiesMcp`: Corra Capabilities MCP server URLs and OAuth discovery (no headless sign-in: the person
  consents in Corra Data Warehouse).
- Developer guide sample `mcp-warehouse-java` (run against an in-process Warehouse MCP).

### Added
- `responseMetadata()`: `idempotencyReplayed()`, `rateLimit()`, `deprecation()`; deprecation WARN once per
  client and operation on `co.timefiber.corra.deprecation`.
- `getCallerIdentity()` on every client.
- Corra DBaaS `deliverDatabaseUserCredentialPassword(...)`: sealed password delivery (JWE
  ECDH-ES+A256KW / A256GCM, JDK only) returning a masked `SecretString`.
- RFC 9457 fields on exceptions: `errors()`, `retryable()`, `retryAfterSeconds()`, `requiredPermission()`.
- Waiters `waitUntilUploadCompleted`, `waitUntilPipelineRunComplete`, `waitUntilScheduledAnalysisRunComplete`.
- `CORRA_ENABLE_PLANNED_OPERATIONS` / `enable_planned_operations`.

### Added (first build)
- `corra-sdk-bom`, `corra-core`, and one client per Corra product: `IntelligenceClient`
  (`intelligence`), `DataWarehouseClient` (`datawarehouse`), `DbaasClient` (`dbaas`), generated from
  the products' public OpenAPI 3.1 contracts dated 2026-12-16.
- Default credentials chain (system properties, `CORRA_ACCESS_KEY_ID` / `CORRA_SECRET_ACCESS_KEY`,
  `~/.corra/credentials` profiles) and cell resolution (`CORRA_REGION`, `~/.corra/config`).
- OAuth 2.0 client-credentials token exchange per product resource, cached and renewed 60 seconds
  before expiry and once after a 401.
- Retries with full-jitter exponential back-off honouring `Retry-After`; idempotency keys on every
  call that changes something; attempt and call timeouts.
- Typed exceptions per error code with the request id; `OperationNotAvailableException` for planned
  operations.
- Paginators (`...Paginator(...)`, `.items()`) and waiters (`waiter().waitUntil...`).
- `FileDropTransferManager`: parallel 8 MiB parts with SHA-256, progress listeners, checkpoint
  files and resume.
- SLF4J logging with secret redaction; user agent `corra-sdk-java/<version> ...`.
- Release automation: GitHub Actions CI (Java 11, 17, 21) and a tag-driven release to Maven Central through
  the Central Portal (signed artifacts, sources and javadoc jars, build provenance attestations, GitHub
  release); complete POM metadata (licence, developers, SCM, issue tracker); Gradle 9.6.

[Unreleased]: https://github.com/timefiber/corra-sdk-java/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/timefiber/corra-sdk-java/releases/tag/v1.0.0
