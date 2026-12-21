package com.epam.carrepair.service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/customers} and {@code PUT /api/customers/{id}} (the update replaces every field).
 *
 * @param phone  stored without spaces, dashes and parentheses; the raw length cap only bounds the input
 * @param email  optional; stored lower-case, an empty value means none (the pattern accepts it explicitly because
 *               Hibernate Validator applies the custom regular expression to empty strings too)
 */
public record CustomerRequest(
		@NotBlank @Size(max = 200) String fullName,
		@NotBlank @Size(max = 64) @Phone String phone,
		@Size(max = 254) @Email(regexp = "|[^@\\s]+@[^@\\s]+\\.[^@\\s]+",
				message = "must be a well-formed email address") String email) {
}
