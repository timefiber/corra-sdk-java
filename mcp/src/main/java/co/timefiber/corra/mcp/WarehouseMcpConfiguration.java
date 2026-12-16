package co.timefiber.corra.mcp;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.ClientSettings;
import co.timefiber.corra.core.internal.SystemSettings;
import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;

/**
 * Where a workload reaches the Corra Warehouse MCP and how it proves who it is: the values Corra Data Warehouse's
 * <b>Identity</b> panel shows (the Audience, the Client ID) and the workload's own private key or client certificate.
 *
 * <p>Each value set on the builder wins; anything left unset is read from the JVM system property
 * ({@code corra.mcpWarehouseUrl}, ...), the environment, then the active
 * profile of {@code ~/.corra/config} ({@code CORRA_CONFIG_FILE}, {@code CORRA_PROFILE}; an {@code mcp =} sub-section
 * first, then the profile's own keys):
 *
 * <table>
 * <caption>Settings</caption>
 * <tr><th>Setting</th><th>Environment</th><th>Config key</th></tr>
 * <tr><td>endpoint (the Audience, {@code https://<host>/mcp})</td><td>CORRA_MCP_WAREHOUSE_URL</td><td>mcp_warehouse_url</td></tr>
 * <tr><td>client ID ({@code wid_...})</td><td>CORRA_MCP_WAREHOUSE_CLIENT_ID</td><td>mcp_warehouse_client_id</td></tr>
 * <tr><td>private key (PKCS#8 PEM file)</td><td>CORRA_MCP_WAREHOUSE_PRIVATE_KEY_FILE</td><td>mcp_warehouse_private_key_file</td></tr>
 * <tr><td>signing algorithm</td><td>CORRA_MCP_WAREHOUSE_SIGNING_ALGORITHM</td><td>mcp_warehouse_signing_algorithm</td></tr>
 * <tr><td>scope</td><td>CORRA_MCP_WAREHOUSE_SCOPE</td><td>mcp_warehouse_scope</td></tr>
 * <tr><td>mTLS client certificate (PEM file)</td><td>CORRA_MCP_WAREHOUSE_CLIENT_CERT_FILE</td><td>mcp_warehouse_client_cert_file</td></tr>
 * <tr><td>mTLS certificate key (PKCS#8 PEM file)</td><td>CORRA_MCP_WAREHOUSE_CLIENT_CERT_KEY_FILE</td><td>mcp_warehouse_client_cert_key_file</td></tr>
 * </table>
 *
 * <p>The CA bundle ({@code CORRA_CA_BUNDLE}), connect and read timeouts ({@code CORRA_CONNECT_TIMEOUT},
 * {@code CORRA_READ_TIMEOUT}) and proxy ({@code HTTPS_PROXY}) are the SDK's usual settings. With a private key the
 * workload authenticates with {@code private_key_jwt}; with a client certificate and no private key, with mTLS.
 */
public final class WarehouseMcpConfiguration {
    /** The environment variable of the endpoint. */
    public static final String ENV_URL = "CORRA_MCP_WAREHOUSE_URL";
    /** The environment variable of the client ID. */
    public static final String ENV_CLIENT_ID = "CORRA_MCP_WAREHOUSE_CLIENT_ID";
    /** The environment variable of the private key file. */
    public static final String ENV_PRIVATE_KEY_FILE = "CORRA_MCP_WAREHOUSE_PRIVATE_KEY_FILE";
    /** The environment variable of the signing algorithm. */
    public static final String ENV_SIGNING_ALGORITHM = "CORRA_MCP_WAREHOUSE_SIGNING_ALGORITHM";
    /** The environment variable of the scope. */
    public static final String ENV_SCOPE = "CORRA_MCP_WAREHOUSE_SCOPE";
    /** The environment variable of the mTLS client certificate file. */
    public static final String ENV_CLIENT_CERT_FILE = "CORRA_MCP_WAREHOUSE_CLIENT_CERT_FILE";
    /** The environment variable of the mTLS certificate key file. */
    public static final String ENV_CLIENT_CERT_KEY_FILE = "CORRA_MCP_WAREHOUSE_CLIENT_CERT_KEY_FILE";
    /** The environment variable of the Capabilities MCP server URL. */
    public static final String ENV_CAPABILITIES_URL = "CORRA_MCP_CAPABILITIES_URL";

    private final URI endpoint;
    private final String clientId;
    private final Path privateKeyFile;
    private final String privateKeyPem;
    private final String signingAlgorithm;
    private final String scope;
    private final Path clientCertificateFile;
    private final Path clientCertificateKeyFile;
    private final Path caBundle;
    private final Duration connectTimeout;
    private final Duration readTimeout;

