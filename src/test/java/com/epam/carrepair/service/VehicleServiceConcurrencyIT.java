package com.epam.carrepair.service;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.service.dto.VehicleRequest;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Proves that creating a vehicle and soft-deleting its owner cannot interleave in a way that leaves a live vehicle
 * under a deleted customer. Two real transactions on two threads commit to the shared in-memory database; the rows
 * are removed afterwards. No login is committed, so {@code AdminBootstrapRunnerIT} is unaffected. All waits are
 * bounded so a broken lock fails the test instead of hanging the build.
 */
@SpringBootTest
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class VehicleServiceConcurrencyIT {

	private static final long WAIT_SECONDS = 10;

	/** How long the second thread is observed while it should be waiting for the first. */
	private static final long BLOCKED_OBSERVATION_MILLIS = 500;

	private static final String PHONE = "+34600777888";
	private static final String VIN = "WLCK1TEST00000001";

	@Autowired
	private VehicleService vehicleService;

	@Autowired
	private CustomerService customerService;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private JdbcTemplate jdbc;

	private TransactionTemplate transaction;

	private ExecutorService executor;

	private Long customerId;

	@BeforeEach
	void seedACustomer() {
		transaction = new TransactionTemplate(transactionManager);
		executor = Executors.newFixedThreadPool(2);
		customerId = transaction.execute(status -> {
			Customer customer = customers.save(TestData.customer().fullName("Lock Customer").phone(PHONE).build());
			return customer.getId();
		});
	}

	@AfterEach
	void removeTheCommittedRows() {
		executor.shutdownNow();
		jdbc.update("delete from vehicle where vin = ?", VIN);
		jdbc.update("delete from customer where phone = ?", PHONE);
	}

	@Test
	void makesTheCustomerDeleteWaitForAVehicleThatIsBeingCreatedAndThenDeletesIt() throws Exception {
		CountDownLatch aHasCreatedTheVehicle = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bHasDeleted = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			vehicleService.create(request());
			aHasCreatedTheVehicle.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHasCreatedTheVehicle.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A created the vehicle").isTrue();

		Future<?> b = executor.submit(() -> {
			customerService.delete(customerId);
			bHasDeleted.countDown();
		});

		assertThat(bHasDeleted.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the delete must wait while the vehicle is not committed").isFalse();
		assertThat(b.isDone()).isFalse();

		releaseA.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);
		b.get(WAIT_SECONDS, TimeUnit.SECONDS);

		assertThat(jdbc.queryForObject("select deleted from vehicle where vin = ?", Boolean.class, VIN))
				.as("the vehicle that was created while the delete was in flight is swept by the cascade").isTrue();
		assertThat(jdbc.queryForObject("select deleted from customer where id = ?", Boolean.class, customerId)).isTrue();
	}

	@Test
	void makesTheVehicleCreationWaitForACustomerDeleteAndThenRefuseTheDeletedCustomer() throws Exception {
		CountDownLatch aHasDeletedTheCustomer = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bHasCreated = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			customerService.delete(customerId);
			aHasDeletedTheCustomer.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHasDeletedTheCustomer.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A deleted the customer").isTrue();

		Future<?> b = executor.submit(() -> {
			vehicleService.create(request());
			bHasCreated.countDown();
		});

		assertThat(bHasCreated.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the creation must wait while the delete is not committed").isFalse();
		assertThat(b.isDone()).isFalse();

		releaseA.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);

		assertThatThrownBy(() -> b.get(WAIT_SECONDS, TimeUnit.SECONDS))
				.isInstanceOf(ExecutionException.class)
				.hasCauseInstanceOf(ConflictException.class);
		assertThat(jdbc.queryForObject("select count(*) from vehicle where vin = ?", Integer.class, VIN)).isZero();
		assertThat(jdbc.queryForObject("select deleted from customer where id = ?", Boolean.class, customerId)).isTrue();
	}

	private VehicleRequest request() {
		return new VehicleRequest(customerId, "Toyota", "Corolla", 2018, VIN, "LCK-0001", 1_000, null);
	}

	private static void awaitOrFail(CountDownLatch latch) {
		try {
			if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Timed out waiting for the test to release thread A");
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while holding the customer lock", e);
		}
	}

}
