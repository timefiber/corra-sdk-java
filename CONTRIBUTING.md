# Contributing

Thank you for helping with the Corra SDK for Java.

- **Issues**: bugs and feature requests on GitHub Issues. Security problems: never in a public issue — see
  [SECURITY.md](SECURITY.md).
- **Build**: JDK 17 or later for Gradle; `./gradlew build` (tests on Java 17), `./gradlew testJava11 testJava21`
  (the same tests on 11 and 21; toolchains download when missing).
- **Generated code**: clients and models are generated from `contracts/*.yaml` by `codegen/` at build time. Do not
  edit generated sources; change the generator or (through the contract owner) the contract.
- **Pull requests**: one topic each, with tests for the change; CI must be green. Add a line under
  `## [Unreleased]` in `CHANGELOG.md` for anything a user would notice. Public API changes follow Semantic
  Versioning.
- **No secrets or customer data** in code, tests, fixtures or logs: use the neutral placeholders the tests use.
- By contributing you agree your contribution is licensed under the Apache License 2.0 (see `LICENSE`).

Releases: [RELEASING.md](RELEASING.md).
