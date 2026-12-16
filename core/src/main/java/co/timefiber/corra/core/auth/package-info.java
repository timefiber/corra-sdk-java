/**
 * Credentials: Corra account access keys and where the SDK finds them.
 *
 * <p>An access key (an access key ID {@code CAK...} and a secret access key) is created in Corra
 * home (Corra account, Organisation, Access keys). The SDK exchanges it at the cell's Corra account
 * token endpoint for a short-lived bearer token per product (OAuth 2.0 client credentials) and
 * renews the token before it expires. {@link co.timefiber.corra.core.auth.DefaultCredentialsProvider}
 * looks in system properties, then environment variables, then {@code ~/.corra/credentials}.
 */
package co.timefiber.corra.core.auth;
