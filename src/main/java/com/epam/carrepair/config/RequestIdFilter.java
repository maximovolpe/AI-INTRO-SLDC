package com.epam.carrepair.config;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Assigns every request an id, exposes it as the {@code X-Request-Id} response header and as the
 * {@code requestId} MDC entry, and writes one log line per request. A client supplied id is only
 * trusted when it is short and made of letters, digits and hyphens; anything else is replaced.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

	public static final String HEADER = "X-Request-Id";
	public static final String MDC_KEY = "requestId";

	private static final Pattern ACCEPTED_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");
	private static final Logger LOG = LoggerFactory.getLogger(RequestIdFilter.class);

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String requestId = resolveRequestId(request.getHeader(HEADER));
		MDC.put(MDC_KEY, requestId);
		response.setHeader(HEADER, requestId);
		long startedAt = System.nanoTime();
		try {
			chain.doFilter(request, response);
		}
		finally {
			long millis = (System.nanoTime() - startedAt) / 1_000_000;
			LOG.info("{} {} completed with status {} in {} ms", request.getMethod(), request.getRequestURI(),
					response.getStatus(), millis);
			MDC.remove(MDC_KEY);
		}
	}

	private static String resolveRequestId(String supplied) {
		if (supplied != null && ACCEPTED_ID.matcher(supplied).matches()) {
			return supplied;
		}
		return UUID.randomUUID().toString();
	}

}
