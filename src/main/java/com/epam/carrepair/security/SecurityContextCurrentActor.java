package com.epam.carrepair.security;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.service.CurrentActor;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Reads the caller from the validated token of the current request. It holds no state, so one instance serves all
 * threads.
 */
@Component
public class SecurityContextCurrentActor implements CurrentActor {

	@Override
	public String username() {
		return jwt().getSubject();
	}

	@Override
	public Long accountId() {
		return longClaim(jwt(), JwtService.CLAIM_ACCOUNT_ID);
	}

	@Override
	public Role role() {
		return Role.valueOf(jwt().getClaimAsString(JwtService.CLAIM_ROLE));
	}

	@Override
	public Long employeeId() {
		return longClaim(jwt(), JwtService.CLAIM_EMPLOYEE_ID);
	}

	@Override
	public Long customerId() {
		return longClaim(jwt(), JwtService.CLAIM_CUSTOMER_ID);
	}

	private static Jwt jwt() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication instanceof JwtAuthenticationToken token && token.isAuthenticated()) {
			return token.getToken();
		}
		throw new AuthenticationCredentialsNotFoundException("There is no authenticated caller");
	}

	private static Long longClaim(Jwt jwt, String name) {
		Object value = jwt.getClaim(name);
		return value instanceof Number number ? number.longValue() : null;
	}

}
