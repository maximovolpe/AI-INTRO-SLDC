package com.epam.carrepair.domain.workorder;

/**
 * A data guard of the edge does not hold (maps to 409).
 */
public class PreconditionFailedException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public PreconditionFailedException(String message) {
		super(message);
	}

}
