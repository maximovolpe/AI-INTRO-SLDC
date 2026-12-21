package com.epam.carrepair.security;

import java.io.IOException;

import com.epam.carrepair.problem.ProblemDetails;
import com.epam.carrepair.problem.ProblemTypes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import tools.jackson.databind.json.JsonMapper;

/**
 * 401 for a request that reaches a protected resource without valid credentials (no token, malformed, expired or
 * forged token). The body is generic: it never says why the token was refused.
 */
public class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {

	private final ProblemResponseWriter writer;

	public ProblemAuthenticationEntryPoint(JsonMapper mapper) {
		this.writer = new ProblemResponseWriter(mapper);
	}

	@Override
	public void commence(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException authException) throws IOException {
		response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
		writer.write(response, ProblemDetails.of(HttpStatus.UNAUTHORIZED, ProblemTypes.UNAUTHENTICATED,
				"Authentication required", "Authentication is required to access this resource.",
				request.getRequestURI()));
	}

}
