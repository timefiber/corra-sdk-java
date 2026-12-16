package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.exception.CorraClientException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * The settings every Corra SDK reads the same way: environment variables first, then the active
 * profile's section of {@code ~/.corra/config} (a per-product sub-section such as
 * {@code datawarehouse =} first, then the profile's own keys). Code settings on the builder win over both.
 *
 * <table>
 * <caption>Settings</caption>
 * <tr><th>Setting</th><th>Environment</th><th>Config key</th></tr>
 * <tr><td>cell</td><td>CORRA_REGION</td><td>region</td></tr>
 * <tr><td>endpoint</td><td>CORRA_ENDPOINT_URL_&lt;PRODUCT&gt;, CORRA_ENDPOINT_URL</td><td>endpoint_url</td></tr>
 * <tr><td>attempts</td><td>CORRA_MAX_ATTEMPTS</td><td>max_attempts</td></tr>
 * <tr><td>retry mode</td><td>CORRA_RETRY_MODE</td><td>retry_mode</td></tr>
 * <tr><td>connect timeout (s)</td><td>CORRA_CONNECT_TIMEOUT</td><td>connect_timeout</td></tr>
 * <tr><td>read timeout (s)</td><td>CORRA_READ_TIMEOUT</td><td>read_timeout</td></tr>
 * <tr><td>CA bundle (PEM)</td><td>CORRA_CA_BUNDLE</td><td>ca_bundle</td></tr>
 * <tr><td>proxy</td><td>HTTPS_PROXY, NO_PROXY</td><td>-</td></tr>
 * <tr><td>planned operations</td><td>CORRA_ENABLE_PLANNED_OPERATIONS</td><td>enable_planned_operations</td></tr>
 * </table>
 */
public final class ClientSettings {
    private final SystemSettings system;
    private final String product;
    private final Map<String, String> profile;

    /**
     * @param system environment, properties, home
     * @param product the product key, e.g. "datawarehouse"
     */
    public ClientSettings(SystemSettings system, String product) {
        this.system = system;
        this.product = product;
        Map<String, String> p = ProfileFile.read(ProfileFile.configFile(system)).profile(ProfileFile.profileName(system));
        this.profile = p == null ? Collections.<String, String>emptyMap() : p;
    }

    /**
     * @param property a system property, or null
     * @param envs environment variables, in order
     * @param key the config file key
     * @return the first value found, or null
     */
    public String get(String property, String[] envs, String key) {
        String v = property == null ? null : system.setting(property, null);
        for (int i = 0; v == null && i < envs.length; i++) {
            v = system.setting(null, envs[i]);
        }
        if (v == null && key != null) {
            v = profile.get(product + "." + key);
            if (v == null || v.isEmpty()) {
                v = profile.get(key);
            }
        }
        return v == null || v.trim().isEmpty() ? null : v.trim();
    }

    /** @return the cell id, or null */
    public String region() {
        return get("corra.region", new String[] {"CORRA_REGION"}, "region");
    }

    /** @return the endpoint override, or null */
    public URI endpoint() {
        String v = get("corra.endpointUrl." + product,
                new String[] {"CORRA_ENDPOINT_URL_" + product.toUpperCase(Locale.ROOT), "CORRA_ENDPOINT_URL"}, "endpoint_url");
        return v == null ? null : URI.create(v);
    }

    /** @return the token endpoint override, or null */
    public URI tokenEndpoint() {
        String v = get("corra.endpointUrl.account", new String[] {"CORRA_ENDPOINT_URL_ACCOUNT"}, null);
        return v == null ? null : URI.create(v);
    }

    /** @return max attempts, or null */
    public Integer maxAttempts() {
        String v = get("corra.maxAttempts", new String[] {"CORRA_MAX_ATTEMPTS"}, "max_attempts");
        if (v == null) {
            return null;
        }
        try {
            int n = Integer.parseInt(v);
            if (n < 1) {
                throw new NumberFormatException();
            }
            return n;
        } catch (NumberFormatException e) {
            throw new CorraClientException("max_attempts / CORRA_MAX_ATTEMPTS must be a whole number of 1 or more, not '" + v + "'.");
        }
    }

    /** @return whether planned operations may be called (true/1/yes), or null when not set */
    public Boolean enablePlannedOperations() {
        String v = get("corra.enablePlannedOperations", new String[] {"CORRA_ENABLE_PLANNED_OPERATIONS"}, "enable_planned_operations");
        if (v == null) {
            return null;
        }
        String l = v.toLowerCase(Locale.ROOT);
        if (l.equals("true") || l.equals("1") || l.equals("yes") || l.equals("on")) {
            return Boolean.TRUE;
        }
        if (l.equals("false") || l.equals("0") || l.equals("no") || l.equals("off")) {
            return Boolean.FALSE;
        }
        throw new CorraClientException("enable_planned_operations / CORRA_ENABLE_PLANNED_OPERATIONS must be true or false, not '" + v + "'.");
    }

