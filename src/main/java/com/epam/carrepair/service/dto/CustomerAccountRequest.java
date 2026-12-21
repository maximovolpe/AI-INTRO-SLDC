package com.epam.carrepair.service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/customers/{id}/account}. The username and password rules are those of
 * {@link EmployeeAccountRequest}: one rule set for every login.
 */
public record CustomerAccountRequest(
		@NotBlank @Size(min = 3, max = 100) @Pattern(regexp = "[A-Za-z0-9._@-]*",
				message = "may only contain letters, digits and . _ @ -") String username,
		@NotBlank @Size(min = EmployeeAccountRequest.MIN_PASSWORD_LENGTH)
		@MaxUtf8Bytes(EmployeeAccountRequest.MAX_PASSWORD_BYTES) String password) {

	@Override
	public String toString() {
		return "CustomerAccountRequest[username=" + username + ", password=<redacted>]";
	}

}
