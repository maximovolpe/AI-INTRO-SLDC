package com.epam.carrepair.config;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The runner against the real context: configuration binding, hashing and login. Non-transactional because the
 * runner commits; the administrator is removed again after every test so other tests never see it.
 */
@SpringBootTest(properties = {
		"app.bootstrap.admin.username=boot-admin",
		"app.bootstrap.admin.password=Bootstrap-Secret-42",
		"app.bootstrap.admin.full-name=Boot Administrator"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class AdminBootstrapRunnerIT {

	private static final String USERNAME = "boot-admin";
	private static final String PASSWORD = "Bootstrap-Secret-42";

	@Autowired
	private AdminBootstrapRunner runner;
	@Autowired
	private BootstrapProperties properties;
	@Autowired
	private UserAccountRepository accounts;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private MockMvc mockMvc;

	/** The context start already ran the runner; start every test from a system without logins. */
	@BeforeEach
	void startWithoutLogins() {
		removeTheAdministrator();
		assertThat(accounts.count()).isZero();
	}

	@AfterEach
	void removeTheAdministrator() {
		accounts.findByUsername(USERNAME).ifPresent(account -> {
			Long employeeId = account.getEmployee().getId();
			accounts.delete(account);
			accounts.flush();
			employees.deleteById(employeeId);
		});
	}

	@Test
	void bindsTheConfiguredCredentialsFromTheEnvironment() {
		assertThat(properties.isConfigured()).isTrue();
		assertThat(properties.username()).isEqualTo(USERNAME);
		assertThat(properties.fullName()).isEqualTo("Boot Administrator");
		assertThat(properties.toString()).doesNotContain(PASSWORD);
	}

	@Test
	void createsAnAdministratorWhoCanSignIn(CapturedOutput output) throws Exception {
		runner.run(null);

		UserAccount stored = accounts.findByUsername(USERNAME).orElseThrow();
		assertThat(stored.getRole()).isEqualTo(Role.ADMIN);
		assertThat(stored.isEnabled()).isTrue();
		assertThat(stored.getEmployee().getFullName()).isEqualTo("Boot Administrator");
		assertThat(stored.getEmployee().getRole()).isEqualTo(Role.ADMIN);
		assertThat(stored.getPasswordHash()).matches("\\$2[aby]\\$\\d{2}\\$.{53}");
		assertThat(passwordEncoder.matches(PASSWORD, stored.getPasswordHash())).isTrue();
		mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"" + USERNAME + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.role").value("ADMIN"));
		assertThat(output.getAll()).contains("Bootstrap administrator").doesNotContain(PASSWORD);
	}

	@Test
	void doesNothingTheSecondTimeBecauseALoginExists() {
		runner.run(null);
		long employeesBefore = employees.count();

		runner.run(null);

		assertThat(accounts.count()).isEqualTo(1);
		assertThat(employees.count()).isEqualTo(employeesBefore);
	}

}
