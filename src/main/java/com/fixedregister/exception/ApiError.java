package com.fixedregister.exception;

import org.springframework.http.HttpStatus;

public class ApiError extends RuntimeException {

    private final HttpStatus status;
    private final String message;
    private final String details;

    public ApiError(HttpStatus status, String message) {
        super(message);
        this.status = status;
        this.message = message;
        this.details = null;
    }

    public ApiError(HttpStatus status, String message, String details) {
        super(message);
        this.status = status;
        this.message = message;
        this.details = details;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getDetails() {
        return details;
    }

    @Override
    public String getMessage() {
        return message;
    }
}
