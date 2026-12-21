package com.epam.carrepair.service.storage;

/**
 * The storage failed for a reason the caller cannot fix: an I/O error, or a key that this storage never generated
 * (which means a corrupted reference, not a bad request). Maps to 500 through the generic handler.
 */
public class StorageException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public StorageException(String message) {
		super(message);
	}

	public StorageException(String message, Throwable cause) {
		super(message, cause);
	}

}
