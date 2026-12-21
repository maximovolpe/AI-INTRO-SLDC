package com.epam.carrepair.web.dto;

import com.epam.carrepair.domain.Role;

/**
 * @param expiresIn lifetime of the access token in seconds
 */
public record LoginResponse(String accessToken, String tokenType, long expiresIn, String username, Role role) {

	/** The token is a credential and must not be logged by accident. */
	@Override
	public String toString() {
		return "LoginResponse[accessToken=<redacted>, tokenType=" + tokenType + ", expiresIn=" + expiresIn
				+ ", username=" + username + ", role=" + role + "]";
	}

}
