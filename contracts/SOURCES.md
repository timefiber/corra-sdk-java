# Contracts

The service clients are generated from these OpenAPI 3.1 contracts (copied verbatim; do not edit here).
They are the FINAL contracts of the sdkregen round (2026-12-16).

| File | Source repo, branch, commit (path `public-api/openapi/`) | sha256 |
|---|---|---|
| corra-intelligence-2026-12-16.yaml | tf-corra-api c72b4433 | 7d218a0a32c02cd94246a360ef5bcf98107bc861b5eaa3719a58bd5f623ff214 |
| corra-dbaas-2026-12-16.yaml | tf-corra-dbaas-api cea4500 (1.0.0-alpha.33) | fe43e8fcaa2436d90951980fee9570b417391fcd64fe5fe48cbdf0d78db05a31 |
| corra-datawarehouse-2026-12-16.yaml | tf-corra-warehouse cfbf67b | ced6396c090cfd086802dc1dab19cbc5546db6e11e5f5ca5ef3c86f28275efca |

`error-names.json` is the canonical per-code exception table shared by the Corra SDKs for Python, Java and
.NET (made by an internal tool from the contracts above). The generator reads it;
`testdata/error-names.json` is the test fixture copy the tests compare the generated map with.

To update: copy the new file here, change the `contract` path in the service's `build.gradle.kts`, regenerate
`error-names.json` with the other SDKs, run `./gradlew build`, and record the change in CHANGELOG.md.
