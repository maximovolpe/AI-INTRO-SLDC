package com.epam.carrepair.web;

import java.time.Instant;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.AuditLogEntry;
import com.epam.carrepair.repository.AuditLogRepository;
import com.epam.carrepair.security.AccountUserDetails;
import com.epam.carrepair.security.JwtService;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/audit-log} through the real filter chain and method security. Tokens come from {@link JwtService}
 * for accounts that exist only as claims, and every entry is created inside the test transaction and rolled back, so
 * nothing is left behind (in particular no login, which {@code AdminBootstrapRunnerIT} would notice).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuditLogControllerIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String PATH = "/api/audit-log";
	private static final String TYPE = "CTRL_ORDER";
	private static final Instant T0 = TestData.NOW;

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private AuditLogRepository auditLog;

	private String adminAuth;
	private String mechanicAuth;
	private String customerAuth;

	@BeforeEach
	void issueTokens() {
		adminAuth = token("ada", Role.ADMIN, 1L, null);
		mechanicAuth = token("mario", Role.MECHANIC, 2L, null);
		customerAuth = token("alice", Role.CUSTOMER, null, 3L);
	}

	// reading

	@Test
	void listsEntriesNewestFirstWithEveryField() throws Exception {
		auditLog.save(new AuditLogEntry("ada", 11L, T0, TYPE, 5L, "STATUS_CHANGE", "APPOINTMENT", "WORK_ORDER", null));
		auditLog.save(new AuditLogEntry("mario", 12L, T0.plusSeconds(60), TYPE, 5L, "STATUS_ROLLBACK", "READY",
				"IN_PROGRESS", "Wrong total"));

		mockMvc.perform(get(PATH).param("entityType", TYPE).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.totalElements").value(2))
				.andExpect(jsonPath("$.content[0].id").isNumber())
				.andExpect(jsonPath("$.content[0].actorUsername").value("mario"))
				.andExpect(jsonPath("$.content[0].actorAccountId").value(12))
				.andExpect(jsonPath("$.content[0].occurredAt").value("2026-12-16T10:01:00Z"))
				.andExpect(jsonPath("$.content[0].entityType").value(TYPE))
				.andExpect(jsonPath("$.content[0].entityId").value(5))
				.andExpect(jsonPath("$.content[0].action").value("STATUS_ROLLBACK"))
				.andExpect(jsonPath("$.content[0].oldValue").value("READY"))
				.andExpect(jsonPath("$.content[0].newValue").value("IN_PROGRESS"))
				.andExpect(jsonPath("$.content[0].reason").value("Wrong total"))
				.andExpect(jsonPath("$.content[1].actorUsername").value("ada"))
				.andExpect(jsonPath("$.content[1].reason").doesNotExist());
	}

	@Test
	void ordersEntriesWrittenInTheSameInstantByTheirIdNewestFirst() throws Exception {
		auditLog.save(entry("ada", 5L, "FIRST", T0));
		auditLog.save(entry("ada", 5L, "SECOND", T0));
		auditLog.save(entry("ada", 5L, "THIRD", T0));

		mockMvc.perform(get(PATH).param("entityType", TYPE).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].action").value("THIRD"))
				.andExpect(jsonPath("$.content[1].action").value("SECOND"))
				.andExpect(jsonPath("$.content[2].action").value("FIRST"));
	}

	@Test
	void filtersByEntityTypeIgnoringCaseAndByEntityId() throws Exception {
		auditLog.save(entry("ada", 5L, "A1", T0));
		auditLog.save(entry("ada", 6L, "A2", T0.plusSeconds(1)));
		auditLog.save(new AuditLogEntry("ada", null, T0, "CTRL_PAYMENT", 5L, "A3", null, null, null));

		mockMvc.perform(get(PATH).param("entityType", "ctrl_order").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("entityId", "5").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].action").value("A1"));
	}

	@Test
	void filtersByActor() throws Exception {
		auditLog.save(entry("ada", 5L, "A1", T0));
		auditLog.save(entry("mario", 5L, "A2", T0.plusSeconds(1)));

		mockMvc.perform(get(PATH).param("entityType", TYPE).param("actor", "mario").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].action").value("A2"));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("actor", "nobody").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(0))
				.andExpect(jsonPath("$.content").isEmpty());
	}

	@Test
	void filtersByTimeRangeWithBothBoundsInclusive() throws Exception {
		auditLog.save(entry("ada", 5L, "T0", T0));
		auditLog.save(entry("ada", 5L, "T10", T0.plusSeconds(10)));
		auditLog.save(entry("ada", 5L, "T20", T0.plusSeconds(20)));

		mockMvc.perform(get(PATH).param("entityType", TYPE).param("from", "2026-12-16T10:00:10Z")
						.param("to", "2026-12-16T10:00:20Z").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2))
				.andExpect(jsonPath("$.content[0].action").value("T20"))
				.andExpect(jsonPath("$.content[1].action").value("T10"));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("from", "2026-12-16T10:00:11Z")
						.header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("to", "2026-12-16T10:00:09Z")
						.header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("from", "2026-12-16T10:00:10Z")
						.param("to", "2026-12-16T10:00:10Z").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1));
	}

	@Test
	void combinesFiltersWithAnd() throws Exception {
		auditLog.save(entry("ada", 5L, "A1", T0));
		auditLog.save(entry("mario", 5L, "A2", T0.plusSeconds(1)));
		auditLog.save(entry("mario", 6L, "A3", T0.plusSeconds(2)));

		mockMvc.perform(get(PATH).param("entityType", TYPE).param("entityId", "5").param("actor", "mario")
						.param("from", "2026-12-16T10:00:00Z").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].action").value("A2"));
	}

	@Test
	void pagesTheEntries() throws Exception {
		for (int i = 0; i < 5; i++) {
			auditLog.save(entry("ada", 5L, "A" + i, T0.plusSeconds(i)));
		}

		mockMvc.perform(get(PATH).param("entityType", TYPE).param("page", "0").param("size", "2")
						.header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalElements").value(5))
				.andExpect(jsonPath("$.totalPages").value(3))
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].action").value("A4"))
				.andExpect(jsonPath("$.content[1].action").value("A3"));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("page", "2").param("size", "2")
						.header("Authorization", adminAuth))
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].action").value("A0"));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("page", "9").param("size", "2")
						.header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(5))
				.andExpect(jsonPath("$.content").isEmpty());
	}

	@Test
	void usesTheDefaultPageSizeAndCapsAnOversizedOne() throws Exception {
		mockMvc.perform(get(PATH).param("entityType", TYPE).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.size").value(20));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("size", "1000").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.size").value(100));
	}

	@Test
	void sortsByAWhitelistedFieldInTheRequestedDirection() throws Exception {
		auditLog.save(entry("ada", 5L, "B", T0));
		auditLog.save(entry("ada", 5L, "A", T0.plusSeconds(1)));

		mockMvc.perform(get(PATH).param("entityType", TYPE).param("sort", "action").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.content[0].action").value("A"));
		mockMvc.perform(get(PATH).param("entityType", TYPE).param("sort", "occurredAt,asc")
						.header("Authorization", adminAuth))
				.andExpect(jsonPath("$.content[0].action").value("B"));
	}

	// invalid parameters

	@Test
	void rejectsADateRangeThatEndsBeforeItStarts() throws Exception {
		mockMvc.perform(get(PATH).param("from", "2026-12-16T10:00:10Z").param("to", "2026-12-16T10:00:09Z")
						.header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors[0].field").value("from"))
				.andExpect(jsonPath("$.errors[0].message").value("from must not be after to"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"yesterday", "2026-12-16", "2026-13-40T10:00:00Z", "not a time"})
	void rejectsATimeThatIsNotAnInstant(String value) throws Exception {
		for (String parameter : new String[] {"from", "to"}) {
			mockMvc.perform(get(PATH).param(parameter, value).header("Authorization", adminAuth))
					.andExpect(status().isBadRequest())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		}
	}

	@ParameterizedTest
	@MethodSource("invalidFilters")
	void rejectsInvalidFilterValuesAsAProblemNamingTheField(String parameter, String value) throws Exception {
		mockMvc.perform(get(PATH).param(parameter, value).header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors[0].field").value(parameter));
	}

	static Stream<Arguments> invalidFilters() {
		return Stream.of(
				Arguments.of("entityType", ""),
				Arguments.of("entityType", "WORK ORDER"),
				Arguments.of("entityType", "1ORDER"),
				Arguments.of("entityType", "WORK-ORDER"),
				Arguments.of("entityType", "A".repeat(51)),
				Arguments.of("entityType", "x'; drop table audit_log; --"),
				Arguments.of("entityId", "0"),
				Arguments.of("entityId", "-5"),
				Arguments.of("actor", ""),
				Arguments.of("actor", "a".repeat(101)));
	}

	@ParameterizedTest
	@ValueSource(strings = {"abc", "1.5", "99999999999999999999"})
	void rejectsAnEntityIdThatIsNotANumber(String value) throws Exception {
		mockMvc.perform(get(PATH).param("entityId", value).header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@ParameterizedTest
	@MethodSource("invalidPaging")
	void rejectsInvalidPagingAndSortParameters(String parameter, String value) throws Exception {
		mockMvc.perform(get(PATH).param(parameter, value).header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.errors[0].field").value(parameter));
	}

	static Stream<Arguments> invalidPaging() {
		return Stream.of(
				Arguments.of("page", "-1"),
				Arguments.of("size", "0"),
				Arguments.of("sort", "password"),
				Arguments.of("sort", "occurredAt,sideways"),
				Arguments.of("sort", "occurredAt,asc,extra"),
				Arguments.of("sort", "actorAccountId"));
	}

	// access

	@ParameterizedTest
	@MethodSource("readRequests")
	void answers401WithoutAToken(String uri) throws Exception {
		mockMvc.perform(get(uri))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "unauthenticated"));
	}

	@ParameterizedTest
	@MethodSource("readRequests")
	void answers403ForAMechanic(String uri) throws Exception {
		mockMvc.perform(get(uri).header("Authorization", mechanicAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@ParameterizedTest
	@MethodSource("readRequests")
	void answers403ForACustomer(String uri) throws Exception {
		mockMvc.perform(get(uri).header("Authorization", customerAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	static Stream<String> readRequests() {
		return Stream.of(PATH, PATH + "?entityType=WORK_ORDER&entityId=1&actor=ada&page=0&size=5");
	}

	// insert-only

	@ParameterizedTest
	@ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
	void offersNoWayToWriteChangeOrDeleteEntriesOnTheCollection(String method) throws Exception {
		mockMvc.perform(request(HttpMethod.valueOf(method), PATH).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isMethodNotAllowed())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@ParameterizedTest
	@ValueSource(strings = {"GET", "POST", "PUT", "PATCH", "DELETE"})
	void hasNoEndpointForASingleEntry(String method) throws Exception {
		AuditLogEntry saved = auditLog.save(entry("ada", 5L, "A1", T0));

		mockMvc.perform(request(HttpMethod.valueOf(method), PATH + "/" + saved.getId())
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

		mockMvc.perform(get(PATH).param("entityType", TYPE).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].action").value("A1"));
	}

	@Test
	void leavesTheEntriesUntouchedWhenAnAdministratorTriesToChangeThem() throws Exception {
		auditLog.save(entry("ada", 5L, "A1", T0));

		mockMvc.perform(request(HttpMethod.DELETE, PATH).param("entityType", TYPE).header("Authorization", adminAuth))
				.andExpect(status().isMethodNotAllowed());

		mockMvc.perform(get(PATH).param("entityType", TYPE).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1));
	}

	private static AuditLogEntry entry(String actor, long entityId, String action, Instant at) {
		return new AuditLogEntry(actor, null, at, TYPE, entityId, action, null, null, null);
	}

	private String token(String username, Role role, Long employeeId, Long customerId) {
		AccountUserDetails details = new AccountUserDetails(username, "not-a-real-hash", 9000L + username.length(), role,
				employeeId, customerId, true);
		return "Bearer " + jwtService.issue(details).accessToken();
	}

}
