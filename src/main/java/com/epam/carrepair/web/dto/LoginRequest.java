package com.epam.carrepair.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
		@NotBlank @Size(max = 100) String username,
		@NotBlank @Size(max = 128) String password) {

	/** The password must never end up in a log line or an error message. */
	@Override
	public String toString() {
		return "LoginRequest[username=" + username + ", password=<redacted>]";
	}

}
