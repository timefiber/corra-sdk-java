package co.timefiber.corra.core.exception;

/**
 * The operation is in the product's public contract but is not yet callable with a Corra account
 * access key ({@code x-corra-availability: planned}). The SDK refuses it before sending anything.
 *
 * <p>Your code does not need to change when the product enables it: a later SDK release marks it
 * available. To call it now (for example against a preview endpoint), set
 * {@code overrideConfiguration(c -> c.enablePlannedOperations(true))} on the client builder.
 */
public class OperationNotAvailableException extends CorraClientException {
    private static final long serialVersionUID = 1L;
    private final String serviceName;
    private final String operationName;

    /**
     * @param serviceName the product's name, for example "Corra Intelligence"
     * @param operationName the operation, for example "AskInsightsAgent"
     */
    public OperationNotAvailableException(String serviceName, String operationName) {
        super(serviceName + " operation " + operationName + " is planned: " + serviceName
                + " does not accept Corra account access keys for it yet (x-corra-availability: planned). "
                + "Your code will work unchanged once a later SDK release marks it available. To call it now "
                + "(for example against a preview endpoint), build the client with "
                + "overrideConfiguration(c -> c.enablePlannedOperations(true)).");
        this.serviceName = serviceName;
        this.operationName = operationName;
    }

    /** @return the product's name */
    public String serviceName() {
        return serviceName;
    }

    /** @return the operation's name */
    public String operationName() {
        return operationName;
    }
}
