package com.epam.carrepair.config;

import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestIdFilterTest {

	private final RequestIdFilter filter = new RequestIdFilter();

	@Test
	void echoesAcceptedClientRequestIdAndExposesItInTheMdcDuringTheChain() throws Exception {
		MockHttpServletRequest request = requestWithId("abc-123");
		MockHttpServletResponse response = new MockHttpServletResponse();
		AtomicReference<String> mdcDuringChain = new AtomicReference<>();

		filter.doFilter(request, response, chainCapturingMdc(mdcDuringChain));

		assertThat(response.getHeader(RequestIdFilter.HEADER)).isEqualTo("abc-123");
		assertThat(mdcDuringChain.get()).isEqualTo("abc-123");
	}

	@Test
	void generatesAnIdWhenTheHeaderIsMissing() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(new MockHttpServletRequest("GET", "/x"), response, chainCapturingMdc(new AtomicReference<>()));

		assertThat(response.getHeader(RequestIdFilter.HEADER)).matches("[A-Za-z0-9-]{1,64}");
	}

	@Test
	void replacesIdsContainingForbiddenCharacters() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(requestWithId("bad id\r\nInjected: yes"), response, chainCapturingMdc(new AtomicReference<>()));

		assertThat(response.getHeader(RequestIdFilter.HEADER)).matches("[A-Za-z0-9-]{1,64}");
	}

	@Test
	void replacesBlankAndOverlongIds() throws Exception {
		for (String candidate : new String[] {"", " ", "x".repeat(65)}) {
			MockHttpServletResponse response = new MockHttpServletResponse();

			filter.doFilter(requestWithId(candidate), response, chainCapturingMdc(new AtomicReference<>()));

			assertThat(response.getHeader(RequestIdFilter.HEADER)).isNotEqualTo(candidate)
					.matches("[A-Za-z0-9-]{1,64}");
		}
	}

	@Test
	void clearsTheMdcAfterTheRequestEvenWhenTheChainFails() {
		MockHttpServletResponse response = new MockHttpServletResponse();
		FilterChain failing = (req, res) -> {
			throw new IllegalStateException("boom");
		};

		assertThatThrownBy(() -> filter.doFilter(requestWithId("abc"), response, failing))
				.isInstanceOf(IllegalStateException.class);

		assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
	}

	private static MockHttpServletRequest requestWithId(String id) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
		request.addHeader(RequestIdFilter.HEADER, id);
		return request;
	}

	private static FilterChain chainCapturingMdc(AtomicReference<String> target) {
		return (req, res) -> target.set(MDC.get(RequestIdFilter.MDC_KEY));
	}

}
