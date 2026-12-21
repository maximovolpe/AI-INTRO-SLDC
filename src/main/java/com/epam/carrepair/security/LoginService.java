package com.epam.carrepair.security;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

/**
 * Checks a username and password and issues an access token. Unknown user, wrong password and disabled account all
 * end in the same exception type, and nothing about the credentials or the token is logged.
 */
@Service
@RequiredArgsConstructor
public class LoginService {

	private static final Logger LOG = LoggerFactory.getLogger(LoginService.class);

	private final AuthenticationManager authenticationManager;
	private final JwtService jwtService;

	/**
	 * @throws AuthenticationException when the credentials are not accepted
	 */
	public JwtService.IssuedToken login(String username, String password) {
		Authentication authentication;
		try {
			authentication = authenticationManager
					.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username, password));
		}
		catch (InternalAuthenticationServiceException ex) {
			// The account store failed; that is a server problem, not a rejected login.
			throw new IllegalStateException("The account store could not be read", ex);
		}
		catch (AuthenticationException ex) {
			LOG.warn("Login rejected ({})", ex.getClass().getSimpleName());
			throw ex;
		}
		return jwtService.issue((AccountUserDetails) authentication.getPrincipal());
	}

}