    /** @return the retry mode: standard (adaptive and legacy are read as standard) */
    public String retryMode() {
        String v = get("corra.retryMode", new String[] {"CORRA_RETRY_MODE"}, "retry_mode");
        return v == null ? "standard" : v.toLowerCase(Locale.ROOT);
    }

    /** @return the connect timeout, or null */
    public Duration connectTimeout() {
        return seconds(get("corra.connectTimeout", new String[] {"CORRA_CONNECT_TIMEOUT"}, "connect_timeout"), "connect_timeout");
    }

    /** @return the read (attempt) timeout, or null */
    public Duration readTimeout() {
        return seconds(get("corra.readTimeout", new String[] {"CORRA_READ_TIMEOUT"}, "read_timeout"), "read_timeout");
    }

    private static Duration seconds(String v, String what) {
        if (v == null) {
            return null;
        }
        try {
            double s = Double.parseDouble(v);
            if (s <= 0) {
                throw new NumberFormatException();
            }
            return Duration.ofMillis((long) (s * 1000));
        } catch (NumberFormatException e) {
            throw new CorraClientException(what + " must be a number of seconds, not '" + v + "'.");
        }
    }

    /** @return the CA bundle path, or null */
    public Path caBundle() {
        String v = get("corra.caBundle", new String[] {"CORRA_CA_BUNDLE"}, "ca_bundle");
        return v == null ? null : Paths.get(v.startsWith("~/") ? system.home() + v.substring(1) : v);
    }

    /** @return the proxy selector: HTTPS_PROXY / NO_PROXY, else the JVM's (https.proxyHost ...) */
    public ProxySelector proxySelector() {
        String proxy = get(null, new String[] {"HTTPS_PROXY", "https_proxy"}, null);
        if (proxy == null) {
            return ProxySelector.getDefault();
        }
        URI u = URI.create(proxy.contains("://") ? proxy : "http://" + proxy);
        if (u.getHost() == null) {
            throw new CorraClientException("HTTPS_PROXY is not a proxy address: " + Redactor.redact(proxy));
        }
        int port = u.getPort() > 0 ? u.getPort() : 80;
        String noProxy = get(null, new String[] {"NO_PROXY", "no_proxy"}, null);
        return new EnvProxySelector(new InetSocketAddress(u.getHost(), port), noProxy);
    }

    /**
     * @param bundle PEM certificates to trust, in addition to the JVM's
     * @return an SSL context trusting both
     */
    public static SSLContext sslContextWith(Path bundle) {
        try (InputStream in = Files.newInputStream(bundle)) {
            Collection<? extends Certificate> extra = CertificateFactory.getInstance("X.509").generateCertificates(in);
            if (extra.isEmpty()) {
                throw new CorraClientException("No certificate in the CA bundle " + bundle);
            }
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            TrustManagerFactory def = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            def.init((KeyStore) null);
            int i = 0;
            for (TrustManager tm : def.getTrustManagers()) {
                if (tm instanceof X509TrustManager) {
                    for (X509Certificate c : ((X509TrustManager) tm).getAcceptedIssuers()) {
                        ks.setCertificateEntry("jvm-" + i++, c);
                    }
                }
            }
            for (Certificate c : extra) {
                ks.setCertificateEntry("bundle-" + i++, c);
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tmf.getTrustManagers(), null);
            return ctx;
        } catch (IOException e) {
            throw new CorraClientException("Cannot read the CA bundle " + bundle + ": " + e.getMessage(), e);
        } catch (GeneralSecurityException e) {
            throw new CorraClientException("The CA bundle " + bundle + " is not PEM certificates: " + e.getMessage(), e);
        }
    }

    /** HTTPS_PROXY with NO_PROXY exceptions (host suffixes, comma-separated; "*" means no proxy at all). */
    static final class EnvProxySelector extends ProxySelector {
        private final Proxy proxy;
        private final List<String> noProxy = new ArrayList<>();

        EnvProxySelector(InetSocketAddress address, String noProxy) {
            this.proxy = new Proxy(Proxy.Type.HTTP, address);
            if (noProxy != null) {
                for (String s : noProxy.split(",")) {
                    String t = s.trim().toLowerCase(Locale.ROOT);
                    if (!t.isEmpty()) {
                        this.noProxy.add(t.startsWith("*.") ? t.substring(1) : t);
                    }
                }
            }
        }

        @Override
        public List<Proxy> select(URI uri) {
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            for (String n : noProxy) {
                if (n.equals("*") || host.equals(n) || host.equals(n.startsWith(".") ? n.substring(1) : n)
                        || host.endsWith(n.startsWith(".") ? n : "." + n)) {
                    return Collections.singletonList(Proxy.NO_PROXY);
                }
            }
            return Collections.singletonList(proxy);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
            // nothing to remember
        }
    }
}
