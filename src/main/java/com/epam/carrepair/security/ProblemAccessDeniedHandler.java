package com.epam.carrepair.security;

import java.io.IOException;

import com.epam.carrepair.problem.ProblemDetails;
import com.epam.carrepair.problem.ProblemTypes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * 403 for an authenticated caller that the filter chain refuses. Denials raised by method security inside a
 * controller are mapped by the exception advice to the same body.
 */
public class ProblemAccessDeniedHandler implements AccessDeniedHandler {

	private final ProblemResponseWriter writer;

	public ProblemAccessDeniedHandler(JsonMapper mapper) {
		this.writer = new ProblemResponseWriter(mapper);
	}

	@Override
	public void handle(HttpServletRequest request, HttpServletResponse response,
			AccessDeniedException accessDeniedException) throws IOException {
		writer.write(response, ProblemDetails.of(HttpStatus.FORBIDDEN, ProblemTypes.ACCESS_DENIED, "Access denied",
				"You are not allowed to perform this operation.", request.getRequestURI()));
	}

}
