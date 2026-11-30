package com.pointregister.storage;

/** A storage call failed (network, refused by the store, disk error). */
public class StorageException extends RuntimeException {
    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
