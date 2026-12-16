# Security

## Reporting a vulnerability

Please report security issues in the Corra SDK for Java privately: use GitHub's **Report a vulnerability**
(Security > Advisories) on https://github.com/timefiber/corra-sdk-java, or Timefiber support
(https://timefiber.co/contact, subject "Security: Corra SDK for Java"). Do not open a public issue.
Include the SDK version, the Java version and the steps to reproduce. We acknowledge reports within
two working days.

## How the SDK handles credentials

- The secret access key is sent only to the Corra account token endpoint of the cell, over HTTPS,
  with HTTP Basic client authentication. Product APIs receive only short-lived bearer tokens
  (15 minutes), one per product.
- The SDK never logs credentials, tokens or passwords: every log message and error message passes
  through a redactor. `CorraCredentials.toString()` hides the secret. Models whose fields carry
  secrets hide them in `toString()`.
- Endpoints must use HTTPS (plain HTTP is accepted only for `localhost`, for tests). The SDK's HTTP
  client does not follow redirects, so a token is never forwarded to another host.
- Upload checkpoint files hold the upload id, the file path and part numbers, never credentials.

## Recommendations

- Give each program its own access key with only the roles and constraints it needs (for a file
  drop: the Data Warehouse role File uploader, limited to its folders).
- Keep `~/.corra/credentials` readable only by its owner (`chmod 600`), or use environment variables
  from your secret store. Never commit keys.
- Rotate keys before they expire (two active keys per name allow rotation without downtime) and
  revoke keys you no longer use.

## Supported versions

The latest minor release of the current major version receives security fixes.

| Version | Supported |
|---|---|
| 1.x | yes |

## Verifying a release

Every artifact on Maven Central is signed with Timefiber's OpenPGP release key and has a GitHub build
provenance attestation: `gh attestation verify <file>.jar --repo timefiber/corra-sdk-java`.
