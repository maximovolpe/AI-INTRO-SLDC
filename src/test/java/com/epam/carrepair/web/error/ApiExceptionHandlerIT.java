package com.epam.carrepair.web.error;

import java.util.Set;

import com.epam.carrepair.config.ClockConfig;
import com.epam.carrepair.domain.workorder.IllegalTransitionException;
import com.epam.carrepair.domain.workorder.MissingReasonException;
import com.epam.carrepair.domain.workorder.PreconditionFailedException;
import com.epam.carrepair.domain.workorder.TransitionForbiddenException;
import com.epam.carrepair.security.SecurityConfig;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.web.PageRequests;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ApiExceptionHandlerIT.ProbeController.class)
@Import({ SecurityConfig.class, ClockConfig.class, ApiExceptionHandlerIT.ProbeController.class })
@WithMockUser
class ApiExceptionHandlerIT {

	private static final String REQUEST_ID = "req-4711";
	private static final String URN_PREFIX = "urn:car-repair:problem:";

	@Autowired
	private MockMvc mockMvc;

	@Test
	void mapsAnUnknownResourceTo404() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/not-found"));

		assertProblem(result, 404, "not-found", "/probe/not-found")
				.andExpect(jsonPath("$.detail").value("Customer 42 was not found"));
	}

	@Test
	void mapsAnIllegalTransitionTo409() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/illegal-transition"));

		assertProblem(result, 409, "illegal-transition", "/probe/illegal-transition")
				.andExpect(jsonPath("$.detail").value("APPOINTMENT -> CLOSED is not allowed"));
	}

	@Test
	void mapsAFailedPreconditionTo409() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/precondition-failed"));

		assertProblem(result, 409, "precondition-failed", "/probe/precondition-failed")
				.andExpect(jsonPath("$.detail").value("The outstanding balance must be zero"));
	}

	@Test
	void mapsAForbiddenTransitionTo403() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/transition-forbidden"));

		assertProblem(result, 403, "transition-forbidden", "/probe/transition-forbidden")
				.andExpect(jsonPath("$.detail").value("MECHANIC may not roll back"));
	}

	@Test
	void mapsAMissingReasonTo400() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/missing-reason"));

		assertProblem(result, 400, "missing-reason", "/probe/missing-reason")
				.andExpect(jsonPath("$.detail").value("A reason is required"));
	}

	@Test
	void mapsAccessDeniedTo403WithoutLeakingTheCause() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/access-denied"));

		assertProblem(result, 403, "access-denied", "/probe/access-denied")
				.andExpect(content().string(not(containsString("internal-policy-detail"))));
	}

	@Test
	void mapsAuthenticationFailureTo401WithoutLeakingTheCause() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/authentication"));

		assertProblem(result, 401, "unauthenticated", "/probe/authentication")
				.andExpect(content().string(not(containsString("internal-account-detail"))));
	}

	@Test
	void mapsAUniqueViolationTo409WithoutLeakingTheDatabaseMessage() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/data-integrity"));

		assertProblem(result, 409, "data-conflict", "/probe/data-integrity")
				.andExpect(content().string(not(containsString("uk_vehicle_vin"))))
				.andExpect(content().string(not(containsString("insert into"))));
	}

	@Test
	void mapsAnOptimisticLockFailureTo409() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/optimistic-lock"));

		assertProblem(result, 409, "concurrent-modification", "/probe/optimistic-lock");
	}

	@Test
	void mapsAnUnexpectedExceptionTo500WithAGenericDetail() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/unexpected"));

		assertProblem(result, 500, "internal-error", "/probe/unexpected")
				.andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
	}

	@Test
	void doesNotExposeExceptionClassNamesStackTracesOrSqlInA500() throws Exception {
		String body = mockMvc.perform(probe("/probe/unexpected"))
				.andExpect(status().isInternalServerError())
				.andReturn().getResponse().getContentAsString();

		assertThat(body)
				.doesNotContain("IllegalStateException")
				.doesNotContain("java.lang")
				.doesNotContain("com.epam")
				.doesNotContain("\tat ")
				.doesNotContain("stackTrace")
				.doesNotContain("trace")
				.doesNotContain("select * from secret_table")
				.doesNotContain("boom");
	}

	@Test
	void listsEachInvalidFieldOnceWithItsMessages() throws Exception {
		String body = "{\"name\":\"\",\"quantity\":0,\"note\":\"" + "x".repeat(11) + "\"}";

		ResultActions result = mockMvc.perform(post("/probe/validation")
				.header("X-Request-Id", REQUEST_ID)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body));

		assertProblem(result, 400, "validation-error", "/probe/validation")
				.andExpect(jsonPath("$.errors.length()").value(3))
				.andExpect(jsonPath("$.errors[0].field").value("name"))
				.andExpect(jsonPath("$.errors[1].field").value("note"))
				.andExpect(jsonPath("$.errors[2].field").value("quantity"))
				.andExpect(jsonPath("$.errors[0].message").value("must not be blank; size must be between 3 and 50"))
				.andExpect(jsonPath("$.errors[1].message").value("size must be between 0 and 10"))
				.andExpect(jsonPath("$.errors[2].message").value("must be greater than or equal to 1"));
	}

	@Test
	void mapsAConstraintViolationExceptionTo400WithTheFieldNames() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/constraint"));

		assertProblem(result, 400, "validation-error", "/probe/constraint")
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[0].field").value("name"))
				.andExpect(jsonPath("$.errors[1].field").value("quantity"))
				.andExpect(jsonPath("$.errors[0].message").value("must not be blank; size must be between 3 and 50"))
				.andExpect(jsonPath("$.errors[1].message").value("must be greater than or equal to 1"));
	}

	@Test
	void mapsAViolatedRequestParameterConstraintTo400() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/param").param("quantity", "0"));

		assertProblem(result, 400, "validation-error", "/probe/param")
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("quantity"))
				.andExpect(jsonPath("$.errors[0].message").value("must be greater than or equal to 1"));
	}

	@Test
	void mapsAnUnreadableBodyTo400WithoutEchoingTheParserMessage() throws Exception {
		ResultActions result = mockMvc.perform(post("/probe/validation")
				.header("X-Request-Id", REQUEST_ID)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"broken"));

		assertProblem(result, 400, "malformed-request", "/probe/validation")
				.andExpect(content().string(not(containsString("Unexpected end"))))
				.andExpect(content().string(not(containsString("tools.jackson"))));
	}

	@Test
	void mapsAMissingBodyTo400() throws Exception {
		ResultActions result = mockMvc.perform(post("/probe/validation")
				.header("X-Request-Id", REQUEST_ID)
				.contentType(MediaType.APPLICATION_JSON));

		assertProblem(result, 400, "malformed-request", "/probe/validation");
	}

	@Test
	void mapsATypeMismatchTo400() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/param").param("quantity", "abc"));

		assertProblem(result, 400, "bad-request", "/probe/param");
	}

	@Test
	void mapsAnUnknownPathTo404() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/does-not-exist"));

		assertProblem(result, 404, "not-found", "/probe/does-not-exist");
	}

	@Test
	void mapsAnUnsupportedMethodTo405() throws Exception {
		ResultActions result = mockMvc.perform(put("/probe/not-found")
				.header("X-Request-Id", REQUEST_ID));

		assertProblem(result, 405, "method-not-allowed", "/probe/not-found");
	}

	@Test
	void mapsAnInvalidPagingParameterTo400WithTheFieldName() throws Exception {
		ResultActions result = mockMvc.perform(probe("/probe/paging").param("sort", "password"));

		assertProblem(result, 400, "validation-error", "/probe/paging")
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("sort"));
	}

	@Test
	void rejectsAZeroPageSizeAndClampsAnOversizedOne() throws Exception {
		assertProblem(mockMvc.perform(probe("/probe/paging").param("size", "0")), 400, "validation-error",
				"/probe/paging")
				.andExpect(jsonPath("$.errors[0].field").value("size"));

		mockMvc.perform(probe("/probe/paging").param("size", "1000"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(100));
	}

	@Test
	void answersWithProblemJsonEvenWhenTheClientAsksForPlainJson() throws Exception {
		mockMvc.perform(get("/probe/not-found").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@Test
	void usesTheGeneratedRequestIdWhenTheClientSentNone() throws Exception {
		mockMvc.perform(get("/probe/not-found"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.requestId").isNotEmpty())
				.andExpect(header().exists("X-Request-Id"));
	}

	private static MockHttpServletRequestBuilder probe(String path) {
		return get(path).header("X-Request-Id", REQUEST_ID);
	}

	private static ResultActions assertProblem(ResultActions result, int status, String code, String instance)
			throws Exception {
		return result
				.andExpect(status().is(status))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + code))
				.andExpect(jsonPath("$.title").isNotEmpty())
				.andExpect(jsonPath("$.status").value(status))
				.andExpect(jsonPath("$.detail").isNotEmpty())
				.andExpect(jsonPath("$.instance").value(instance))
				.andExpect(jsonPath("$.requestId").value(REQUEST_ID));
	}

	record SampleRequest(@NotBlank @Size(min = 3, max = 50) String name, @Min(1) int quantity,
			@Size(max = 10) String note) {
	}

	/**
	 * Test-only controller: each endpoint throws one exception type so the mapping can be asserted in isolation.
	 */
	@RestController
	static class ProbeController {

		private final Validator validator;

		ProbeController(Validator validator) {
			this.validator = validator;
		}

		@GetMapping("/probe/not-found")
		String notFound() {
			throw ResourceNotFoundException.of("Customer", 42);
		}

		@GetMapping("/probe/illegal-transition")
		String illegalTransition() {
			throw new IllegalTransitionException("APPOINTMENT -> CLOSED is not allowed");
		}

		@GetMapping("/probe/precondition-failed")
		String preconditionFailed() {
			throw new PreconditionFailedException("The outstanding balance must be zero");
		}

		@GetMapping("/probe/transition-forbidden")
		String transitionForbidden() {
			throw new TransitionForbiddenException("MECHANIC may not roll back");
		}

		@GetMapping("/probe/missing-reason")
		String missingReason() {
			throw new MissingReasonException("A reason is required");
		}

		@GetMapping("/probe/access-denied")
		String accessDenied() {
			throw new AccessDeniedException("internal-policy-detail");
		}

		@GetMapping("/probe/authentication")
		String authentication() {
			throw new BadCredentialsException("internal-account-detail");
		}

		@GetMapping("/probe/data-integrity")
		String dataIntegrity() {
			throw new DataIntegrityViolationException(
					"could not execute statement [insert into vehicle ...] constraint [uk_vehicle_vin]");
		}

		@GetMapping("/probe/optimistic-lock")
		String optimisticLock() {
			throw new ObjectOptimisticLockingFailureException("WorkOrder", 7L);
		}

		@GetMapping("/probe/unexpected")
		String unexpected() {
			throw new IllegalStateException("boom: select * from secret_table");
		}

		@PostMapping("/probe/validation")
		String validation(@Valid @RequestBody SampleRequest request) {
			return request.name();
		}

		@GetMapping("/probe/constraint")
		String constraint() {
			Set<ConstraintViolation<SampleRequest>> violations = validator.validate(new SampleRequest(" ", 0, null));
			throw new ConstraintViolationException(violations);
		}

		@GetMapping("/probe/param")
		String param(@RequestParam @Min(1) int quantity) {
			return Integer.toString(quantity);
		}

		@GetMapping("/probe/paging")
		PagingEcho paging(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
				@RequestParam(required = false) String sort) {
			Pageable pageable = PageRequests.of(page, size, sort, Set.of("name"), Sort.by("name"));
			return new PagingEcho(pageable.getPageNumber(), pageable.getPageSize());
		}

	}

	record PagingEcho(int page, int size) {
	}

}
