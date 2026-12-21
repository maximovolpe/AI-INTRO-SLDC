package com.epam.carrepair.config;

import java.math.BigDecimal;
import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.epam.carrepair.domain.Role;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.EmployeeService;
import com.epam.carrepair.service.dto.EmployeeCreateRequest;
import com.epam.carrepair.service.dto.EmployeeResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapRunnerTest {

	private static final String PASSWORD = "Bootstrap-Secret-42";

	@Mock
	private UserAccountRepository accounts;
	@Mock
	private EmployeeService employeeService;

	private final Logger runnerLogger = (Logger) LoggerFactory.getLogger(AdminBootstrapRunner.class);
	private ListAppender<ILoggingEvent> logs;
	private Level originalLevel;

	@BeforeEach
	void captureLogs() {
		originalLevel = runnerLogger.getLevel();
		runnerLogger.setLevel(Level.DEBUG);
		logs = new ListAppender<>();
		logs.start();
		runnerLogger.addAppender(logs);
	}

	@AfterEach
	void releaseLogs() {
		runnerLogger.detachAppender(logs);
		runnerLogger.setLevel(originalLevel);
	}

	@Test
	void createsTheAdministratorWithTheConfiguredCredentialsWhenNoLoginExists() {
		when(accounts.count()).thenReturn(0L);
		when(employeeService.create(any(EmployeeCreateRequest.class))).thenReturn(
				new EmployeeResponse(7L, "Chief", Role.ADMIN, BigDecimal.ZERO.setScale(2), null, true, null));

		runner("boss", PASSWORD, "Chief").run(null);

		ArgumentCaptor<EmployeeCreateRequest> request = ArgumentCaptor.forClass(EmployeeCreateRequest.class);
		verify(employeeService).create(request.capture());
		assertThat(request.getValue().role()).isEqualTo(Role.ADMIN);
		assertThat(request.getValue().fullName()).isEqualTo("Chief");
		assertThat(request.getValue().account().username()).isEqualTo("boss");
		assertThat(request.getValue().account().password()).isEqualTo(PASSWORD);
		assertThat(messages()).anyMatch(message -> message.contains("boss") && message.contains("7"));
	}

	@Test
	void neverLogsThePassword() {
		when(accounts.count()).thenReturn(0L);
		when(employeeService.create(any(EmployeeCreateRequest.class))).thenReturn(
				new EmployeeResponse(7L, "Chief", Role.ADMIN, BigDecimal.ZERO.setScale(2), null, true, null));

		AdminBootstrapRunner runner = runner("boss", PASSWORD, "Chief");
		runner.run(null);

		assertThat(logs.list).isNotEmpty();
		assertThat(messages()).noneMatch(message -> message.contains(PASSWORD));
		assertThat(logs.list).noneMatch(event -> event.getThrowableProxy() != null);
		assertThat(properties("boss", PASSWORD, "Chief").toString()).doesNotContain(PASSWORD);
	}

	@Test
	void doesNothingWhenALoginExistsEvenIfCredentialsAreConfigured() {
		when(accounts.count()).thenReturn(1L);

		runner("boss", PASSWORD, "Chief").run(null);

		verifyNoInteractions(employeeService);
		assertThat(logs.list).noneMatch(event -> event.getLevel().isGreaterOrEqual(Level.WARN));
	}

	@Test
	void doesNothingAndWarnsWhenNoLoginExistsAndNoCredentialsAreConfigured() {
		when(accounts.count()).thenReturn(0L);

		runner(null, null, null).run(null);

		verifyNoInteractions(employeeService);
		assertThat(logs.list).anyMatch(event -> event.getLevel() == Level.WARN
				&& event.getFormattedMessage().contains("app.bootstrap.admin"));
	}

	@Test
	void treatsBlankCredentialsAsNotConfigured() {
		when(accounts.count()).thenReturn(0L);

		runner("  ", "", null).run(null);

		verifyNoInteractions(employeeService);
		assertThat(logs.list).anyMatch(event -> event.getLevel() == Level.WARN);
	}

	@Test
	void treatsAUsernameWithoutAPasswordAsNotConfigured() {
		when(accounts.count()).thenReturn(0L);

		runner("boss", null, null).run(null);

		verify(employeeService, never()).create(any());
		assertThat(logs.list).anyMatch(event -> event.getLevel() == Level.WARN);
	}

	@Test
	void toleratesAnotherInstanceCreatingTheAdministratorFirst() {
		when(accounts.count()).thenReturn(0L);
		when(employeeService.create(any(EmployeeCreateRequest.class))).thenThrow(new ConflictException("taken"));

		runner("boss", PASSWORD, null).run(null);

		assertThat(logs.list).noneMatch(event -> event.getLevel().isGreaterOrEqual(Level.WARN));
	}

	@Test
	void toleratesAConstraintViolationFromARacingInstance() {
		when(accounts.count()).thenReturn(0L);
		when(employeeService.create(any(EmployeeCreateRequest.class)))
				.thenThrow(new DataIntegrityViolationException("duplicate key"));

		runner("boss", PASSWORD, null).run(null);

		assertThat(logs.list).noneMatch(event -> event.getLevel().isGreaterOrEqual(Level.WARN));
	}

	@Test
	void usesTheDefaultNameWhenNoneIsConfigured() {
		assertThat(properties("boss", PASSWORD, null).fullName()).isEqualTo("Administrator");
		assertThat(properties("boss", PASSWORD, "  ").fullName()).isEqualTo("Administrator");
	}

	@Test
	void rejectsAPasswordThatIsTooShortAtBindingTime() {
		assertThatThrownBy(() -> properties("boss", "short", null)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("at least 8")
				.hasMessageNotContaining("short");
	}

	@Test
	void rejectsAPasswordBeyondWhatBcryptReads() {
		assertThatThrownBy(() -> properties("boss", "x".repeat(73), null)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsAUsernameWithUnsupportedCharacters() {
		assertThatThrownBy(() -> properties("bo ss", PASSWORD, null)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("username");
		assertThatThrownBy(() -> properties("ab", PASSWORD, null)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void keepsWhitespaceThatIsPartOfThePassword() {
		assertThat(properties("boss", "  spaced password  ", null).password()).isEqualTo("  spaced password  ");
	}

	private AdminBootstrapRunner runner(String username, String password, String fullName) {
		return new AdminBootstrapRunner(properties(username, password, fullName), accounts, employeeService);
	}

	private static BootstrapProperties properties(String username, String password, String fullName) {
		return new BootstrapProperties(username, password, fullName);
	}

	private List<String> messages() {
		return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
	}

}
