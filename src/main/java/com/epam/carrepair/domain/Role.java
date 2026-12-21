package com.epam.carrepair.domain;

/**
 * The roles a caller can act in. Authorization rules per role live in the state machine and the access policies.
 */
public enum Role {

	ADMIN,
	MECHANIC,
	CUSTOMER

}
