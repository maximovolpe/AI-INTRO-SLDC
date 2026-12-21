package com.epam.carrepair.service;

/**
 * The request is valid but clashes with the current state of the data, for example a username that is taken, a row
 * that is still referenced, or the removal of the last administrator (maps to 409). The message is safe to show to the
 * client.
 */
public class ConflictException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public ConflictException(String message) {
		super(message);
	}

}
