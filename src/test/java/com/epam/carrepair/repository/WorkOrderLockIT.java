package com.epam.carrepair.repository;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that {@code findByIdForUpdate} serialises concurrent writers on the same order. The test is deliberately
 * not transactional: two real transactions on two threads commit to the shared in-memory database, and the rows are
 * deleted again afterwards so other tests are unaffected. All waits are bounded so a broken lock fails the test
 * instead of hanging the build.
 */
@SpringBootTest
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class WorkOrderLockIT {

	private static final long WAIT_SECONDS = 10;

	/** How long thread B is observed while it should be blocked behind thread A. */
	private static final long BLOCKED_OBSERVATION_MILLIS = 500;

	@Autowired
	private WorkOrderRepository orders;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private VehicleRepository vehicles;

	@Autowired
	private EmployeeRepository employees;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private JdbcTemplate jdbc;

	private TransactionTemplate transaction;

	private ExecutorService executor;

	private Long orderId;

	private Long otherOrderId;

	@BeforeEach
	void seedTwoOrders() {
		transaction = new TransactionTemplate(transactionManager);
		executor = Executors.newFixedThreadPool(2);
		transaction.executeWithoutResult(status -> {
			Customer customer = customers.save(TestData.customer().phone("+34600555444").build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin("LOCKTEST000000001").licensePlate("LCK-0001")
					.build());
			Employee advisor = employees.save(TestData.employee().fullName("Lock Advisor").role(Role.ADMIN).build());
			orderId = orders.save(TestData.workOrder(customer, vehicle, advisor)).getId();
			otherOrderId = orders.save(TestData.workOrder(customer, vehicle, advisor)).getId();
		});
	}

	@AfterEach
	void removeTheCommittedRows() {
		executor.shutdownNow();
		jdbc.update("delete from work_order where id in (?, ?)", orderId, otherOrderId);
		jdbc.update("delete from vehicle where vin = 'LOCKTEST000000001'");
		jdbc.update("delete from customer where phone = '+34600555444'");
		jdbc.update("delete from employee where full_name = 'Lock Advisor'");
	}

	@Test
	void blocksASecondLockingReadUntilTheFirstTransactionCommitsAndThenShowsItsChange() throws Exception {
		CountDownLatch aHoldsTheLock = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bIsAboutToLock = new CountDownLatch(1);
		CountDownLatch bHasTheLock = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			WorkOrder order = orders.findByIdForUpdate(orderId).orElseThrow();
			aHoldsTheLock.countDown();
			awaitOrFail(releaseA);
			order.setComplaint("Changed by A");
		}));
		assertThat(aHoldsTheLock.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A acquired the lock").isTrue();

		Future<String> b = executor.submit(() -> transaction.execute(status -> {
			bIsAboutToLock.countDown();
			WorkOrder order = orders.findByIdForUpdate(orderId).orElseThrow();
			bHasTheLock.countDown();
			return order.getComplaint();
		}));
		assertThat(bIsAboutToLock.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("B started").isTrue();

		assertThat(bHasTheLock.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("B must stay blocked while A holds the lock").isFalse();
		assertThat(b.isDone()).isFalse();

		releaseA.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);
		String complaintSeenByB = b.get(WAIT_SECONDS, TimeUnit.SECONDS);

		assertThat(complaintSeenByB).isEqualTo("Changed by A");
		assertThat(bHasTheLock.getCount()).isZero();
		assertThat(jdbc.queryForObject("select complaint from work_order where id = ?", String.class, orderId))
				.isEqualTo("Changed by A");
	}

	@Test
	void doesNotBlockALockingReadOfAnotherOrder() throws Exception {
		CountDownLatch aHoldsTheLock = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			orders.findByIdForUpdate(orderId).orElseThrow();
			aHoldsTheLock.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHoldsTheLock.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A acquired the lock").isTrue();

		Future<Long> b = executor.submit(() -> transaction.execute(
				status -> orders.findByIdForUpdate(otherOrderId).orElseThrow().getId()));

		try {
			assertThat(b.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(otherOrderId);
		}
		finally {
			releaseA.countDown();
		}
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);
	}

	private static void awaitOrFail(CountDownLatch latch) {
		try {
			if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Timed out waiting for the test to release thread A");
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while holding the order lock", e);
		}
	}

}
