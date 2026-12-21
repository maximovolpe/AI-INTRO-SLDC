package com.epam.carrepair.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(AuthControllerIT.AdminProbeController.class)
@ExtendWith(OutputCaptureExtension.class)
class AuthControllerIT {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String REQUEST_ID = "req-auth-1";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private UserAccountRepository accounts;
	@Autowired
	private JwtProperties jwtProperties;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private Clock clock;

	private Employee adminEmployee;
	private Employee mechanicEmployee;
	private Customer customer;

	@BeforeEach
	void createAccounts() {
		adminEmployee = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		mechanicEmployee = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		customer = customers.save(TestData.customer().build());
		accounts.save(UserAccount.forEmployee("ada", passwordEncoder.encode(PASSWORD), adminEmployee));
		accounts.save(UserAccount.forEmployee("mario", passwordEncoder.encode(PASSWORD), mechanicEmployee));
		accounts.save(UserAccount.forCustomer("alice", passwordEncoder.encode(PASSWORD), customer.getId()));
	}

	@Test
	void issuesATokenForCorrectCredentials() throws Exception {
		MvcResult result = login("ada", PASSWORD)
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.tokenType").value("Bearer"))
				.andExpect(jsonPath("$.expiresIn").value(jwtProperties.ttl().toSeconds()))
				.andExpect(jsonPath("$.username").value("ada"))
				.andExpect(jsonPath("$.role").value("ADMIN"))
				.andReturn();

		String token = tokenOf(result);
		assertThat(jwtService.parse(token).getSubject()).isEqualTo("ada");
	}

	@Test
	void givesTheSameAnswerForAWrongPasswordAndAnUnknownUser() throws Exception {
		MvcResult wrongPassword = login("ada", "Wrong-Password-1").andReturn();
		MvcResult unknownUser = login("nobody", PASSWORD).andReturn();

		assertUnauthenticatedProblem(wrongPassword, "/api/auth/login");
		assertUnauthenticatedProblem(unknownUser, "/api/auth/login");
		assertThat(unknownUser.getResponse().getContentAsString())
				.isEqualTo(wrongPassword.getResponse().getContentAsString());
	}

	@Test
	void rejectsADisabledAccountEvenWithTheRightPassword() throws Exception {
		UserAccount disabled = accounts.findByUsername("mario").orElseThrow();
		disabled.setEnabled(false);
		accounts.saveAndFlush(disabled);

		MvcResult disabledLogin = login("mario", PASSWORD).andReturn();
		MvcResult wrongPassword = login("ada", "Wrong-Password-1").andReturn();

		assertUnauthenticatedProblem(disabledLogin, "/api/auth/login");
		assertThat(disabledLogin.getResponse().getContentAsString())
				.isEqualTo(wrongPassword.getResponse().getContentAsString());
	}

