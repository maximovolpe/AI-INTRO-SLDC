package com.epam.carrepair.domain.workorder;

/**
 * The edge requires a non-blank reason (maps to 400).
 */
public class MissingReasonException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public MissingReasonException(String message) {
		super(message);
	}

}
