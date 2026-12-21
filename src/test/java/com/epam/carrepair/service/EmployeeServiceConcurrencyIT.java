package com.epam.carrepair.service;

import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.service.dto.EmployeeAccountRequest;
import com.epam.carrepair.service.dto.EmployeeCreateRequest;
import com.epam.carrepair.service.dto.EmployeeUpdateRequest;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Two threads, real transactions, real locks: the last-administrator rule must hold when two administrators remove
 * each other at the same moment. Non-transactional on purpose; the rows it commits are removed again.
 */
@SpringBootTest
@Timeout(60)
class EmployeeServiceConcurrencyIT {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String USERNAME_A = "race-admin-a";
	private static final String USERNAME_B = "race-admin-b";

	@Autowired
	private EmployeeService service;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private UserAccountRepository accounts;
	@Autowired
	private PlatformTransactionManager transactionManager;

	private final ExecutorService executor = Executors.newFixedThreadPool(2);

	private Long adminA;
	private Long adminB;

	@BeforeEach
	void createTwoAdministrators() {
		cleanUp();
		adminA = service.create(adminRequest("Race Admin A", USERNAME_A)).id();
		adminB = service.create(adminRequest("Race Admin B", USERNAME_B)).id();
	}

	@AfterEach
	void removeTheAdministrators() {
		executor.shutdownNow();
		cleanUp();
	}

	@Test
	void letsOnlyOneOfTwoAdministratorsRemoveTheOtherWhenBothTryAtTheSameTime() throws Exception {
		CountDownLatch firstHasChanged = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		Future<?> first = executor.submit(() -> transaction.executeWithoutResult(status -> {
			service.update(adminA, deactivation("Race Admin A"));
			firstHasChanged.countDown();
			await(releaseFirst);
		}));
		assertThat(firstHasChanged.await(10, TimeUnit.SECONDS)).isTrue();
		Future<Throwable> second = executor.submit(() -> {
			try {
				service.update(adminB, deactivation("Race Admin B"));
				return null;
			}
			catch (Throwable ex) {
				return ex;
			}
		});

		assertThatThrownBy(() -> second.get(500, TimeUnit.MILLISECONDS))
				.as("the second administrator must wait while the first change is uncommitted")
				.isInstanceOf(TimeoutException.class);
		releaseFirst.countDown();
		first.get(10, TimeUnit.SECONDS);

		assertThat(second.get(10, TimeUnit.SECONDS))
				.as("the second change sees the first and is refused")
				.isInstanceOf(ConflictException.class);
		assertThat(employees.findById(adminA)).hasValueSatisfying(employee -> assertThat(employee.isActive()).isFalse());
		assertThat(employees.findById(adminB)).hasValueSatisfying(employee -> assertThat(employee.isActive()).isTrue());
		assertThat(accounts.findByUsername(USERNAME_A)).hasValueSatisfying(account -> assertThat(account.isEnabled()).isFalse());
		assertThat(accounts.findByUsername(USERNAME_B)).hasValueSatisfying(account -> assertThat(account.isEnabled()).isTrue());
	}

	@Test
	void letsTheSecondAdministratorBeRemovedOnceTheFirstChangeWasRolledBack() throws Exception {
		CountDownLatch firstHasChanged = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		Future<?> first = executor.submit(() -> transaction.executeWithoutResult(status -> {
			service.update(adminA, deactivation("Race Admin A"));
			firstHasChanged.countDown();
			await(releaseFirst);
			status.setRollbackOnly();
		}));
		assertThat(firstHasChanged.await(10, TimeUnit.SECONDS)).isTrue();
		Future<?> second = executor.submit(() -> service.update(adminB, deactivation("Race Admin B")));

		assertThatThrownBy(() -> second.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
		releaseFirst.countDown();
		first.get(10, TimeUnit.SECONDS);
		second.get(10, TimeUnit.SECONDS);

		assertThat(employees.findById(adminA)).hasValueSatisfying(employee -> assertThat(employee.isActive()).isTrue());
		assertThat(employees.findById(adminB)).hasValueSatisfying(employee -> assertThat(employee.isActive()).isFalse());
	}

	private static void await(CountDownLatch latch) {
		try {
			if (!latch.await(20, TimeUnit.SECONDS)) {
				throw new IllegalStateException("latch was not released");
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private static EmployeeCreateRequest adminRequest(String name, String username) {
		return new EmployeeCreateRequest(name, Role.ADMIN, BigDecimal.ZERO, null,
				new EmployeeAccountRequest(username, PASSWORD));
	}

	private static EmployeeUpdateRequest deactivation(String name) {
		return new EmployeeUpdateRequest(name, Role.ADMIN, BigDecimal.ZERO, null, false);
	}

	private void cleanUp() {
		for (String username : new String[] {USERNAME_A, USERNAME_B}) {
			accounts.findByUsername(username).ifPresent(account -> {
				Long employeeId = account.getEmployee().getId();
				accounts.delete(account);
				accounts.flush();
				employees.deleteById(employeeId);
			});
		}
	}

}
