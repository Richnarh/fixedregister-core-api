package com.pointregister.utils;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.springframework.http.HttpStatus;

import java.time.OffsetDateTime;
import java.util.Collection;

public class ApiResponse<T> {
    private final boolean success;
    private final String message;

    private final HttpStatus status;
    private final int statusCode;

    private final int count;
    private final T data;
    private final Object error;
    private final OffsetDateTime timestamp;

    public ApiResponse(boolean success, String message, HttpStatus status, T data, Object error) {
        this.success = success;
        this.message = message;
        this.status = status;
        this.statusCode = status.value();
        this.data = data;
        this.error = error;
        this.timestamp = AppTime.now();

        if (data == null) {
            this.count = 0;
        } else if (data instanceof Collection<?>) {
            this.count = ((Collection<?>) data).size();
        } else if (data.getClass().isArray()) {
            this.count = java.lang.reflect.Array.getLength(data);
        } else {
            this.count = 1;
        }
    }

    public ApiResponse(boolean success, String message, T data, Object error) {
        this.success = success;
        this.message = message;
        this.status = HttpStatus.OK;
        this.statusCode = HttpStatus.OK.value();
        this.data = data;
        this.error = error;
        this.timestamp = AppTime.now();

        if (data == null) {
            this.count = 0;
        } else if (data instanceof Collection<?>) {
            this.count = ((Collection<?>) data).size();
        } else if (data.getClass().isArray()) {
            this.count = java.lang.reflect.Array.getLength(data);
        } else {
            this.count = 1;
        }
    }

    public static <T> ApiResponse<T> success(String message, HttpStatus status, T data) {
        return new ApiResponse<>(true, message, status, data,null);
    }

    public static <T> ApiResponse<T> success(String message, T data) {
        return new ApiResponse<>(true, message, data,null);
    }

    public static <T> ApiResponse<T> error(String message, HttpStatus status, Object error) {
        return new ApiResponse<>(false, message, status, null, error);
    }

    public static <T> ApiResponse<T> error(String message, HttpStatus status, T data, Object error) {
        return new ApiResponse<>(false, message, status, data, error);
    }

    public boolean isSuccess() {
        return success;
    }

    public String getMessage() {
        return message;
    }

    @JsonIgnore
    public HttpStatus getStatus() {
        return status;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public T getData() {
        return data;
    }

    public Object getError() {
        return error;
    }

    public OffsetDateTime getTimestamp() {
        return timestamp;
    }

    public int getCount() {
        return count;
    }
}