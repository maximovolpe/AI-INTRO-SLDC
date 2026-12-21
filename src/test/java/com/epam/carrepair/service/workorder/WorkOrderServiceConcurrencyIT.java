package com.epam.carrepair.service.workorder;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.CustomerService;
import com.epam.carrepair.service.VehicleService;
import com.epam.carrepair.service.dto.VehicleRequest;
import com.epam.carrepair.service.dto.WorkOrderCreateRequest;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Proves that creating a work order cannot interleave with a customer delete or a vehicle ownership transfer in a way
 * that leaves an order contradicting them. Two real transactions on two threads commit to the shared in-memory database;
 * the rows are removed afterwards. No login is committed (the caller is a stubbed {@link CurrentActor}), so
 * {@code AdminBootstrapRunnerIT} is unaffected. All waits are bounded so a broken lock fails the test instead of hanging
 * the build.
 */
@SpringBootTest
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class WorkOrderServiceConcurrencyIT {

	private static final long WAIT_SECONDS = 10;

	/** How long the second thread is observed while it should be waiting for the first. */
	private static final long BLOCKED_OBSERVATION_MILLIS = 500;

	private static final String PHONE_A = "+34600777901";
	private static final String PHONE_B = "+34600777902";
	private static final String VIN = "WLCK2TEST00000001";
	private static final String ADVISOR_NAME = "Order Lock Admin";

	@MockitoBean
	private CurrentActor actor;

	@Autowired
	private WorkOrderService workOrderService;
	@Autowired
	private CustomerService customerService;
	@Autowired
	private VehicleService vehicleService;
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
	private Long customerAId;
	private Long customerBId;
	private Long vehicleId;

	@BeforeEach
	void seedCustomersVehicleAndAdvisor() {
		transaction = new TransactionTemplate(transactionManager);
		executor = Executors.newFixedThreadPool(2);
		Employee advisor = transaction.execute(status ->
				employees.save(TestData.employee().fullName(ADVISOR_NAME).role(Role.ADMIN).build()));
		transaction.executeWithoutResult(status -> {
			Customer a = customers.save(TestData.customer().fullName("Lock Customer A").phone(PHONE_A).build());
			Customer b = customers.save(TestData.customer().fullName("Lock Customer B").phone(PHONE_B).build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(a).vin(VIN).licensePlate("LCK-0002").build());
			customerAId = a.getId();
			customerBId = b.getId();
			vehicleId = vehicle.getId();
		});
		when(actor.role()).thenReturn(Role.ADMIN);
		when(actor.employeeId()).thenReturn(advisor.getId());
	}

	@AfterEach
	void removeTheCommittedRows() {
		executor.shutdownNow();
		jdbc.update("delete from work_order where vehicle_id in (select id from vehicle where vin = ?)", VIN);
		jdbc.update("delete from vehicle where vin = ?", VIN);
		jdbc.update("delete from customer where phone in (?, ?)", PHONE_A, PHONE_B);
		jdbc.update("delete from employee where full_name = ?", ADVISOR_NAME);
	}

	@Test
	void makesTheCustomerDeleteWaitForAnOrderThatIsBeingCreatedAndKeepsTheOrderReadable() throws Exception {
		CountDownLatch aHasCreatedTheOrder = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bHasDeleted = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			workOrderService.create(request());
			aHasCreatedTheOrder.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHasCreatedTheOrder.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A created the order").isTrue();

		Future<?> b = executor.submit(() -> {
			customerService.delete(customerAId);
			bHasDeleted.countDown();
		});

		assertThat(bHasDeleted.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the delete must wait while the order is not committed").isFalse();
		assertThat(b.isDone()).isFalse();

		releaseA.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);
		b.get(WAIT_SECONDS, TimeUnit.SECONDS);

		assertThat(jdbc.queryForObject("select count(*) from work_order where customer_id = ?", Integer.class, customerAId))
				.as("the order survives the soft-delete, which never removes orders").isEqualTo(1);
		assertThat(jdbc.queryForObject("select deleted from customer where id = ?", Boolean.class, customerAId)).isTrue();
		assertThat(jdbc.queryForObject("select deleted from vehicle where vin = ?", Boolean.class, VIN)).isTrue();
	}

	@Test
	void makesTheOrderCreationWaitForACustomerDeleteAndThenRefuseTheDeletedCustomer() throws Exception {
		CountDownLatch aHasDeletedTheCustomer = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bHasCreated = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			customerService.delete(customerAId);
			aHasDeletedTheCustomer.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHasDeletedTheCustomer.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A deleted the customer").isTrue();

		Future<?> b = executor.submit(() -> {
			workOrderService.create(request());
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
		assertThat(jdbc.queryForObject("select count(*) from work_order where customer_id = ?", Integer.class, customerAId))
				.isZero();
	}

	@Test
	void makesTheOrderCreationWaitForAnOwnershipTransferAndThenRefuseTheVehicleOfAnotherCustomer() throws Exception {
		CountDownLatch aHasTransferred = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bHasCreated = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			vehicleService.update(vehicleId, transferTo(customerBId));
			aHasTransferred.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHasTransferred.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A transferred the vehicle").isTrue();

		Future<?> b = executor.submit(() -> {
			workOrderService.create(request());
			bHasCreated.countDown();
		});

		assertThat(bHasCreated.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the creation must wait while the transfer is not committed").isFalse();
		assertThat(b.isDone()).isFalse();

		releaseA.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);

		assertThatThrownBy(() -> b.get(WAIT_SECONDS, TimeUnit.SECONDS))
				.isInstanceOf(ExecutionException.class)
				.hasCauseInstanceOf(ConflictException.class)
				.hasMessageContaining("does not belong");
		assertThat(jdbc.queryForObject("select count(*) from work_order where vehicle_id = ?", Integer.class, vehicleId))
				.isZero();
	}

	@Test
	void makesAnOwnershipTransferWaitForAnOrderThatIsBeingCreatedAndLeavesTheOrderUnderTheFormerOwner() throws Exception {
		CountDownLatch aHasCreatedTheOrder = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bHasTransferred = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			workOrderService.create(request());
			aHasCreatedTheOrder.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHasCreatedTheOrder.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A created the order").isTrue();

		Future<?> b = executor.submit(() -> {
			vehicleService.update(vehicleId, transferTo(customerBId));
			bHasTransferred.countDown();
		});

		assertThat(bHasTransferred.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the transfer must wait while the order is not committed").isFalse();
		assertThat(b.isDone()).isFalse();

		releaseA.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);
		b.get(WAIT_SECONDS, TimeUnit.SECONDS);

		assertThat(jdbc.queryForObject("select customer_id from work_order where vehicle_id = ?", Long.class, vehicleId))
				.as("the order keeps the customer it was placed under").isEqualTo(customerAId);
		assertThat(jdbc.queryForObject("select customer_id from vehicle where id = ?", Long.class, vehicleId))
				.isEqualTo(customerBId);
	}

	private WorkOrderCreateRequest request() {
		return new WorkOrderCreateRequest(customerAId, vehicleId, "Lock test", null, null);
	}

	private VehicleRequest transferTo(Long newOwnerId) {
		return new VehicleRequest(newOwnerId, "Toyota", "Corolla", 2018, VIN, "LCK-0002", 85_000, "Blue");
	}

	private static void awaitOrFail(CountDownLatch latch) {
		try {
			if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Timed out waiting for the test to release thread A");
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while holding the locks", e);
		}
	}

}
