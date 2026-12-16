# Releasing the Corra SDK for Java

Releases go to **Maven Central** through the **Central Portal** (central.sonatype.com), group
`co.timefiber.corra` under the verified namespace `co.timefiber`. Artifacts: `corra-sdk-bom`, `corra-core`,
`intelligence`, `datawarehouse`, `dbaas` (each with sources and javadoc jars, POM, Gradle module metadata and
OpenPGP signatures). Everything is built and published by GitHub Actions from a tag; nobody publishes from a laptop.

Source repository: https://github.com/timefiber/corra-sdk-java. It is set once, as `corraRepoUrl` in
`gradle.properties` (POM `<scm>` and `<issueManagement>`); the other mentions (README, CHANGELOG links, this file)
are found with `git grep corra-sdk-java`.

## One-time setup (owner)

1. Central Portal account; namespace `co.timefiber` verified (DNS TXT record on timefiber.co).
2. A user token (central.sonatype.com > View Account > Generate User Token).
3. An OpenPGP signing key made by the owner (RSA 4096 or Ed25519, with an expiry), public key sent to
   `keys.openpgp.org` (and `keyserver.ubuntu.com`); Maven Central checks signatures against public keyservers.
4. GitHub environment **`maven-central`** on the repository (required reviewer recommended; deployment branches
   and tags limited to `v*` tags) with secrets:

   | Secret | Value |
   |---|---|
   | `MAVEN_CENTRAL_USERNAME` | user token name |
   | `MAVEN_CENTRAL_PASSWORD` | user token password |
   | `SIGNING_KEY` | `gpg --armor --export-secret-keys <KEYID>` (the whole ASCII block) |
   | `SIGNING_KEY_PASSWORD` | the key's passphrase |

   Optional repository variable `MAVEN_CENTRAL_AUTOMATIC_PUBLISHING=true` (see step 5 below).
5. Protect tags `v*` (repository rules: only maintainers create them).

## Release steps

1. On `main`, with CI green:
   - set `version=X.Y.Z` in `gradle.properties` (Semantic Versioning: a breaking change is a new major);
   - in `CHANGELOG.md` move the `[Unreleased]` notes into `## [X.Y.Z] - YYYY-MM-DD` (today's date; the release
     workflow refuses an undated section) and add the compare/tag links at the bottom;
   - commit: `Release X.Y.Z`.
2. Tag and push: `git tag -s vX.Y.Z -m "Corra SDK for Java X.Y.Z" && git push origin vX.Y.Z`
   (the tag must be exactly `v` + the version).
3. The **Release** workflow (`.github/workflows/release.yml`) then:
   1. `verify`: tag == `version`, dated changelog section, `build testJava11 testJava21 aggregateJavadoc`
      on Java 11, 17 and 21 (no shared build cache);
   2. `publish` (environment `maven-central`, waits for its reviewer): signs with the in-memory key, runs
      `publishToMavenCentral` (com.vanniktech.maven.publish 0.37: one deployment bundle uploaded to the Central
      Portal, waits until it is **VALIDATED**), keeps the same signed files in `build/repo`, attests their build
      provenance (`actions/attest-build-provenance`, verify with
      `gh attestation verify <jar> --repo timefiber/corra-sdk-java`);
   3. `github-release`: creates the GitHub release `vX.Y.Z` with the changelog section as notes and the
      jars, POMs and signatures attached.
4. **Publish in the Central Portal** (default, and for the first release always): central.sonatype.com >
   Publishing > Deployments > the `VALIDATED` deployment > check the five components > **Publish**. Files reach
   `repo1.maven.org` in about 15-30 minutes, search later. With `MAVEN_CENTRAL_AUTOMATIC_PUBLISHING=true` the
   workflow publishes on its own once validated (use it after a manual first release went well).
5. Check: `https://repo1.maven.org/maven2/co/timefiber/corra/corra-core/X.Y.Z/`; a scratch project with the
   BOM resolves; the docs site's Java install snippet shows X.Y.Z.
6. Open the next `## [Unreleased]` section.

Local dry run (no secrets): `./gradlew publishAllPublicationsToLocalRepository` writes `build/repo/` (unsigned).

## When something goes wrong

- **Fails before the Portal shows the deployment, or it is `FAILED`**: fix on `main`, delete the tag
  (`git push --delete origin vX.Y.Z; git tag -d vX.Y.Z`) and tag again. Drop a failed deployment in the Portal.
- **`VALIDATED` but wrong**: **Drop** it in the Portal instead of publishing; fix, re-tag.
- **Published by mistake**: Maven Central is immutable — a published version can never be deleted or replaced.
  Release `X.Y.(Z+1)` with the fix, mark the GitHub release of the bad version as such, say so in the changelog
  ("do not use X.Y.Z"), and for a security issue publish a GitHub security advisory. Never reuse a version number.
- **Signing key compromised or expired**: revoke it on the keyservers, make a new key, replace `SIGNING_KEY` /
  `SIGNING_KEY_PASSWORD`; already published signatures stay valid for their files.
- **Token leaked**: revoke the user token in the Portal (View Account), generate a new one, update the secrets.
