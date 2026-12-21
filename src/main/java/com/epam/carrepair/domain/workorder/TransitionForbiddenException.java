package com.epam.carrepair.domain.workorder;

/**
 * The edge exists but the actor's role may not take it (maps to 403).
 */
public class TransitionForbiddenException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public TransitionForbiddenException(String message) {
		super(message);
	}

}
