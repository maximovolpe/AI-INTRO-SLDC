package com.epam.carrepair.service;

import com.epam.carrepair.domain.Role;

/**
 * The authenticated caller of the current request. Services depend on this interface only, so they never see the
 * security framework; the {@code security} package provides the implementation.
 *
 * <p>Every method fails with an authentication exception when there is no authenticated caller.
 */
public interface CurrentActor {

	String username();

	Long accountId();

	Role role();

	/** The employee behind an ADMIN or MECHANIC account, {@code null} for a CUSTOMER account. */
	Long employeeId();

	/** The customer behind a CUSTOMER account, {@code null} for staff accounts. */
	Long customerId();

}
