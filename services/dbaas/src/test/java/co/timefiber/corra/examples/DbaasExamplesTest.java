package co.timefiber.corra.examples;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.auth.CorraCredentials;
import co.timefiber.corra.core.auth.StaticCredentialsProvider;
import co.timefiber.corra.core.internal.BaseClientBuilder;
import co.timefiber.corra.core.internal.SystemSettings;
import co.timefiber.corra.services.dbaas.DatabaseUserPasswordDelivery;
import co.timefiber.corra.services.dbaas.DbaasClient;
import co.timefiber.corra.services.dbaas.DbaasClientBuilder;
import co.timefiber.corra.services.dbaas.SealingTransformer;
import co.timefiber.corra.services.dbaas.model.*;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The Corra DBaaS samples of the developer guide, run against a mock Corra DBaaS.
 * scripts/export-doc-snippets.py copies the regions between "snippet-start" and "snippet-end".
 */
class DbaasExamplesTest {
    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().extensions(new SealingTransformer())).build();

    static final String JSON = "application/json";
    static final String DB = "6c1e0f3a-4b2d-4e9a-8f75-1d3c5b7a9e20";
    static final String ORG = "7d3c1a2e-5b6f-4c8d-9e0a-1b2c3d4e5f60";
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrintStream realOut;
    final Map<String, String> passwordsInYourSecretStore = new ConcurrentHashMap<>();

    static void stubGet(String path, String body) {
        wm.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withHeader("Content-Type", JSON).withHeader("ETag", "\"v7\"")
                .withHeader("Corra-Request-Id", "cr-1").withBody(body)));
    }

    static void stubAccepted(String path, String opId) {
        wm.stubFor(post(urlPathEqualTo(path)).willReturn(aResponse().withStatus(202).withHeader("Content-Type", JSON)
                .withBody("{\"status\":\"started\",\"resource\":{\"type\":\"database\",\"id\":\"" + DB + "\"},"
                        + "\"operation\":{\"id\":\"" + opId + "\",\"type\":\"x\",\"status\":\"running\"}}")));
        stubGet("/v1/operations/" + opId, "{\"id\":\"" + opId + "\",\"status\":\"succeeded\","
                + "\"result_resource\":{\"type\":\"backup\",\"id\":\"bk-1\"}}");
    }

    @SuppressWarnings("unchecked")
    static DbaasClient client() {
        DbaasClientBuilder b = DbaasClient.builder()
                .endpointOverride(URI.create(wm.baseUrl()))
                .tokenEndpointOverride(URI.create(wm.baseUrl() + "/oauth2/token"))
                .credentialsProvider(StaticCredentialsProvider.create(CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "s3cret-0123456789")))
                .organisationId(ORG);
        BaseClientBuilder<DbaasClientBuilder, DbaasClient> base = (BaseClientBuilder<DbaasClientBuilder, DbaasClient>) b;
        base.systemSettings(SystemSettings.of(Collections.emptyMap(), Collections.emptyMap(), Paths.get("/nonexistent")));
        base.sleeper(d -> { });
        return b.build();
    }

    /** A stand-in PostgreSQL JDBC driver, so the connect sample runs without a database. */
    static final Driver FAKE_PG = new Driver() {
        @Override
        public Connection connect(String url, Properties info) {
            if (!acceptsURL(url)) {
                return null;
            }
            ResultSet rs = (ResultSet) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {ResultSet.class},
                    new java.lang.reflect.InvocationHandler() {
                        boolean read;

                        @Override
                        public Object invoke(Object p, java.lang.reflect.Method m, Object[] a) {
                            switch (m.getName()) {
                                case "next": {
                                    boolean r = !read;
                                    read = true;
                                    return r;
                                }
                                case "getString":
                                    return "PostgreSQL 17.2 on " + url + " as " + info.getProperty("user");
                                default:
                                    return null;
                            }
                        }
                    });
            Statement st = (Statement) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Statement.class},
                    (p, m, a) -> m.getName().equals("executeQuery") ? rs : null);
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Connection.class},
                    (p, m, a) -> m.getName().equals("createStatement") ? st : null);
        }

        @Override
        public boolean acceptsURL(String url) {
            return url != null && url.startsWith("jdbc:postgresql://");
        }

        @Override
        public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
            return new DriverPropertyInfo[0];
        }

        @Override
        public int getMajorVersion() {
            return 1;
        }

        @Override
        public int getMinorVersion() {
            return 0;
        }

        @Override
        public boolean jdbcCompliant() {
            return false;
        }

        @Override
        public Logger getParentLogger() {
            return Logger.getGlobal();
        }
    };

    @BeforeEach
    void stubs() throws SQLException {
        DriverManager.registerDriver(FAKE_PG);
        realOut = System.out;
        System.setOut(new PrintStream(out, true));
        SealingTransformer.mode = SealingTransformer.Mode.GOOD;
        wm.stubFor(post(urlEqualTo("/oauth2/token")).willReturn(aResponse().withHeader("Content-Type", JSON)
                .withBody("{\"access_token\":\"tok-db\",\"expires_in\":900}")));
        stubGet("/v1/databases", "{\"items\":[{\"id\":\"" + DB + "\",\"name\":\"loans-reporting\",\"version\":\"17\",\"status\":\"available\"}],"
                + "\"page\":{\"next_cursor\":null,\"limit\":25}}");
        stubGet("/v1/databases/" + DB, "{\"id\":\"" + DB + "\",\"name\":\"loans-reporting\",\"status\":\"available\"}");
        stubAccepted("/v1/databases", "op-create");
        stubAccepted("/v1/databases/" + DB + "/scale", "op-scale");
        stubAccepted("/v1/databases/" + DB + "/backups", "op-backup");
        stubAccepted("/v1/databases/" + DB + "/restore", "op-restore");
        stubAccepted("/v1/databases/" + DB + "/users", "op-user");
        stubAccepted("/v1/databases/" + DB + "/users/reporting_ro/rotate-credentials", "op-rotate");
        stubGet("/v1/databases/" + DB + "/backups", "{\"items\":[{\"id\":\"bk-1\",\"label\":\"before-month-end\",\"type\":\"on_demand\","
                + "\"status\":\"succeeded\",\"completed_at\":\"2026-12-16T10:05:00Z\"}],\"page\":{\"next_cursor\":null,\"limit\":25}}");
        stubGet("/v1/databases/" + DB + "/connection", "{\"database_id\":\"" + DB + "\",\"engine\":\"postgresql\","
                + "\"database_name\":\"app\",\"port\":5432,\"endpoints\":[{\"host\":\"loans-reporting.db.ng.corra.timefiber.co\",\"port\":5432}],"
                + "\"credential\":{\"username\":\"reporting_ro\"}}");
        wm.stubFor(post(urlPathEqualTo("/v1/databases/" + DB + "/users/reporting_ro/credential-delivery"))
                .willReturn(aResponse().withTransformers(SealingTransformer.NAME)));
        stubGet("/v1/caller-identity", "{\"organisation_id\":\"" + ORG + "\",\"principal_type\":\"access_key\","
                + "\"principal_id\":\"0a0b0c0d-0000-4000-8000-000000000002\",\"access_key_id\":\"CAKQ2D7N4V6X2Z3B5C7H\","
                + "\"roles\":[\"dbaas_operator\"],\"permissions\":[\"database.read\",\"database.credentials.deliver\"]}");
    }

    @AfterEach
    void restore() throws SQLException {
        System.setOut(realOut);
        DriverManager.deregisterDriver(FAKE_PG);
        for (String p : new String[] {"corra.accessKeyId", "corra.secretAccessKey", "corra.endpointUrl.dbaas", "corra.endpointUrl.account"}) {
            System.clearProperty(p);
        }
    }

    @Test
    void createSample() {
        // main() builds DbaasClient.create() (cell, credentials and CORRA_ORGANISATION_ID from the environment);
        // run() is the same code with this test's client.
        try (DbaasClient db = client()) {
            CreateDatabaseExample.run(db);
        }
        assertTrue(out.toString().contains("loans-reporting is available"), out.toString());
        wm.verify(postRequestedFor(urlEqualTo("/v1/databases")).withHeader("Idempotency-Key", matching("[0-9a-f-]{36}"))
                .withHeader("Corra-Organisation", equalTo(ORG)));
    }

    @Test
    void listManageBackupsUsersConnectDeliverIdentity() throws Exception {
        try (DbaasClient db = client()) {
            // snippet-start:dbaas-list
            db.listDatabasesPaginator(r -> r.engine("postgresql")).items()
                .forEach(d -> System.out.println(d.id() + " " + d.name() + " " + d.version() + " " + d.status()));
            // snippet-end:dbaas-list

            // snippet-start:dbaas-manage
            String id = "6c1e0f3a-4b2d-4e9a-8f75-1d3c5b7a9e20";
            GetDatabaseResponse current = db.getDatabase(r -> r.databaseId(id));

            // Scale up. If-Match makes the change only if nobody changed the database since you read it.
            ScaleDatabaseResponse accepted = db.scaleDatabase(r -> r
                .databaseId(id)
                .ifMatch(current.responseMetadata().header("ETag").orElse(null))
                .instanceTypeId("general-4"));
            db.waiter().waitUntilOperationCompleted(r -> r.operationId(accepted.operation().id()));
            db.waiter().waitUntilDatabaseAvailable(r -> r.databaseId(id));
            // snippet-end:dbaas-manage

            // snippet-start:dbaas-backups
            CreateBackupResponse started = db.createBackup(r -> r.databaseId(id).label("before-month-end"));
            GetOperationResponse done = db.waiter().waitUntilOperationCompleted(r -> r.operationId(started.operation().id()))
                .matched().response().orElseThrow();
            String backupId = done.resultResource().id();

            db.listBackupsPaginator(r -> r.databaseId(id)).items()
                .forEach(b -> System.out.println(b.id() + " " + b.label() + " " + b.type() + " " + b.status() + " " + b.completedAt()));

            // Restore into a new database (the original is never overwritten).
            RestoreDatabaseResponse restore = db.restoreDatabase(r -> r
                .databaseId(id)
                .source(s -> s.type(RecoverySourceType.BACKUP).backupId(backupId))
                .target(t -> t.mode(RestoreRequestTargetMode.NEW_DATABASE).name("loans-reporting-restore")));
            db.waiter().waitUntilOperationCompleted(r -> r.operationId(restore.operation().id()));
            // snippet-end:dbaas-backups

            // snippet-start:dbaas-users
            CreateDatabaseUserResponse created = db.createDatabaseUser(r -> r
                .databaseId(id).username("reporting_ro").privileges(DatabaseUserCreateRequestPrivileges.READONLY));
            db.waiter().waitUntilOperationCompleted(r -> r.operationId(created.operation().id()));
            // Corra generates the password. A program receives it sealed to its own key: see "Deliver a password".

            RotateDatabaseUserCredentialsResponse rotated = db.rotateDatabaseUserCredentials(r -> r
                .databaseId(id).username("reporting_ro").gracePeriodSeconds(3600));
            db.waiter().waitUntilOperationCompleted(r -> r.operationId(rotated.operation().id()));
            // snippet-end:dbaas-users

            // snippet-start:dbaas-deliver-credential
            // The current password of a database user, sealed to a key pair the SDK makes for this call only.
            DatabaseUserPasswordDelivery delivery = db.deliverDatabaseUserCredentialPassword(r -> r
                .databaseId("6c1e0f3a-4b2d-4e9a-8f75-1d3c5b7a9e20")
                .username("reporting_ro")
                .purpose("Nightly loans export job"));

            if (delivery.approvalRequired()) {
                // Your organisation's policy asks a person to approve it: ask again once they have.
                System.out.println("Waiting for approval " + delivery.approvalRequestId());
            } else {
                // Each credential version is delivered once: keep it in your own secret store.
                passwordsInYourSecretStore.put("loans-reporting/reporting_ro", delivery.password().value());
                System.out.println("Stored version " + delivery.credentialVersion() + " " + delivery.password()); // masked
            }
            // snippet-end:dbaas-deliver-credential

            String passwordFromYourSecretStore = passwordsInYourSecretStore.get("loans-reporting/reporting_ro");
            // snippet-start:dbaas-connect
            GetDatabaseConnectionInfoResponse info = db.getDatabaseConnectionInfo(r -> r
                .databaseId("6c1e0f3a-4b2d-4e9a-8f75-1d3c5b7a9e20"));
            DatabaseEndpoint primary = info.endpoints().get(0);

            Properties props = new Properties();
            props.setProperty("user", info.credential().username());
            props.setProperty("password", passwordFromYourSecretStore); // never log it
            props.setProperty("sslmode", "verify-full");
            props.setProperty("sslrootcert", "/etc/corra/" + info.databaseId() + "-ca.pem"); // from getDatabaseCaCertificate

            String url = "jdbc:postgresql://" + primary.host() + ":" + primary.port() + "/" + info.databaseName();
            try (Connection conn = DriverManager.getConnection(url, props);
                 ResultSet rs = conn.createStatement().executeQuery("select version()")) {
                rs.next();
                System.out.println(rs.getString(1));
            }
            // snippet-end:dbaas-connect

            GetCallerIdentityResponse me = db.getCallerIdentity();
            System.out.println(me.principalType() + " " + me.accessKeyId() + " " + me.permissions());
        }
        String printed = out.toString();
        assertTrue(printed.contains(DB + " loans-reporting 17 available"), printed);
        assertTrue(printed.contains("bk-1 before-month-end on_demand succeeded 2026-12-16T10:05:00Z"), printed);
        assertTrue(printed.contains("Stored version 3 *** secret ***"), printed);
        assertFalse(printed.contains(SealingTransformer.PASSWORD), "the password is never printed");
        assertTrue(printed.contains("PostgreSQL 17.2 on jdbc:postgresql://loans-reporting.db.ng.corra.timefiber.co:5432/app as reporting_ro"),
                printed);
        assertTrue(printed.contains("access_key CAKQ2D7N4V6X2Z3B5C7H [database.read, database.credentials.deliver]"), printed);
        assertTrue(SealingTransformer.PASSWORD.equals(passwordsInYourSecretStore.get("loans-reporting/reporting_ro")));
        wm.verify(postRequestedFor(urlEqualTo("/v1/databases/" + DB + "/scale")).withHeader("If-Match", equalTo("\"v7\"")));
        wm.verify(getRequestedFor(urlEqualTo("/v1/caller-identity")).withHeader("Corra-Organisation", equalTo(ORG)));
    }
}
