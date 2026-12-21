package com.epam.carrepair.domain.workorder;

/**
 * Classifies an edge of the state machine; later increments use it to choose the audit action.
 */
public enum TransitionKind {

	FORWARD,
	CANCEL,
	HOLD,
	RESUME,
	ROLLBACK

}
