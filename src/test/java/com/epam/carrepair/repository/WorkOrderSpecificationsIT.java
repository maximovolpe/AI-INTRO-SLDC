package com.epam.carrepair.repository;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.support.TestData;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every predicate of {@link WorkOrderSpecifications}, alone and combined, against the real schema (H2 in PostgreSQL mode,
 * Flyway migrations) with exactly the expected ids, plus the number of statements a page costs. The seeded orders:
 * <pre>
 * o1  alice  carA  mario  APPOINTMENT  2026-12-01T10:00Z
 * o2  alice  carA  mario  IN_PROGRESS  2026-12-05T10:00Z
 * o3  bob    carB  olga   READY        2026-12-10T10:00Z
 * o4  bob    carB  none   APPOINTMENT  2026-12-15T10:00Z
 * </pre>
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class WorkOrderSpecificationsIT {

	private static final Instant D1 = Instant.parse("2026-12-01T10:00:00Z");
	private static final Instant D2 = Instant.parse("2026-12-05T10:00:00Z");
	private static final Instant D3 = Instant.parse("2026-12-10T10:00:00Z");
	private static final Instant D4 = Instant.parse("2026-12-15T10:00:00Z");
	private static final Pageable ALL = PageRequest.of(0, 50, Sort.by("id"));

	@Autowired
	private WorkOrderRepository orders;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private TestEntityManager entityManager;

	private Employee admin;
	private Employee mario;
	private Employee olga;
	private Customer alice;
	private Customer bob;
	private Vehicle carA;
	private Vehicle carB;
	private WorkOrder o1;
	private WorkOrder o2;
	private WorkOrder o3;
	private WorkOrder o4;

	@BeforeEach
	void seed() {
		admin = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		mario = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		olga = employees.save(TestData.employee().fullName("Olga Other").build());
		alice = customers.save(TestData.customer().fullName("Alice Example").phone("+34600111222").build());
		bob = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		carA = vehicles.save(TestData.vehicle(alice).vin("JTDKN3DU0A0000001").build());
		carB = vehicles.save(TestData.vehicle(bob).vin("WVWZZZ1JZ3W386752").build());
		o1 = order(alice, carA, mario, WorkOrderStatus.APPOINTMENT, D1);
		o2 = order(alice, carA, mario, WorkOrderStatus.IN_PROGRESS, D2);
		o3 = order(bob, carB, olga, WorkOrderStatus.READY, D3);
		o4 = order(bob, carB, null, WorkOrderStatus.APPOINTMENT, D4);
		entityManager.flush();
		entityManager.clear();
	}

	// each filter alone

	@Test
	void matchesEveryOrderWithoutAnyFilter() {
		assertThat(ids(WorkOrderSpecifications.matching(null, null, null, null, null, null))).containsExactly(id(o1), id(o2),
				id(o3), id(o4));
	}

	@Test
	void filtersByStatus() {
		assertThat(ids(WorkOrderSpecifications.matching(WorkOrderStatus.APPOINTMENT, null, null, null, null, null)))
				.containsExactly(id(o1), id(o4));
		assertThat(ids(WorkOrderSpecifications.matching(WorkOrderStatus.READY, null, null, null, null, null)))
				.containsExactly(id(o3));
		assertThat(ids(WorkOrderSpecifications.matching(WorkOrderStatus.CLOSED, null, null, null, null, null))).isEmpty();
	}

	@Test
	void includesBothBoundsOfTheDateRange() {
		assertThat(ids(WorkOrderSpecifications.matching(null, D2, D3, null, null, null))).containsExactly(id(o2), id(o3));
		assertThat(ids(WorkOrderSpecifications.matching(null, D2, D2, null, null, null))).containsExactly(id(o2));
	}

	@Test
	void excludesAnOrderOneSecondOutsideEitherBound() {
		assertThat(ids(WorkOrderSpecifications.matching(null, D2.plusSeconds(1), D3.minusSeconds(1), null, null, null)))
				.isEmpty();
		assertThat(ids(WorkOrderSpecifications.matching(null, D2.plusSeconds(1), D3, null, null, null)))
				.containsExactly(id(o3));
		assertThat(ids(WorkOrderSpecifications.matching(null, D2, D3.minusSeconds(1), null, null, null)))
				.containsExactly(id(o2));
	}

	@Test
	void supportsAnOpenEndedRange() {
		assertThat(ids(WorkOrderSpecifications.matching(null, D3, null, null, null, null))).containsExactly(id(o3), id(o4));
		assertThat(ids(WorkOrderSpecifications.matching(null, null, D2, null, null, null))).containsExactly(id(o1), id(o2));
	}

	@Test
	void filtersByMechanicAndNeverMatchesAnUnassignedOrder() {
		assertThat(ids(WorkOrderSpecifications.matching(null, null, null, mario.getId(), null, null)))
				.containsExactly(id(o1), id(o2));
		assertThat(ids(WorkOrderSpecifications.matching(null, null, null, olga.getId(), null, null))).containsExactly(id(o3));
		assertThat(ids(WorkOrderSpecifications.matching(null, null, null, admin.getId(), null, null))).isEmpty();
	}

	@Test
	void filtersByVehicle() {
		assertThat(ids(WorkOrderSpecifications.matching(null, null, null, null, carA.getId(), null)))
				.containsExactly(id(o1), id(o2));
		assertThat(ids(WorkOrderSpecifications.matching(null, null, null, null, carB.getId(), null)))
				.containsExactly(id(o3), id(o4));
	}

	@Test
	void filtersByCustomer() {
		assertThat(ids(WorkOrderSpecifications.matching(null, null, null, null, null, alice.getId())))
				.containsExactly(id(o1), id(o2));
		assertThat(ids(WorkOrderSpecifications.matching(null, null, null, null, null, bob.getId())))
				.containsExactly(id(o3), id(o4));
	}

	// combined

	@Test
	void combinesFiltersWithAnd() {
		assertThat(ids(WorkOrderSpecifications.matching(WorkOrderStatus.APPOINTMENT, null, null, mario.getId(), null, null)))
				.containsExactly(id(o1));
		assertThat(ids(WorkOrderSpecifications.matching(WorkOrderStatus.APPOINTMENT, D1, D4, null, carB.getId(), null)))
				.containsExactly(id(o4));
		assertThat(ids(WorkOrderSpecifications.matching(null, D1, D2, mario.getId(), carA.getId(), alice.getId())))
				.containsExactly(id(o1), id(o2));
		assertThat(ids(WorkOrderSpecifications.matching(WorkOrderStatus.READY, null, null, mario.getId(), null, null)))
				.isEmpty();
	}

	@Test
	void keepsTheVisibilityWhenAFilterAsksForSomeoneElse() {
		Specification<WorkOrder> mariosView = WorkOrderSpecifications.assignedTo(mario.getId());
		Specification<WorkOrder> alicesView = WorkOrderSpecifications.placedUnder(alice.getId());

		assertThat(ids(mariosView.and(WorkOrderSpecifications.matching(null, null, null, olga.getId(), null, null))))
				.isEmpty();
		assertThat(ids(mariosView.and(WorkOrderSpecifications.matching(null, null, null, mario.getId(), null, null))))
				.containsExactly(id(o1), id(o2));
		assertThat(ids(alicesView.and(WorkOrderSpecifications.matching(null, null, null, null, null, bob.getId()))))
				.isEmpty();
		assertThat(ids(alicesView.and(WorkOrderSpecifications.matching(null, null, null, null, carB.getId(), null))))
				.isEmpty();
		assertThat(ids(alicesView.and(WorkOrderSpecifications.matching(WorkOrderStatus.IN_PROGRESS, null, null, null, null, null))))
				.containsExactly(id(o2));
	}

	@Test
	void countsOnlyTheOrdersOfTheSpecificationInThePageTotals() {
		Page<WorkOrder> page = orders.findAll(WorkOrderSpecifications.placedUnder(bob.getId()),
				PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "intakeDate", "id")));

		assertThat(page.getContent()).extracting(WorkOrder::getId).containsExactly(id(o4));
		assertThat(page.getTotalElements()).isEqualTo(2);
		assertThat(page.getTotalPages()).isEqualTo(2);
		Page<WorkOrder> second = orders.findAll(WorkOrderSpecifications.placedUnder(bob.getId()),
				PageRequest.of(1, 1, Sort.by(Sort.Direction.DESC, "intakeDate", "id")));
		assertThat(second.getContent()).extracting(WorkOrder::getId).containsExactly(id(o3));
	}

	@Test
	void sortsByIntakeDateStatusAndTotal() {
		orders.findById(id(o2)).orElseThrow().setTotal(new BigDecimal("30.00"));
		orders.findById(id(o3)).orElseThrow().setTotal(new BigDecimal("10.00"));
		orders.findById(id(o1)).orElseThrow().setTotal(new BigDecimal("20.00"));
		entityManager.flush();
		entityManager.clear();
		Specification<WorkOrder> all = WorkOrderSpecifications.matching(null, null, null, null, null, null);

		assertThat(orders.findAll(all, PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "intakeDate"))).getContent())
				.extracting(WorkOrder::getId).containsExactly(id(o4), id(o3), id(o2), id(o1));
		assertThat(orders.findAll(all, PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "total", "id"))).getContent())
				.extracting(WorkOrder::getId).containsExactly(id(o2), id(o1), id(o3), id(o4));
		assertThat(orders.findAll(all, PageRequest.of(0, 10, Sort.by("status", "id"))).getContent())
				.extracting(WorkOrder::getId).containsExactly(id(o1), id(o4), id(o2), id(o3));
	}

	// history

	@Test
	void keepsTheOrdersOfSoftDeletedCustomersAndVehicles() {
		Customer storedBob = customers.findById(bob.getId()).orElseThrow();
		storedBob.markDeleted(TestData.NOW);
		vehicles.findById(carB.getId()).orElseThrow().markDeleted(TestData.NOW);
		entityManager.flush();
		entityManager.clear();

		assertThat(ids(WorkOrderSpecifications.placedUnder(bob.getId()))).containsExactly(id(o3), id(o4));
		assertThat(ids(WorkOrderSpecifications.ofVehicle(carB.getId()))).containsExactly(id(o3), id(o4));
		List<WorkOrder> found = orders.findAll(WorkOrderSpecifications.ofVehicle(carB.getId()), ALL).getContent();
		assertThat(found).allSatisfy(order -> {
			assertThat(order.getCustomer().isDeleted()).isTrue();
			assertThat(order.getVehicle().isDeleted()).isTrue();
		});
	}

	@Test
	void keepsTheOrdersWithTheCustomerTheyWerePlacedUnderAfterTheVehicleChangesOwner() {
		vehicles.findById(carA.getId()).orElseThrow().setCustomer(customers.findById(bob.getId()).orElseThrow());
		entityManager.flush();
		entityManager.clear();

		assertThat(ids(WorkOrderSpecifications.ofVehicle(carA.getId()))).containsExactly(id(o1), id(o2));
		assertThat(ids(WorkOrderSpecifications.placedUnder(alice.getId()))).containsExactly(id(o1), id(o2));
		assertThat(ids(WorkOrderSpecifications.placedUnder(bob.getId()))).containsExactly(id(o3), id(o4));
		assertThat(orders.findAll(WorkOrderSpecifications.ofVehicle(carA.getId()), ALL).getContent())
				.extracting(order -> order.getCustomer().getId()).containsOnly(alice.getId());
	}

	// statements per page

	@Test
	void costsAtMostOneDataQueryAndOneCountQueryHoweverManyOrdersArePaged() {
		for (int i = 0; i < 12; i++) {
			Customer customer = customers.save(TestData.customer().fullName("Customer " + i).phone("+3460099" + (1000 + i)).build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin(String.format("QTEST%012d", i)).build());
			Employee mechanic = employees.save(TestData.employee().fullName("Mechanic " + i).build());
			order(customer, vehicle, mechanic, WorkOrderStatus.WORK_ORDER, D1.plus(Duration.ofHours(i)));
		}
		entityManager.flush();
		entityManager.clear();
		Statistics statistics = entityManager.getEntityManager().getEntityManagerFactory().unwrap(SessionFactory.class)
				.getStatistics();
		boolean wasEnabled = statistics.isStatisticsEnabled();
		statistics.setStatisticsEnabled(true);
		try {
			Pageable page = PageRequest.of(0, 5, Sort.by(Sort.Direction.DESC, "intakeDate", "id"));

			statistics.clear();
			Page<WorkOrder> withGraph = orders.findAll(WorkOrderSpecifications.matching(null, null, null, null, null, null),
					page);
			touchEveryAssociation(withGraph.getContent());
			long statementsWithGraph = statistics.getPrepareStatementCount();

			entityManager.clear();
			statistics.clear();
			Page<WorkOrder> withoutGraph = orders.findAll(page);
			touchEveryAssociation(withoutGraph.getContent());
			long statementsWithoutGraph = statistics.getPrepareStatementCount();

			assertThat(withGraph.getContent()).hasSize(5);
			assertThat(withGraph.getTotalElements()).isEqualTo(16);
			assertThat(statementsWithGraph).as("one data query plus one count query").isEqualTo(2);
			// The control: the same page without the graph loads customer, vehicle, advisor and mechanic one by one.
			assertThat(statementsWithoutGraph).as("statements without the entity graph").isGreaterThan(10);
		}
		finally {
			statistics.setStatisticsEnabled(wasEnabled);
		}
	}

	// helpers

	private static void touchEveryAssociation(List<WorkOrder> page) {
		for (WorkOrder order : page) {
			order.getCustomer().getFullName();
			order.getVehicle().getMake();
			order.getAdvisor().getFullName();
			if (order.getMechanic() != null) {
				order.getMechanic().getFullName();
			}
		}
	}

	private WorkOrder order(Customer customer, Vehicle vehicle, Employee mechanic, WorkOrderStatus status, Instant intake) {
		WorkOrder order = TestData.workOrder(customer, vehicle, admin);
		order.setMechanic(mechanic);
		order.setStatus(status);
		order.setIntakeDate(intake);
		return orders.save(order);
	}

	private List<Long> ids(Specification<WorkOrder> specification) {
		List<Long> ids = new ArrayList<>();
		orders.findAll(specification, ALL).forEach(order -> ids.add(order.getId()));
		return ids;
	}

	private static Long id(WorkOrder order) {
		return order.getId();
	}

}
