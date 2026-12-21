package com.epam.carrepair.service.storage;

/**
 * The uploaded content is empty or not one of the supported image formats (maps to 400).
 */
public class InvalidFileException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public InvalidFileException(String message) {
		super(message);
	}

}