    private WarehouseMcpConfiguration(Builder b, ClientSettings s, SystemSettings sys) {
        String url = b.endpoint != null ? b.endpoint.toString() : get(s, ENV_URL, "mcp_warehouse_url");
        if (url == null) {
            throw new CorraClientException("No Warehouse MCP endpoint: set " + ENV_URL + " (or mcp_warehouse_url in ~/.corra/config, "
                    + "or endpoint(...) on the builder) to the workload's Audience, https://<host>/mcp.");
        }
        this.endpoint = McpDiscovery.checkedUrl(url, "Warehouse MCP endpoint");
        this.clientId = b.clientId != null ? b.clientId : get(s, ENV_CLIENT_ID, "mcp_warehouse_client_id");
        if (this.clientId == null) {
            throw new CorraClientException("No Warehouse MCP client ID: set " + ENV_CLIENT_ID
                    + " (or mcp_warehouse_client_id) to the workload's Client ID (wid_...).");
        }
        this.privateKeyPem = b.privateKeyPem;
        this.privateKeyFile = b.privateKeyFile != null ? b.privateKeyFile
                : b.privateKeyPem != null ? null : path(sys, get(s, ENV_PRIVATE_KEY_FILE, "mcp_warehouse_private_key_file"));
        this.signingAlgorithm = b.signingAlgorithm != null ? b.signingAlgorithm
                : get(s, ENV_SIGNING_ALGORITHM, "mcp_warehouse_signing_algorithm");
        this.scope = b.scope != null ? b.scope : get(s, ENV_SCOPE, "mcp_warehouse_scope");
        this.clientCertificateFile = b.clientCertificateFile != null ? b.clientCertificateFile
                : path(sys, get(s, ENV_CLIENT_CERT_FILE, "mcp_warehouse_client_cert_file"));
        this.clientCertificateKeyFile = b.clientCertificateKeyFile != null ? b.clientCertificateKeyFile
                : path(sys, get(s, ENV_CLIENT_CERT_KEY_FILE, "mcp_warehouse_client_cert_key_file"));
        if (privateKeyPem == null && privateKeyFile == null && clientCertificateFile == null) {
            throw new CorraClientException("No Warehouse MCP credential: set " + ENV_PRIVATE_KEY_FILE
                    + " to the workload's PKCS#8 PEM private key (private_key_jwt), or " + ENV_CLIENT_CERT_FILE + " and "
                    + ENV_CLIENT_CERT_KEY_FILE + " (mTLS).");
        }
        if (clientCertificateFile != null && clientCertificateKeyFile == null) {
            throw new CorraClientException(ENV_CLIENT_CERT_FILE + " is set but " + ENV_CLIENT_CERT_KEY_FILE + " is not.");
        }
        this.caBundle = b.caBundle != null ? b.caBundle : s.caBundle();
        this.connectTimeout = b.connectTimeout != null ? b.connectTimeout : orDefault(s.connectTimeout(), Duration.ofSeconds(10));
        this.readTimeout = b.readTimeout != null ? b.readTimeout : orDefault(s.readTimeout(), Duration.ofSeconds(120));
    }

    private static String get(ClientSettings s, String env, String key) {
        return s.get(property(env), new String[] {env}, key);
    }

    // CORRA_MCP_WAREHOUSE_CLIENT_ID becomes corra.mcpWarehouseClientId (system properties come before the environment).
    static String property(String env) {
        StringBuilder b = new StringBuilder("corra.");
        String[] words = env.substring("CORRA_".length()).toLowerCase(java.util.Locale.ROOT).split("_");
        for (int i = 0; i < words.length; i++) {
            b.append(i == 0 ? words[i] : Character.toUpperCase(words[i].charAt(0)) + words[i].substring(1));
        }
        return b.toString();
    }

    private static Path path(SystemSettings sys, String v) {
        return v == null ? null : Paths.get(v.startsWith("~/") ? sys.home() + v.substring(1) : v);
    }

    private static Duration orDefault(Duration v, Duration d) {
        return v == null ? d : v;
    }

    /** @return a builder; anything not set is read from the environment and the profile */
    public static Builder builder() {
        return new Builder();
    }

    /** @return the configuration read from the environment and the active profile only */
    public static WarehouseMcpConfiguration fromEnvironment() {
        return builder().build();
    }

    /** @return the MCP endpoint, the token audience and RFC 8707 resource */
    public URI endpoint() {
        return endpoint;
    }

