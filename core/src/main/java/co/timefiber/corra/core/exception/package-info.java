/**
 * Exceptions. {@link co.timefiber.corra.core.exception.CorraServiceException} (and each product's
 * per-code subclasses) means Corra answered with a refusal; branch on
 * {@link co.timefiber.corra.core.exception.CorraServiceException#errorCode()} and quote
 * {@link co.timefiber.corra.core.exception.CorraServiceException#requestId()} to support.
 * {@link co.timefiber.corra.core.exception.CorraClientException} means there was no usable answer:
 * no credentials, a network failure after every retry, a local check.
 */
package co.timefiber.corra.core.exception;
