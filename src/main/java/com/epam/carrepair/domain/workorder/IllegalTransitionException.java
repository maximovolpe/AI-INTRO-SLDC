package com.epam.carrepair.domain.workorder;

/**
 * No edge connects the requested statuses (maps to 409).
 */
public class IllegalTransitionException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public IllegalTransitionException(String message) {
		super(message);
	}

}
