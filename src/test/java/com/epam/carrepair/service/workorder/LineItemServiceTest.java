package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.money.Money;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.LineItem;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PartRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.audit.AuditAction;
import com.epam.carrepair.service.audit.AuditService;
import com.epam.carrepair.service.dto.CustomerLineItemResponse;
import com.epam.carrepair.service.dto.CustomerWorkOrderDetailResponse;
import com.epam.carrepair.service.dto.LineItemCreateRequest;
import com.epam.carrepair.service.dto.LineItemKind;
import com.epam.carrepair.service.dto.LineItemResponse;
import com.epam.carrepair.service.dto.LineItemUpdateRequest;
import com.epam.carrepair.service.dto.StaffWorkOrderDetailResponse;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.support.TestData;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Rules of {@link LineItemService} without a database. The line repository is a small in-memory stand-in so that the
 * recomputed total is read from the lines the service really stored; real persistence, locking and audit rollback are
 * proven by the integration tests.
 */
@ExtendWith(MockitoExtension.class)
class LineItemServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-17T09:30:00Z");
	private static final long ORDER_ID = 100L;
	private static final long OTHER_ORDER_ID = 101L;
	private static final long ADMIN_EMPLOYEE_ID = 1L;
	private static final long MECHANIC_ID = 20L;
	private static final long OTHER_MECHANIC_ID = 21L;
	private static final long SERVICE_ID = 40L;
	private static final long PART_ID = 50L;

	@Mock
	private WorkOrderService workOrderService;
	@Mock
	private LineItemRepository lineItems;
	@Mock
	private RepairServiceRepository services;
	@Mock
	private PartRepository parts;
	@Mock
	private EmployeeRepository employees;
	@Mock
	private PaymentRepository payments;
	@Mock
	private AuditService audit;
	@Mock
	private CurrentActor actor;
	@Mock
	private EntityManager entityManager;

	private final List<LineItem> stored = new ArrayList<>();
	private long nextLineId = 500L;

	private LineItemService service;
	private WorkOrder order;
	private Employee admin;
	private Employee mechanic;
	private Employee otherMechanic;
	private RepairService oilChange;
	private Part filter;

	@BeforeEach
	void createServiceAndFixtures() {
		WorkOrderAccessPolicy policy = new WorkOrderAccessPolicy(actor);
		WorkOrderDetailAssembler assembler = new WorkOrderDetailAssembler(lineItems, payments, new WorkOrderMapper(), actor);
		service = new LineItemService(workOrderService, policy, new WorkOrderStateMachine(), assembler, lineItems, services,
				parts, employees, audit, actor, Clock.fixed(NOW, ZoneOffset.UTC), entityManager);

		Customer customer = withId(TestData.customer().build(), 10L);
		Vehicle vehicle = withId(TestData.vehicle(customer).build(), 30L);
		admin = withId(TestData.employee().role(Role.ADMIN).fullName("Ada Admin").build(), ADMIN_EMPLOYEE_ID);
		mechanic = withId(TestData.employee().fullName("Mario Mechanic").build(), MECHANIC_ID);
		otherMechanic = withId(TestData.employee().fullName("Olga Other").build(), OTHER_MECHANIC_ID);
		order = withId(TestData.workOrder(customer, vehicle, admin), ORDER_ID);
		order.setMechanic(mechanic);
		order.setStatus(WorkOrderStatus.IN_PROGRESS);
		oilChange = withId(TestData.repairService().code("OIL").name("Oil change").price("49.90").standardHours("1.50").build(),
				SERVICE_ID);
		filter = withId(TestData.part().sku("FLT-1").name("Oil filter").purchasePrice("6.40").salePrice("12.99").build(), PART_ID);

		lenient().when(workOrderService.loadForUpdate(ORDER_ID)).thenReturn(order);
		lenient().when(services.findById(SERVICE_ID)).thenReturn(Optional.of(oilChange));
		lenient().when(parts.findById(PART_ID)).thenReturn(Optional.of(filter));
		lenient().when(employees.findById(ADMIN_EMPLOYEE_ID)).thenReturn(Optional.of(admin));
		lenient().when(employees.findById(MECHANIC_ID)).thenReturn(Optional.of(mechanic));
		lenient().when(employees.findById(OTHER_MECHANIC_ID)).thenReturn(Optional.of(otherMechanic));
		lenient().when(payments.sumAmountByWorkOrderId(any())).thenReturn(Money.ZERO);
		lenient().when(lineItems.saveAndFlush(any(LineItem.class))).thenAnswer(call -> {
			LineItem line = call.getArgument(0);
			ReflectionTestUtils.setField(line, "id", nextLineId++);
			stored.add(line);
			return line;
		});
		lenient().when(lineItems.findByWorkOrderIdOrderByIdAsc(ORDER_ID)).thenAnswer(call -> List.copyOf(stored));
		lenient().when(lineItems.findByIdAndWorkOrderId(anyLong(), eq(ORDER_ID))).thenAnswer(call ->
				stored.stream().filter(line -> line.getId().equals(call.getArgument(0))).findFirst());
		lenient().doAnswer(call -> stored.remove((LineItem) call.getArgument(0))).when(lineItems).delete(any(LineItem.class));
		actingAsAdmin();
	}

	// totals and audit

	@Test
	void addsAServiceLineAndAPartLineAndTheTotalIsTheHandComputedSum() {
		service.add(ORDER_ID, serviceLine("2"));
		WorkOrderDetailResponse result = service.add(ORDER_ID, partLine("1.5"));

		// 2 x 49.90 = 99.80 and 1.50 x 12.99 = 19.485 -> 19.49 (HALF_UP) -> 119.29
		assertThat(order.getTotal()).isEqualByComparingTo("119.29");
		assertThat(order.getTotal().scale()).isEqualTo(2);
		assertThat(result.total()).isEqualByComparingTo("119.29");
		assertThat(result.outstandingBalance()).isEqualByComparingTo("119.29");
		List<LineItemResponse> lines = ((StaffWorkOrderDetailResponse) result).lineItems();
		assertThat(lines).extracting(LineItemResponse::kind).containsExactly(LineItemKind.SERVICE, LineItemKind.PART);
		assertThat(lines).extracting(LineItemResponse::lineTotal).usingElementComparator(BigDecimal::compareTo)
				.containsExactly(new BigDecimal("99.80"), new BigDecimal("19.49"));
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.TOTAL_CHANGE, "0.00", "99.80", null);
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.TOTAL_CHANGE, "99.80", "119.29", null);
		verify(audit, times(2)).record(any(), any(), any(), any(), any(), any());
	}

	@Test
	void updatingTheQuantityRecomputesTheTotalAndAuditsTheOldAndNewTotal() {
		service.add(ORDER_ID, serviceLine("2"));
		service.add(ORDER_ID, partLine("1.5"));
		Long partLineId = stored.get(1).getId();

		WorkOrderDetailResponse result = service.update(ORDER_ID, partLineId, new LineItemUpdateRequest(new BigDecimal("3"), null, null));

		// 99.80 + 3 x 12.99 = 38.97 -> 138.77
		assertThat(order.getTotal()).isEqualByComparingTo("138.77");
		assertThat(result.total()).isEqualByComparingTo("138.77");
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.TOTAL_CHANGE, "119.29", "138.77", null);
	}

	@Test
	void deletingALineRecomputesTheTotalAndAuditsIt() {
		service.add(ORDER_ID, serviceLine("2"));
		service.add(ORDER_ID, partLine("1.5"));
		Long serviceLineId = stored.get(0).getId();

		WorkOrderDetailResponse result = service.delete(ORDER_ID, serviceLineId);

		assertThat(stored).hasSize(1);
		assertThat(order.getTotal()).isEqualByComparingTo("19.49");
		assertThat(result.total()).isEqualByComparingTo("19.49");
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.TOTAL_CHANGE, "119.29", "19.49", null);
	}

	@Test
	void deletingTheLastLineBringsTheTotalBackToZero() {
		service.add(ORDER_ID, serviceLine("1"));

		WorkOrderDetailResponse result = service.delete(ORDER_ID, stored.get(0).getId());

		assertThat(result.total()).isEqualByComparingTo("0.00");
		assertThat(result.total().scale()).isEqualTo(2);
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.TOTAL_CHANGE, "49.90", "0.00", null);
	}

	@Test
	void writesNoAuditEntryButStillMovesTheVersionWhenTheTotalDoesNotChange() {
		actingAsAdmin();

		service.add(ORDER_ID, new LineItemCreateRequest(SERVICE_ID, null, null, new BigDecimal("0.00"), null));

		assertThat(stored).hasSize(1);
		assertThat(order.getTotal()).isEqualByComparingTo("0.00");
		verifyNoInteractions(audit);
		verify(entityManager).lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
	}

	@Test
	void treatsARepeatedUpdateThatChangesNothingAsANoOp() {
		service.add(ORDER_ID, serviceLine("2"));
		Long lineId = stored.get(0).getId();
		org.mockito.Mockito.clearInvocations(audit, entityManager);

		WorkOrderDetailResponse result = service.update(ORDER_ID, lineId, new LineItemUpdateRequest(new BigDecimal("2.00"), null, null));

		assertThat(result.total()).isEqualByComparingTo("99.80");
		verifyNoInteractions(audit, entityManager);
	}

	@Test
	void doesNotKeepALineWhoseTotalWouldOverflowTheColumn() {
		assertThatThrownBy(() -> service.add(ORDER_ID,
				new LineItemCreateRequest(SERVICE_ID, null, new BigDecimal("2"), new BigDecimal("9999999999.99"), null)))
				.isInstanceOf(InvalidRequestException.class)
				.hasMessageContaining("9999999999.99");

		assertThat(order.getTotal()).isEqualByComparingTo("0.00");
		verifyNoInteractions(audit);
	}

	@Test
	void showsAnOutstandingBalanceThatIsTheTotalMinusThePayments() {
		when(payments.sumAmountByWorkOrderId(ORDER_ID)).thenReturn(new BigDecimal("40.00"));

		WorkOrderDetailResponse result = service.add(ORDER_ID, serviceLine("2"));

		assertThat(result.total()).isEqualByComparingTo("99.80");
		assertThat(result.outstandingBalance()).isEqualByComparingTo("59.80");
	}

	// pricing

	@Test
	void pricesAServiceLineFlatPerJobWhateverItsStandardHours() {
		oilChange.setPrice(new BigDecimal("50.00"));
		oilChange.setStandardHours(new BigDecimal("1.50"));

		WorkOrderDetailResponse result = service.add(ORDER_ID, serviceLine("2"));

		LineItemResponse line = ((StaffWorkOrderDetailResponse) result).lineItems().get(0);
		assertThat(line.quantity()).isEqualByComparingTo("2");
		assertThat(line.unitPrice()).isEqualByComparingTo("50.00");
		assertThat(line.lineTotal()).isEqualByComparingTo("100.00");
		assertThat(result.total()).isEqualByComparingTo("100.00");
	}

	@ParameterizedTest
	@ValueSource(strings = {"2.5", "0", "0.00", "-1", "1.01", "0.5"})
	void rejectsAServiceQuantityThatIsNotAWholeNumberOfJobs(String quantity) {
		assertThatThrownBy(() -> service.add(ORDER_ID, serviceLine(quantity)))
				.isInstanceOf(InvalidRequestException.class)
				.satisfies(ex -> assertThat(((InvalidRequestException) ex).getField()).isEqualTo("quantity"));

		assertThat(stored).isEmpty();
		verifyNoInteractions(audit);
	}

	@Test
	void countsOneJobWhenAServiceQuantityIsOmittedAndAcceptsATrailingZeroWholeNumber() {
		service.add(ORDER_ID, new LineItemCreateRequest(SERVICE_ID, null, null, null, null));
		service.add(ORDER_ID, serviceLine("3.00"));

		assertThat(stored.get(0).getQuantity()).isEqualByComparingTo("1");
		assertThat(stored.get(1).getQuantity()).isEqualByComparingTo("3");
		assertThat(stored.get(1).getQuantity().scale()).isEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"1.5", "0.25", "0.01", "12", "2.50"})
	void acceptsAFractionalPartQuantity(String quantity) {
		service.add(ORDER_ID, partLine(quantity));

		assertThat(stored.get(0).getQuantity()).isEqualByComparingTo(quantity);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-0.5", "0.001", "1.234"})
	void rejectsAPartQuantityThatIsNotPositiveOrHasMoreThanTwoDecimals(String quantity) {
		assertThatThrownBy(() -> service.add(ORDER_ID, partLine(quantity))).isInstanceOf(InvalidRequestException.class);

		assertThat(stored).isEmpty();
	}

	@Test
	void requiresAQuantityForAPartLine() {
		assertThatThrownBy(() -> service.add(ORDER_ID, new LineItemCreateRequest(null, PART_ID, null, null, null)))
				.isInstanceOf(InvalidRequestException.class)
				.satisfies(ex -> assertThat(((InvalidRequestException) ex).getField()).isEqualTo("quantity"));
	}

	@Test
	void checksTheKindOfAnExistingLineWhenItsQuantityIsUpdated() {
		service.add(ORDER_ID, serviceLine("1"));
		service.add(ORDER_ID, partLine("1"));
		Long serviceLineId = stored.get(0).getId();
		Long partLineId = stored.get(1).getId();

		assertThatThrownBy(() -> service.update(ORDER_ID, serviceLineId, new LineItemUpdateRequest(new BigDecimal("1.5"), null, null)))
				.isInstanceOf(InvalidRequestException.class);
		service.update(ORDER_ID, partLineId, new LineItemUpdateRequest(new BigDecimal("1.5"), null, null));

		assertThat(stored.get(0).getQuantity()).isEqualByComparingTo("1");
		assertThat(stored.get(1).getQuantity()).isEqualByComparingTo("1.5");
	}

	@Test
	void requiresExactlyOneOfServiceAndPart() {
		assertThatThrownBy(() -> service.add(ORDER_ID, new LineItemCreateRequest(SERVICE_ID, PART_ID, BigDecimal.ONE, null, null)))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.add(ORDER_ID, new LineItemCreateRequest(null, null, BigDecimal.ONE, null, null)))
				.isInstanceOf(InvalidRequestException.class);

		assertThat(stored).isEmpty();
		verifyNoInteractions(services, parts, audit);
	}

	@Test
	void rejectsAnOverrideThatIsNegativeOrHasMoreThanTwoDecimals() {
		assertThatThrownBy(() -> service.add(ORDER_ID,
				new LineItemCreateRequest(SERVICE_ID, null, BigDecimal.ONE, new BigDecimal("-0.01"), null)))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.add(ORDER_ID,
				new LineItemCreateRequest(SERVICE_ID, null, BigDecimal.ONE, new BigDecimal("1.005"), null)))
				.isInstanceOf(InvalidRequestException.class);
	}

	// snapshot

	@Test
	void snapshotsTheSalePriceOfAPartAndNeverThePurchasePrice() {
		WorkOrderDetailResponse result = service.add(ORDER_ID, partLine("1"));

		LineItem line = stored.get(0);
		assertThat(line.getUnitPrice()).isEqualByComparingTo("12.99");
		assertThat(line.getUnitPrice()).isNotEqualByComparingTo(filter.getPurchasePrice());
		LineItemResponse response = ((StaffWorkOrderDetailResponse) result).lineItems().get(0);
		assertThat(response.unitPrice()).isEqualByComparingTo("12.99");
		assertThat(LineItemResponse.class.getRecordComponents()).extracting(java.lang.reflect.RecordComponent::getName)
				.noneMatch(name -> name.toLowerCase().contains("purchase"));
	}

	@Test
	void keepsTheSnapshotWhenTheCatalogPriceChangesLater() {
		service.add(ORDER_ID, serviceLine("1"));
		service.add(ORDER_ID, partLine("2"));
		BigDecimal totalBefore = order.getTotal();

		oilChange.setPrice(new BigDecimal("500.00"));
		filter.setSalePrice(new BigDecimal("99.99"));
		// Any later change recomputes the whole total from the stored lines: only the unit prices stored then count.
		service.add(ORDER_ID, new LineItemCreateRequest(SERVICE_ID, null, new BigDecimal("1"), new BigDecimal("0.00"), null));

		assertThat(stored.get(0).getUnitPrice()).isEqualByComparingTo("49.90");
		assertThat(stored.get(1).getUnitPrice()).isEqualByComparingTo("12.99");
		assertThat(order.getTotal()).isEqualByComparingTo(totalBefore);
		assertThat(order.getTotal()).isEqualByComparingTo("75.88");
	}

	@Test
	void keepsTheStoredPriceWhenALineIsUpdatedWithoutAPriceAfterTheCatalogChanged() {
		service.add(ORDER_ID, serviceLine("1"));
		oilChange.setPrice(new BigDecimal("500.00"));

		service.update(ORDER_ID, stored.get(0).getId(), new LineItemUpdateRequest(new BigDecimal("2"), null, null));

		assertThat(stored.get(0).getUnitPrice()).isEqualByComparingTo("49.90");
		assertThat(order.getTotal()).isEqualByComparingTo("99.80");
	}

	@Test
	void letsAnAdminOverrideThePriceOnAddAndOnUpdate() {
		service.add(ORDER_ID, new LineItemCreateRequest(SERVICE_ID, null, new BigDecimal("1"), new BigDecimal("30.00"), null));

		assertThat(order.getTotal()).isEqualByComparingTo("30.00");

		service.update(ORDER_ID, stored.get(0).getId(), new LineItemUpdateRequest(new BigDecimal("1"), new BigDecimal("35.50"), null));

		assertThat(stored.get(0).getUnitPrice()).isEqualByComparingTo("35.50");
		assertThat(order.getTotal()).isEqualByComparingTo("35.50");
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.TOTAL_CHANGE, "30.00", "35.50", null);
	}

	@Test
	void rejectsAnInactiveServiceAndAnInactivePart() {
		oilChange.setActive(false);
		filter.setActive(false);

		assertThatThrownBy(() -> service.add(ORDER_ID, serviceLine("1")))
				.isInstanceOf(ConflictException.class).hasMessageContaining("inactive");
		assertThatThrownBy(() -> service.add(ORDER_ID, partLine("1")))
				.isInstanceOf(ConflictException.class).hasMessageContaining("inactive");

		assertThat(stored).isEmpty();
		verifyNoInteractions(audit);
	}

	@Test
	void reportsAnUnknownServiceOrPartAsNotFound() {
		assertThatThrownBy(() -> service.add(ORDER_ID, new LineItemCreateRequest(999L, null, BigDecimal.ONE, null, null)))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.add(ORDER_ID, new LineItemCreateRequest(null, 999L, BigDecimal.ONE, null, null)))
				.isInstanceOf(ResourceNotFoundException.class);
	}

	// edit window

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"READY", "PAID", "CLOSED", "CANCELLED"})
	void rejectsAddUpdateAndDeleteForAnAdminOnceTheOrderIsFrozen(WorkOrderStatus status) {
		service.add(ORDER_ID, serviceLine("1"));
		Long lineId = stored.get(0).getId();
		order.setStatus(status);
		org.mockito.Mockito.clearInvocations(audit, lineItems);

		assertThatThrownBy(() -> service.add(ORDER_ID, serviceLine("1")))
				.isInstanceOf(ConflictException.class).hasMessageContaining(status.name());
		assertThatThrownBy(() -> service.update(ORDER_ID, lineId, new LineItemUpdateRequest(new BigDecimal("2"), null, null)))
				.isInstanceOf(ConflictException.class);
		assertThatThrownBy(() -> service.delete(ORDER_ID, lineId)).isInstanceOf(ConflictException.class);

		assertThat(stored).hasSize(1);
		assertThat(order.getTotal()).isEqualByComparingTo("49.90");
		verifyNoInteractions(audit);
		verify(lineItems, never()).saveAndFlush(any());
		verify(lineItems, never()).delete(any());
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "IN_PROGRESS", "ON_HOLD"})
	void letsAnAdminEditLinesInEveryStatusBeforeReady(WorkOrderStatus status) {
		order.setStatus(status);

		service.add(ORDER_ID, serviceLine("1"));
		service.update(ORDER_ID, stored.get(0).getId(), new LineItemUpdateRequest(new BigDecimal("2"), null, null));
		service.delete(ORDER_ID, stored.get(0).getId());

		assertThat(stored).isEmpty();
		assertThat(order.getTotal()).isEqualByComparingTo("0.00");
	}

	// roles

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"IN_PROGRESS", "ON_HOLD"})
	void letsTheAssignedMechanicEditLinesWhileTheWorkIsDone(WorkOrderStatus status) {
		order.setStatus(status);
		actingAsMechanic(MECHANIC_ID);

		service.add(ORDER_ID, serviceLine("1"));
		service.update(ORDER_ID, stored.get(0).getId(), new LineItemUpdateRequest(new BigDecimal("2"), null, null));

		assertThat(order.getTotal()).isEqualByComparingTo("99.80");
		assertThat(stored.get(0).getPerformedBy()).isSameAs(mechanic);
		service.delete(ORDER_ID, stored.get(0).getId());
		assertThat(order.getTotal()).isEqualByComparingTo("0.00");
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "READY", "PAID", "CLOSED", "CANCELLED"})
	void deniesTheAssignedMechanicOutsideInProgressAndOnHold(WorkOrderStatus status) {
		order.setStatus(status);
		actingAsMechanic(MECHANIC_ID);

		assertThatThrownBy(() -> service.add(ORDER_ID, serviceLine("1"))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.update(ORDER_ID, 1L, new LineItemUpdateRequest(BigDecimal.ONE, null, null)))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.delete(ORDER_ID, 1L)).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(services, parts, audit);
		assertThat(stored).isEmpty();
	}

	@Test
	void deniesAnotherMechanicWithoutLookingAtTheCatalogue() {
		actingAsMechanic(OTHER_MECHANIC_ID);

		assertThatThrownBy(() -> service.add(ORDER_ID, serviceLine("1"))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.add(ORDER_ID, new LineItemCreateRequest(999L, null, BigDecimal.ONE, null, null)))
				.isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(services, parts, audit);
		verify(lineItems, never()).saveAndFlush(any());
	}

	@Test
	void deniesAMechanicWhoSendsAUnitPriceOnAddAndOnUpdate() {
		service.add(ORDER_ID, serviceLine("1"));
		actingAsMechanic(MECHANIC_ID);

		assertThatThrownBy(() -> service.add(ORDER_ID,
				new LineItemCreateRequest(SERVICE_ID, null, BigDecimal.ONE, new BigDecimal("1.00"), null)))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.update(ORDER_ID, stored.get(0).getId(),
				new LineItemUpdateRequest(BigDecimal.ONE, new BigDecimal("1.00"), null)))
				.isInstanceOf(AccessDeniedException.class);

		assertThat(stored).hasSize(1);
		assertThat(stored.get(0).getUnitPrice()).isEqualByComparingTo("49.90");
	}

	@Test
	void deniesAMechanicWhoNamesAnotherEmployeeAsPerformerButAcceptsThemselves() {
		actingAsMechanic(MECHANIC_ID);

		assertThatThrownBy(() -> service.add(ORDER_ID,
				new LineItemCreateRequest(SERVICE_ID, null, BigDecimal.ONE, null, OTHER_MECHANIC_ID)))
				.isInstanceOf(AccessDeniedException.class);
		service.add(ORDER_ID, new LineItemCreateRequest(SERVICE_ID, null, BigDecimal.ONE, null, MECHANIC_ID));

		assertThat(stored).hasSize(1);
		assertThat(stored.get(0).getPerformedBy()).isSameAs(mechanic);
	}

	@Test
	void deniesACustomerEvenForAnOrderPlacedUnderThem() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		lenient().when(actor.customerId()).thenReturn(10L);

		assertThatThrownBy(() -> service.add(ORDER_ID, serviceLine("1"))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.delete(ORDER_ID, 1L)).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(services, parts, audit);
	}

	@Test
	void propagatesTheOrderServicesAnswerForAnUnknownOrderBeforeLookingAtAnythingElse() {
		when(workOrderService.loadForUpdate(999L)).thenThrow(ResourceNotFoundException.of("Work order", 999L));

		assertThatThrownBy(() -> service.add(999L, serviceLine("1"))).isInstanceOf(ResourceNotFoundException.class);

		verifyNoInteractions(services, parts, lineItems, audit);
	}

	// performer

	@Test
	void defaultsThePerformerToTheCallersOwnEmployee() {
		service.add(ORDER_ID, serviceLine("1"));

		assertThat(stored.get(0).getPerformedBy()).isSameAs(admin);
		assertThat(stored.get(0).getPerformedAt()).isEqualTo(NOW);
	}

	@Test
	void letsAnAdminNameAnotherActiveEmployeeAsPerformer() {
		service.add(ORDER_ID, new LineItemCreateRequest(SERVICE_ID, null, BigDecimal.ONE, null, OTHER_MECHANIC_ID));

		assertThat(stored.get(0).getPerformedBy()).isSameAs(otherMechanic);
	}

	@Test
	void rejectsAnInactiveOrUnknownPerformer() {
		otherMechanic.setActive(false);

		assertThatThrownBy(() -> service.add(ORDER_ID,
				new LineItemCreateRequest(SERVICE_ID, null, BigDecimal.ONE, null, OTHER_MECHANIC_ID)))
				.isInstanceOf(ConflictException.class);
		assertThatThrownBy(() -> service.add(ORDER_ID,
				new LineItemCreateRequest(SERVICE_ID, null, BigDecimal.ONE, null, 999L)))
				.isInstanceOf(ResourceNotFoundException.class);

		assertThat(stored).isEmpty();
	}

	@Test
	void changesThePerformerOnUpdateOnlyWhenOneIsGivenAndKeepsItOtherwise() {
		service.add(ORDER_ID, serviceLine("1"));
		Long lineId = stored.get(0).getId();

		service.update(ORDER_ID, lineId, new LineItemUpdateRequest(BigDecimal.ONE, null, null));
		assertThat(stored.get(0).getPerformedBy()).isSameAs(admin);

		service.update(ORDER_ID, lineId, new LineItemUpdateRequest(BigDecimal.ONE, null, OTHER_MECHANIC_ID));
		assertThat(stored.get(0).getPerformedBy()).isSameAs(otherMechanic);
		// A performer change alone leaves the total as it is: no audit entry beyond the add, but a new version.
		verify(audit, times(1)).record(any(), any(), any(), any(), any(), any());
		verify(entityManager).lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
	}

	@Test
	void rejectsAnAddWhenTheCallerHasNoEmployeeToRecordAsPerformer() {
		when(actor.employeeId()).thenReturn(null);

		assertThatThrownBy(() -> service.add(ORDER_ID, serviceLine("1"))).isInstanceOf(ConflictException.class);

		assertThat(stored).isEmpty();
	}

	// scoping

	@Test
	void answers404ForALineThatBelongsToAnotherOrderOnUpdateAndDelete() {
		LineItem foreign = LineItem.forService(withId(TestData.workOrder(order.getCustomer(), order.getVehicle(), admin), OTHER_ORDER_ID),
				oilChange, BigDecimal.ONE, new BigDecimal("49.90"), admin, NOW);
		withId(foreign, 900L);

		assertThatThrownBy(() -> service.update(ORDER_ID, 900L, new LineItemUpdateRequest(BigDecimal.ONE, null, null)))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.delete(ORDER_ID, 900L)).isInstanceOf(ResourceNotFoundException.class);

		verify(lineItems, times(2)).findByIdAndWorkOrderId(900L, ORDER_ID);
		verify(lineItems, never()).delete(any());
		verifyNoInteractions(audit);
	}

	// customer view

	@Test
	void showsACustomerTheLinesWithTheirPricesAndTheEmployeesByNameOnly() {
		service.add(ORDER_ID, partLine("1"));
		when(actor.role()).thenReturn(Role.CUSTOMER);
		WorkOrderDetailAssembler assembler = new WorkOrderDetailAssembler(lineItems, payments, new WorkOrderMapper(), actor);

		WorkOrderDetailResponse result = assembler.assemble(order);

		assertThat(result).isInstanceOf(CustomerWorkOrderDetailResponse.class);
		CustomerLineItemResponse line = ((CustomerWorkOrderDetailResponse) result).lineItems().get(0);
		assertThat(line.name()).isEqualTo("Oil filter");
		assertThat(line.code()).isEqualTo("FLT-1");
		assertThat(line.unitPrice()).isEqualByComparingTo("12.99");
		assertThat(line.performerName()).isEqualTo("Ada Admin");
		assertThat(CustomerLineItemResponse.class.getRecordComponents()).extracting(java.lang.reflect.RecordComponent::getName)
				.noneMatch(name -> name.toLowerCase().contains("purchase") || name.equals("performer"));
	}

	@Test
	void writesExactlyOneAuditEntryForOneAddThatChangesTheTotal() {
		service.add(ORDER_ID, serviceLine("1"));
		verify(audit).record(any(), any(), any(), any(), any(), any());
		verifyNoMoreInteractions(audit);
	}

	// helpers

	private void actingAsAdmin() {
		lenient().when(actor.role()).thenReturn(Role.ADMIN);
		lenient().when(actor.employeeId()).thenReturn(ADMIN_EMPLOYEE_ID);
	}

	private void actingAsMechanic(long employeeId) {
		lenient().when(actor.role()).thenReturn(Role.MECHANIC);
		lenient().when(actor.employeeId()).thenReturn(employeeId);
	}

	private static LineItemCreateRequest serviceLine(String quantity) {
		return new LineItemCreateRequest(SERVICE_ID, null, new BigDecimal(quantity), null, null);
	}

	private static LineItemCreateRequest partLine(String quantity) {
		return new LineItemCreateRequest(null, PART_ID, new BigDecimal(quantity), null, null);
	}

	private static <T> T withId(T entity, long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
