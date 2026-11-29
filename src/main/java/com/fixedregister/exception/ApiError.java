package com.fixedregister.exception;

import org.springframework.http.HttpStatus;

public class ApiError extends RuntimeException {

    private final HttpStatus status;
    private final String message;
    private final String details;
    /** Sent as the response's {@code data}, e.g. field errors by field; null for none. */
    private final transient Object data;

    public ApiError(HttpStatus status, String message) {
        this(status, message, null, null);
    }

    public ApiError(HttpStatus status, String message, String details) {
        this(status, message, details, null);
    }

    /** With {@code data} for the response, e.g. {@code {"serial_number": "Serial number is required"}}. */
    public ApiError(HttpStatus status, String message, String details, Object data) {
        super(message);
        this.status = status;
        this.message = message;
        this.details = details;
        this.data = data;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getDetails() {
        return details;
    }

    public Object getData() {
        return data;
    }

    @Override
    public String getMessage() {
        return message;
    }
}
