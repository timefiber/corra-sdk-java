package co.timefiber.corra.mcp;

/** The in-process fake Warehouse MCP, for tests outside this package (the developer guide's samples). */
public final class FakeWarehouseMcpAccess implements AutoCloseable {
    private final FakeWarehouseMcp fake;

    private FakeWarehouseMcpAccess(FakeWarehouseMcp fake) {
        this.fake = fake;
    }

    /**
     * @param alg the workload key's algorithm
     * @return a started fake
     * @throws Exception if it cannot start
     */
    public static FakeWarehouseMcpAccess start(String alg) throws Exception {
        return new FakeWarehouseMcpAccess(new FakeWarehouseMcp(alg));
    }

    public String endpoint() {
        return fake.endpoint().toString();
    }

    public String clientId() {
        return FakeWarehouseMcp.CLIENT_ID;
    }

    public String privateKeyPem() {
        return fake.privateKeyPem();
    }

    @Override
    public void close() {
        fake.close();
    }
}