    /** @return the workload's client ID */
    public String clientId() {
        return clientId;
    }

    /** @return the private key file, or null */
    public Path privateKeyFile() {
        return privateKeyFile;
    }

    /** @return the signing algorithm asked for, or null to choose from the key */
    public String signingAlgorithm() {
        return signingAlgorithm;
    }

    /** @return the scope to ask for, or null for every scope the workload holds */
    public String scope() {
        return scope;
    }

    /** @return the mTLS client certificate file, or null */
    public Path clientCertificateFile() {
        return clientCertificateFile;
    }

    /** @return the mTLS certificate key file, or null */
    public Path clientCertificateKeyFile() {
        return clientCertificateKeyFile;
    }

    /** @return the extra CA bundle, or null */
    public Path caBundle() {
        return caBundle;
    }

    /** @return the connect timeout */
    public Duration connectTimeout() {
        return connectTimeout;
    }

    /** @return the read (request) timeout */
    public Duration readTimeout() {
        return readTimeout;
    }

    /** @return true when the workload authenticates with its client certificate (no private key) */
    public boolean usesMutualTls() {
        return privateKeyPem == null && privateKeyFile == null;
    }

    ClientAssertionSigner signer() {
        if (privateKeyPem != null) {
            return ClientAssertionSigner.fromPem(privateKeyPem, signingAlgorithm);
        }
        return privateKeyFile == null ? null : ClientAssertionSigner.fromFile(privateKeyFile, signingAlgorithm);
    }

    @Override
    public String toString() {
        return "WarehouseMcpConfiguration(endpoint=" + endpoint + ", clientId=" + clientId + ", auth="
                + (usesMutualTls() ? "mtls" : "private_key_jwt") + ")";
    }

    /** Builds a {@link WarehouseMcpConfiguration}. */
    public static final class Builder {
        private URI endpoint;
        private String clientId;
        private Path privateKeyFile;
        private String privateKeyPem;
        private String signingAlgorithm;
        private String scope;
        private Path clientCertificateFile;
        private Path clientCertificateKeyFile;
        private Path caBundle;
        private Duration connectTimeout;
        private Duration readTimeout;
        private SystemSettings systemSettings = SystemSettings.system();

        private Builder() {
        }

        /**
         * @param v the workload's Audience, {@code https://<host>/mcp}
         * @return this
         */
        public Builder endpoint(URI v) { this.endpoint = v; return this; }

        /**
         * @param v the workload's Client ID ({@code wid_...})
         * @return this
         */
        public Builder clientId(String v) { this.clientId = v; return this; }

        /**
         * @param v the PKCS#8 PEM private key file whose public key was registered
         * @return this
         */
        public Builder privateKeyFile(Path v) { this.privateKeyFile = v; return this; }

        /**
         * @param v the PKCS#8 PEM private key itself (for keys from a secret store)
         * @return this
         */
        public Builder privateKeyPem(String v) { this.privateKeyPem = v; return this; }

        /**
         * @param v EdDSA, ES256, RS256 or PS256 (default: from the key)
         * @return this
         */
        public Builder signingAlgorithm(String v) { this.signingAlgorithm = v; return this; }

        /**
         * @param v the scope to ask for, for example {@code warehouse:metrics warehouse:sql}
         * @return this
         */
        public Builder scope(String v) { this.scope = v; return this; }

        /**
         * @param certificate the PEM client certificate whose thumbprint was registered (mTLS)
         * @param key its PKCS#8 PEM private key
         * @return this
         */
        public Builder clientCertificate(Path certificate, Path key) {
            this.clientCertificateFile = certificate;
            this.clientCertificateKeyFile = key;
            return this;
        }

        /**
         * @param v PEM certificates to trust in addition to the JVM's
         * @return this
         */
        public Builder caBundle(Path v) { this.caBundle = v; return this; }

        /**
         * @param v the connect timeout
         * @return this
         */
        public Builder connectTimeout(Duration v) { this.connectTimeout = v; return this; }

        /**
         * @param v the read (request) timeout
         * @return this
         */
        public Builder readTimeout(Duration v) { this.readTimeout = v; return this; }

        /**
         * @param v where the environment, system properties and home directory are read (tests)
         * @return this
         */
        public Builder systemSettings(SystemSettings v) { this.systemSettings = v; return this; }

        /** @return the configuration */
        public WarehouseMcpConfiguration build() {
            return new WarehouseMcpConfiguration(this, new ClientSettings(systemSettings, "mcp"), systemSettings);
        }
    }
}