	@Test
	void rejectsALoginWithoutUsernameOrPasswordAsAValidationProblem() throws Exception {
		mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"\",\"password\":\"\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors.length()").value(2));
	}

	@Test
	void rejectsARequestWithoutATokenAsAProblem() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/auth/me").header("X-Request-Id", REQUEST_ID))
				.andExpect(header().string("WWW-Authenticate", "Bearer"))
				.andReturn();

		assertUnauthenticatedProblem(result, "/api/auth/me");
		assertThat(result.getResponse().getContentAsString()).contains("\"requestId\":\"" + REQUEST_ID + "\"");
	}

	@Test
	void rejectsAMalformedTokenAsAProblem() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer not.a.token"))
				.andReturn();

		assertUnauthenticatedProblem(result, "/api/auth/me");
	}

	@Test
	void rejectsAnExpiredTokenAsAProblem() throws Exception {
		JwtService past = new JwtService(jwtProperties, Clock.fixed(clock.instant().minus(Duration.ofDays(1)), ZoneOffset.UTC));
		String expired = past.issue(accountDetails("ada", Role.ADMIN)).accessToken();

		MvcResult result = mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + expired))
				.andReturn();

		assertUnauthenticatedProblem(result, "/api/auth/me");
	}

	@Test
	void rejectsATokenSignedWithAnotherSecretAsAProblem() throws Exception {
		JwtService foreign = new JwtService(new JwtProperties("foreign-signing-key-0123456789abcdef-xx",
				jwtProperties.ttl()), clock);
		String forged = foreign.issue(accountDetails("ada", Role.ADMIN)).accessToken();

		MvcResult result = mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + forged))
				.andReturn();

		assertUnauthenticatedProblem(result, "/api/auth/me");
	}

	@Test
	void rejectsATokenWhosePayloadWasEditedAsAProblem() throws Exception {
		String[] parts = tokenOf(login("mario", PASSWORD).andReturn()).split("\\.");
		String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
				("{\"sub\":\"mario\",\"role\":\"ADMIN\",\"accountId\":1,\"exp\":" + (clock.instant().getEpochSecond() + 600)
						+ "}").getBytes(StandardCharsets.UTF_8));

		MvcResult result = mockMvc.perform(get("/api/auth/me")
						.header("Authorization", "Bearer " + parts[0] + "." + payload + "." + parts[2]))
				.andReturn();

		assertUnauthenticatedProblem(result, "/api/auth/me");
	}

	@Test
	void letsAnAdminTokenReachAnAdminOnlyEndpoint() throws Exception {
		mockMvc.perform(get("/test/admin-only").header("Authorization", bearer("ada")))
				.andExpect(status().isOk())
				.andExpect(content().string("admin area"));
	}

	@Test
	void refusesAMechanicTokenOnAnAdminOnlyEndpointThroughMethodSecurity() throws Exception {
		mockMvc.perform(get("/test/admin-only").header("Authorization", bearer("mario")).header("X-Request-Id", REQUEST_ID))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"))
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.instance").value("/test/admin-only"))
				.andExpect(jsonPath("$.requestId").value(REQUEST_ID));
	}

	@Test
	void refusesAMechanicTokenInTheFilterChain() throws Exception {
		mockMvc.perform(get("/actuator/env").header("Authorization", bearer("mario")).header("X-Request-Id", REQUEST_ID))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"))
				.andExpect(jsonPath("$.title").isNotEmpty())
				.andExpect(jsonPath("$.detail").isNotEmpty())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.instance").value("/actuator/env"))
				.andExpect(jsonPath("$.requestId").value(REQUEST_ID));
	}

	@Test
	void letsAnAdminPastTheActuatorGuardInTheFilterChain() throws Exception {
		int status = mockMvc.perform(get("/actuator/env").header("Authorization", bearer("ada")))
				.andReturn().getResponse().getStatus();

		assertThat(status).isNotIn(401, 403);
	}

	@Test
	void requiresAuthenticationForTheActuatorGuardInTheFilterChain() throws Exception {
		MvcResult result = mockMvc.perform(get("/actuator/env")).andReturn();

		assertUnauthenticatedProblem(result, "/actuator/env");
	}

	@Test
	void keepsTheHealthEndpointPublic() throws Exception {
		mockMvc.perform(get("/actuator/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	void describesAnAdminCallerOnMe() throws Exception {
		mockMvc.perform(get("/api/auth/me").header("Authorization", bearer("ada")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.username").value("ada"))
				.andExpect(jsonPath("$.role").value("ADMIN"))
				.andExpect(jsonPath("$.accountId").value(accounts.findByUsername("ada").orElseThrow().getId()))
				.andExpect(jsonPath("$.employeeId").value(adminEmployee.getId()))
				.andExpect(jsonPath("$.customerId").doesNotExist());
	}

	@Test
	void describesAMechanicCallerOnMe() throws Exception {
		mockMvc.perform(get("/api/auth/me").header("Authorization", bearer("mario")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.role").value("MECHANIC"))
				.andExpect(jsonPath("$.employeeId").value(mechanicEmployee.getId()))
				.andExpect(jsonPath("$.customerId").doesNotExist());
	}

	@Test
	void describesACustomerCallerOnMe() throws Exception {
		mockMvc.perform(get("/api/auth/me").header("Authorization", bearer("alice")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.username").value("alice"))
				.andExpect(jsonPath("$.role").value("CUSTOMER"))
				.andExpect(jsonPath("$.customerId").value(customer.getId()))
				.andExpect(jsonPath("$.employeeId").doesNotExist());
	}

	@Test
	void acceptsALoginThatCarriesAStaleToken() throws Exception {
		mockMvc.perform(post("/api/auth/login").header("Authorization", "Bearer stale.token.value")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"ada\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk());
	}

	@Test
	void usesBcryptForPasswordHashes() {
		String hash = passwordEncoder.encode(PASSWORD);

		assertThat(passwordEncoder).isInstanceOf(BCryptPasswordEncoder.class);
		assertThat(hash).matches("\\$2[aby]\\$\\d{2}\\$.{53}");
		assertThat(accounts.findByUsername("ada").orElseThrow().getPasswordHash()).startsWith("$2");
		assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue();
	}

	@Test
	void neverLogsThePasswordOrTheTokenAroundLogins(CapturedOutput output) throws Exception {
		String badPassword = "Wrong-Marker-Pa55word";

		login("ada", badPassword);
		login("nobody", badPassword);
		String token = tokenOf(login("ada", PASSWORD).andReturn());
		mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token)).andReturn();

		assertThat(output.getAll())
				.contains("Login rejected")
				.doesNotContain(badPassword)
				.doesNotContain(PASSWORD)
				.doesNotContain(token)
				.doesNotContain(token.substring(token.lastIndexOf('.') + 1))
				.doesNotContain(jwtProperties.secret());
	}

	private ResultActions login(String username, String password) throws Exception {
		return mockMvc.perform(post("/api/auth/login").header("X-Request-Id", REQUEST_ID)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
	}

	private String bearer(String username) throws Exception {
		return "Bearer " + tokenOf(login(username, PASSWORD).andReturn());
	}

	private String tokenOf(MvcResult result) throws Exception {
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		String body = result.getResponse().getContentAsString();
		int start = body.indexOf("\"accessToken\":\"") + "\"accessToken\":\"".length();
		return body.substring(start, body.indexOf('"', start));
	}

	private static AccountUserDetails accountDetails(String username, Role role) {
		return new AccountUserDetails(username, "unused", 1L, role, 1L, null, true);
	}

	private static void assertUnauthenticatedProblem(MvcResult result, String instance) throws Exception {
		assertThat(result.getResponse().getStatus()).isEqualTo(401);
		assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
		String body = result.getResponse().getContentAsString();
		assertThat(body).contains("\"type\":\"" + URN_PREFIX + "unauthenticated\"")
				.contains("\"status\":401")
				.contains("\"instance\":\"" + instance + "\"")
				.contains("\"title\":")
				.contains("\"detail\":")
				.contains("\"requestId\":");
	}

	@RestController
	public static class AdminProbeController {

		@GetMapping("/test/admin-only")
		@PreAuthorize("hasRole('ADMIN')")
		public String adminOnly() {
			return "admin area";
		}

	}

}
