package com.fixedregister.factory;

/**
 * The mail server did not accept an email. {@link #retryable} says whether trying again later may work
 * (connection problems, timeouts, temporary SMTP errors) or not (a malformed message or address).
 */
public class EmailSendException extends RuntimeException {
    public final boolean retryable;

    public EmailSendException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public EmailSendException(String message, boolean retryable) {
        this(message, retryable, null);
    }
}
