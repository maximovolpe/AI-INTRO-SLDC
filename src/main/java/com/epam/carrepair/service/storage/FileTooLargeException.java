package com.epam.carrepair.service.storage;

/**
 * The uploaded content is larger than the configured limit (maps to 413).
 */
public class FileTooLargeException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public FileTooLargeException(String message) {
		super(message);
	}

}
