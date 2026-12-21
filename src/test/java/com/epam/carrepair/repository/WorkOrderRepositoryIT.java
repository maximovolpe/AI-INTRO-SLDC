package com.epam.carrepair.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.money.OrderTotalCalculator;
import com.epam.carrepair.domain.money.PricedLine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.AuditLogEntry;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.LineItem;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.Payment;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.entity.WorkOrderPhoto;
import com.epam.carrepair.support.TestData;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against the test profile database (H2 in PostgreSQL mode, schema from the real Flyway migrations) with
 * {@code ddl-auto=validate}, so a context that starts proves the mappings of the work-order aggregate agree with V2.
 * Every test is rolled back by the {@code @DataJpaTest} transaction.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class WorkOrderRepositoryIT {

	@Autowired
	private WorkOrderRepository orders;

	@Autowired
	private LineItemRepository lines;

	@Autowired
	private PaymentRepository payments;

	@Autowired
	private WorkOrderPhotoRepository photos;

	@Autowired
	private AuditLogRepository auditLog;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private VehicleRepository vehicles;

	@Autowired
	private EmployeeRepository employees;

	@Autowired
	private UserAccountRepository accounts;

	@Autowired
	private RepairServiceRepository services;

	@Autowired
	private PartRepository parts;

	@Autowired
	private TestEntityManager entityManager;

	@Value("${spring.jpa.hibernate.ddl-auto}")
	private String ddlAuto;

	@Test
	void validatesTheMappingsAgainstTheMigration() {
		assertThat(ddlAuto).isEqualTo("validate");
	}

	@Test
	void persistsAnOrderWithAServiceLineAndAPartLineAndReloadsThemAtScaleTwo() {
		Fixture f = fixture();
		RepairService service = services.save(TestData.repairService().price("49.90").build());
		Part part = parts.save(TestData.part().salePrice("12.99").build());
		WorkOrder order = TestData.workOrder(f.customer, f.vehicle, f.advisor);
		order.setMechanic(f.advisor);
		order.setComplaint("Oil leak");
		order.setDiagnosticNotes("Gasket worn");
		order.setStartedAt(TestData.NOW.plusSeconds(60));
		orders.save(order);
		lines.save(LineItem.forService(order, service, new BigDecimal("2"), new BigDecimal("49.9"), f.advisor,
				TestData.NOW));
		lines.save(TestData.partLine(order, part, "1.5", "12.99"));
		BigDecimal expectedTotal = OrderTotalCalculator.total(List.of(
				new PricedLine(new BigDecimal("2"), new BigDecimal("49.90")),
				new PricedLine(new BigDecimal("1.5"), new BigDecimal("12.99"))));
		order.setTotal(expectedTotal);
		flushAndClear();

		WorkOrder loaded = orders.findById(order.getId()).orElseThrow();
		List<LineItem> loadedLines = lines.findByWorkOrderIdOrderByIdAsc(order.getId());

		assertThat(loaded.getStatus()).isEqualTo(WorkOrderStatus.APPOINTMENT);
		assertThat(loaded.getComplaint()).isEqualTo("Oil leak");
		assertThat(loaded.getDiagnosticNotes()).isEqualTo("Gasket worn");
		assertThat(loaded.getIntakeDate()).isEqualTo(TestData.NOW);
		assertThat(loaded.getCreatedAt()).isEqualTo(TestData.NOW);
		assertThat(loaded.getStartedAt()).isEqualTo(TestData.NOW.plusSeconds(60));
		assertThat(loaded.getReadyAt()).isNull();
		assertThat(loaded.getCustomer().getId()).isEqualTo(f.customer.getId());
		assertThat(loaded.getVehicle().getId()).isEqualTo(f.vehicle.getId());
		assertThat(loaded.getAdvisor().getId()).isEqualTo(f.advisor.getId());
		assertThat(loaded.getMechanic().getId()).isEqualTo(f.advisor.getId());
		assertThat(loaded.getTotal()).isEqualByComparingTo("119.29");
		assertThat(loaded.getTotal().scale()).isEqualTo(2);
		assertThat(loadedLines).hasSize(2);
		LineItem serviceLine = loadedLines.get(0);
		assertThat(serviceLine.isServiceLine()).isTrue();
		assertThat(serviceLine.getService().getId()).isEqualTo(service.getId());
		assertThat(serviceLine.getPart()).isNull();
		assertThat(serviceLine.getQuantity()).isEqualByComparingTo("2.00");
		assertThat(serviceLine.getQuantity().scale()).isEqualTo(2);
		assertThat(serviceLine.getUnitPrice()).isEqualByComparingTo("49.90");
		assertThat(serviceLine.getUnitPrice().scale()).isEqualTo(2);
		assertThat(serviceLine.getPerformedBy().getId()).isEqualTo(f.advisor.getId());
		assertThat(serviceLine.getPerformedAt()).isEqualTo(TestData.NOW);
		LineItem partLine = loadedLines.get(1);
		assertThat(partLine.isServiceLine()).isFalse();
		assertThat(partLine.getPart().getId()).isEqualTo(part.getId());
		assertThat(partLine.getService()).isNull();
		assertThat(partLine.getQuantity()).isEqualByComparingTo("1.50");
		assertThat(partLine.getQuantity().scale()).isEqualTo(2);
		assertThat(partLine.getUnitPrice()).isEqualByComparingTo("12.99");
		assertThat(partLine.getPerformedBy()).isNull();
	}

	@Test
	void fetchesTheCatalogueEntriesOfLinesThroughTheEntityGraph() {
		Fixture f = fixture();
		RepairService service = services.save(TestData.repairService().build());
		Part part = parts.save(TestData.part().build());
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		lines.save(TestData.serviceLine(order, service, "1", "49.90"));
		lines.save(TestData.partLine(order, part, "1", "12.99"));
		flushAndClear();

		List<LineItem> loaded = lines.findByWorkOrderIdOrderByIdAsc(order.getId());

		assertThat(Hibernate.isInitialized(loaded.get(0).getService())).isTrue();
		assertThat(Hibernate.isInitialized(loaded.get(1).getPart())).isTrue();
		assertThat(lines.findByIdAndWorkOrderId(loaded.get(0).getId(), order.getId())).isPresent();
		assertThat(lines.findByIdAndWorkOrderId(loaded.get(0).getId(), order.getId() + 1)).isEmpty();
	}

	@Test
	void sumsPaymentsToZeroPointZeroZeroWhenThereAreNone() {
		Fixture f = fixture();
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		flushAndClear();

		BigDecimal sum = payments.sumAmountByWorkOrderId(order.getId());

		assertThat(sum).isEqualByComparingTo("0.00");
		assertThat(sum.scale()).isEqualTo(2);
		assertThat(payments.existsByWorkOrderId(order.getId())).isFalse();
	}

	@Test
	void sumsOnePaymentExactly() {
		Fixture f = fixture();
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		payments.save(TestData.payment(order, "19.99", f.account));
		flushAndClear();

		BigDecimal sum = payments.sumAmountByWorkOrderId(order.getId());

		assertThat(sum).isEqualByComparingTo("19.99");
		assertThat(sum.scale()).isEqualTo(2);
		assertThat(payments.existsByWorkOrderId(order.getId())).isTrue();
	}

	@Test
	void sumsManyPaymentsExactlyAndOnlyForTheRequestedOrder() {
		Fixture f = fixture();
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		WorkOrder other = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		payments.save(TestData.payment(order, "0.10", f.account));
		payments.save(TestData.payment(order, "0.20", f.account));
		payments.save(TestData.payment(order, "10.05", f.account));
		payments.save(TestData.payment(other, "500.00", f.account));
		flushAndClear();

		BigDecimal sum = payments.sumAmountByWorkOrderId(order.getId());

		assertThat(sum).isEqualByComparingTo("10.35");
		assertThat(sum.scale()).isEqualTo(2);
		assertThat(payments.sumAmountByWorkOrderId(other.getId())).isEqualByComparingTo("500.00");
		assertThat(payments.existsByWorkOrderId(order.getId())).isTrue();
		assertThat(payments.existsByWorkOrderId(other.getId() + 1)).isFalse();
	}

	@Test
	void pagesThePaymentsOfAnOrderWithTheRecordingLogin() {
		Fixture f = fixture();
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		for (int i = 1; i <= 3; i++) {
			payments.save(TestData.payment(order, i + ".00", f.account));
		}
		flushAndClear();

		Page<Payment> page = payments.findByWorkOrderId(order.getId(), PageRequest.of(0, 2, Sort.by("id")));

		assertThat(page.getTotalElements()).isEqualTo(3);
		assertThat(page.getContent()).hasSize(2);
		assertThat(page.getContent().get(0).getAmount()).isEqualByComparingTo("1.00");
		assertThat(Hibernate.isInitialized(page.getContent().get(0).getRecordedBy())).isTrue();
		assertThat(page.getContent().get(0).getRecordedBy().getUsername()).isEqualTo("advisor1");
		Payment first = page.getContent().get(0);
		assertThat(payments.findByIdAndWorkOrderId(first.getId(), order.getId())).isPresent();
		assertThat(payments.findByIdAndWorkOrderId(first.getId(), order.getId() + 1)).isEmpty();
	}

	@Test
	void loadsAnOrderWhoseCustomerAndVehicleAreSoftDeleted() {
		Fixture f = fixture();
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		f.vehicle.markDeleted(TestData.NOW);
		f.customer.markDeleted(TestData.NOW);
		flushAndClear();

		WorkOrder loaded = orders.findById(order.getId()).orElseThrow();

		assertThat(loaded.getCustomer()).isNotNull();
		assertThat(loaded.getCustomer().getId()).isEqualTo(f.customer.getId());
		assertThat(loaded.getCustomer().isDeleted()).isTrue();
		assertThat(loaded.getVehicle()).isNotNull();
		assertThat(loaded.getVehicle().getId()).isEqualTo(f.vehicle.getId());
		assertThat(loaded.getVehicle().isDeleted()).isTrue();
		assertThat(customers.findByIdAndDeletedFalse(f.customer.getId())).isEmpty();
		assertThat(vehicles.findByIdAndDeletedFalse(f.vehicle.getId())).isEmpty();
	}

	@Test
	void keepsTheOriginalCustomerWhenTheOrderIsChangedAndFlushed() {
		Fixture f = fixture();
		Customer otherCustomer = customers.save(TestData.customer().fullName("Bob Other").phone("+34600999888").build());
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		flushAndClear();

		WorkOrder loaded = orders.findById(order.getId()).orElseThrow();
		ReflectionTestUtils.setField(loaded, "customer", otherCustomer);
		loaded.setComplaint("Complaint changed in the same flush");
		entityManager.flush();
		entityManager.clear();

		Number storedCustomerId = (Number) entityManager.getEntityManager()
				.createNativeQuery("select customer_id from work_order where id = :id")
				.setParameter("id", order.getId()).getSingleResult();
		WorkOrder reloaded = orders.findById(order.getId()).orElseThrow();
		assertThat(storedCustomerId.longValue()).isEqualTo(f.customer.getId());
		assertThat(reloaded.getCustomer().getId()).isEqualTo(f.customer.getId());
		assertThat(reloaded.getComplaint()).isEqualTo("Complaint changed in the same flush");
	}

	@Test
	void keepsTheOrderUnderItsCustomerAfterTheVehicleChangesOwner() {
		Fixture f = fixture();
		Customer newOwner = customers.save(TestData.customer().fullName("Bob Other").phone("+34600999888").build());
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		f.vehicle.setCustomer(newOwner);
		flushAndClear();

		WorkOrder loaded = orders.findById(order.getId()).orElseThrow();

		assertThat(loaded.getCustomer().getId()).isEqualTo(f.customer.getId());
		assertThat(loaded.getVehicle().getCustomer().getId()).isEqualTo(newOwner.getId());
	}

	@Test
	void throwsAnOptimisticLockFailureWhenAStaleCopyIsSaved() {
		Fixture f = fixture();
		WorkOrder order = orders.saveAndFlush(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		entityManager.clear();
		WorkOrder stale = orders.findById(order.getId()).orElseThrow();
		entityManager.clear();
		WorkOrder fresh = orders.findById(order.getId()).orElseThrow();
		fresh.setComplaint("Saved first");
		orders.flush();
		entityManager.clear();
		stale.setComplaint("Saved second from a stale copy");

		assertThatThrownBy(() -> orders.saveAndFlush(stale)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
	}

	@Test
	void incrementsTheVersionOnEveryUpdate() {
		Fixture f = fixture();
		WorkOrder order = orders.saveAndFlush(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		assertThat(order.getVersion()).isZero();

		order.setStatus(WorkOrderStatus.WORK_ORDER);
		orders.flush();

		assertThat(order.getVersion()).isEqualTo(1);
	}

	@Test
	void supportsSpecificationsAndPaging() {
		Fixture f = fixture();
		WorkOrder appointment = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		WorkOrder inProgress = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		inProgress.setStatus(WorkOrderStatus.IN_PROGRESS);
		flushAndClear();
		Specification<WorkOrder> byStatus = (root, query, builder) -> builder.equal(root.get("status"),
				WorkOrderStatus.IN_PROGRESS);

		Page<WorkOrder> page = orders.findAll(byStatus, PageRequest.of(0, 10, Sort.by("id")));

		assertThat(page.getContent()).extracting(WorkOrder::getId).containsExactly(inProgress.getId());
		assertThat(appointment.getId()).isNotEqualTo(inProgress.getId());
	}

	@Test
	void findsTheOrderForUpdateInsideATransactionAndReturnsEmptyForAnUnknownId() {
		Fixture f = fixture();
		WorkOrder order = orders.saveAndFlush(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		entityManager.clear();

		assertThat(orders.findByIdForUpdate(order.getId())).get().extracting(WorkOrder::getId)
				.isEqualTo(order.getId());
		assertThat(orders.findByIdForUpdate(order.getId() + 1000)).isEmpty();
	}

	@Test
	void savesAndPagesThePhotosOfAnOrder() {
		Fixture f = fixture();
		WorkOrder order = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		WorkOrder other = orders.save(TestData.workOrder(f.customer, f.vehicle, f.advisor));
		photos.save(TestData.photo(order, "photos/a.jpg", f.account));
		photos.save(TestData.photo(order, "photos/b.jpg", f.account));
		photos.save(TestData.photo(other, "photos/c.jpg", f.account));
		flushAndClear();

		Page<WorkOrderPhoto> page = photos.findByWorkOrderId(order.getId(), PageRequest.of(0, 1, Sort.by("id")));

		assertThat(page.getTotalElements()).isEqualTo(2);
		assertThat(page.getContent()).hasSize(1);
		WorkOrderPhoto photo = page.getContent().get(0);
		assertThat(photo.getFilePath()).isEqualTo("photos/a.jpg");
		assertThat(photo.getContentType()).isEqualTo("image/jpeg");
		assertThat(photo.getUploadedAt()).isEqualTo(TestData.NOW);
		assertThat(Hibernate.isInitialized(photo.getUploadedBy())).isTrue();
		assertThat(photos.findByIdAndWorkOrderId(photo.getId(), order.getId())).isPresent();
		assertThat(photos.findByIdAndWorkOrderId(photo.getId(), other.getId())).isEmpty();
	}

	@Test
	void roundTripsAnAuditLogEntry() {
		Instant at = TestData.NOW.plusSeconds(5);
		AuditLogEntry saved = auditLog.save(new AuditLogEntry("advisor1", 42L, at, "WORK_ORDER", 7L,
				"STATUS_CHANGE", "APPOINTMENT", "WORK_ORDER", "Customer confirmed"));
		flushAndClear();

		AuditLogEntry loaded = auditLog.findById(saved.getId()).orElseThrow();

		assertThat(loaded.getActorUsername()).isEqualTo("advisor1");
		assertThat(loaded.getActorAccountId()).isEqualTo(42L);
		assertThat(loaded.getOccurredAt()).isEqualTo(at);
		assertThat(loaded.getEntityType()).isEqualTo("WORK_ORDER");
		assertThat(loaded.getEntityId()).isEqualTo(7L);
		assertThat(loaded.getAction()).isEqualTo("STATUS_CHANGE");
		assertThat(loaded.getOldValue()).isEqualTo("APPOINTMENT");
		assertThat(loaded.getNewValue()).isEqualTo("WORK_ORDER");
		assertThat(loaded.getReason()).isEqualTo("Customer confirmed");
	}

	@Test
	void pagesTheAuditHistoryOfOneEntity() {
		auditLog.save(new AuditLogEntry("a", null, TestData.NOW, "WORK_ORDER", 7L, "A1", null, null, null));
		auditLog.save(new AuditLogEntry("a", null, TestData.NOW.plusSeconds(1), "WORK_ORDER", 7L, "A2", null, null,
				null));
		auditLog.save(new AuditLogEntry("a", null, TestData.NOW, "WORK_ORDER", 8L, "A3", null, null, null));
		auditLog.save(new AuditLogEntry("a", null, TestData.NOW, "CUSTOMER", 7L, "A4", null, null, null));
		flushAndClear();

		Page<AuditLogEntry> page = auditLog.findByEntityTypeAndEntityId("WORK_ORDER", 7L,
				PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "occurredAt")));

		assertThat(page.getContent()).extracting(AuditLogEntry::getAction).containsExactly("A2", "A1");
		assertThat(page.getContent().get(0).getActorAccountId()).isNull();
	}

	@Test
	void doesNotUpdateAnAuditLogEntryThatIsModifiedByReflection() {
		AuditLogEntry saved = auditLog.save(new AuditLogEntry("advisor1", null, TestData.NOW, "WORK_ORDER", 7L,
				"STATUS_CHANGE", null, null, null));
		flushAndClear();

		AuditLogEntry loaded = auditLog.findById(saved.getId()).orElseThrow();
		ReflectionTestUtils.setField(loaded, "action", "TAMPERED");
		entityManager.flush();
		entityManager.clear();

		assertThat(auditLog.findById(saved.getId()).orElseThrow().getAction()).isEqualTo("STATUS_CHANGE");
	}

	private Fixture fixture() {
		Customer customer = customers.save(TestData.customer().build());
		Vehicle vehicle = vehicles.save(TestData.vehicle(customer).build());
		Employee advisor = employees.save(TestData.employee().fullName("Anna Advisor").role(Role.ADMIN).build());
		UserAccount account = accounts.save(TestData.accountFor(advisor, "advisor1"));
		return new Fixture(customer, vehicle, advisor, account);
	}

	private void flushAndClear() {
		entityManager.flush();
		entityManager.clear();
	}

	private record Fixture(Customer customer, Vehicle vehicle, Employee advisor, UserAccount account) {
	}

}
