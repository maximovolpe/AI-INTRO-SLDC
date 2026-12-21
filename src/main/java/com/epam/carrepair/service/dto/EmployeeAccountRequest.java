package com.epam.carrepair.service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The login of an employee: used nested in {@link EmployeeCreateRequest} and as the body of
 * {@code POST /api/employees/{id}/account}.
 *
 * @param username unique, letters, digits and {@code . _ @ -} only, so it never has surrounding whitespace
 * @param password at least {@value #MIN_PASSWORD_LENGTH} characters and at most {@value #MAX_PASSWORD_BYTES} UTF-8
 *                 bytes (the part of a password that BCrypt reads)
 */
public record EmployeeAccountRequest(
		@NotBlank @Size(min = 3, max = 100) @Pattern(regexp = "[A-Za-z0-9._@-]*",
				message = "may only contain letters, digits and . _ @ -") String username,
		@NotBlank @Size(min = MIN_PASSWORD_LENGTH) @MaxUtf8Bytes(MAX_PASSWORD_BYTES) String password) {

	public static final int MIN_PASSWORD_LENGTH = 8;
	public static final int MAX_PASSWORD_BYTES = 72;

	@Override
	public String toString() {
		return "EmployeeAccountRequest[username=" + username + ", password=<redacted>]";
	}

}
