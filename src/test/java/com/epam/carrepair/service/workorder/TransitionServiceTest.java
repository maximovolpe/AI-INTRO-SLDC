package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.IllegalTransitionException;
import com.epam.carrepair.domain.workorder.MissingReasonException;
import com.epam.carrepair.domain.workorder.PreconditionFailedException;
import com.epam.carrepair.domain.workorder.TransitionForbiddenException;
import com.epam.carrepair.domain.workorder.TransitionKind;
import com.epam.carrepair.domain.workorder.TransitionRequest;
import com.epam.carrepair.domain.workorder.TransitionRule;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.audit.AuditAction;
import com.epam.carrepair.service.audit.AuditService;
import com.epam.carrepair.service.dto.AllowedTransitionResponse;
import com.epam.carrepair.service.dto.TransitionRequestDto;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Bookkeeping of {@link TransitionService} against the real {@link WorkOrderStateMachine}: one audit entry per successful
 * move with the action of the edge's kind, nothing written when the machine refuses, the time stamps, the order of the
 * access checks and the allowed-transitions answer. The repositories are mocks; the transaction, the lock and the audit
 * rollback are proven by the integration tests.
 */
@ExtendWith(MockitoExtension.class)
class TransitionServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-17T09:30:00Z");
	private static final Instant EARLIER = Instant.parse("2026-12-10T08:00:00Z");
	private static final long ORDER_ID = 100L;
	private static final long CUSTOMER_ID = 10L;
	private static final long MECHANIC_ID = 20L;
	private static final String REASON = "Customer changed their mind";

	@Mock
	private WorkOrderService workOrderService;
	@Mock
	private WorkOrderRepository workOrders;
	@Mock
	private PaymentRepository payments;
	@Mock
	private LineItemRepository lineItems;
	@Mock
	private AuditService audit;
	@Mock
	private CurrentActor actor;

	private final WorkOrderStateMachine machine = new WorkOrderStateMachine();

	private TransitionService service;
	private WorkOrder order;
	private Employee mechanic;
	private BigDecimal paid = new BigDecimal("0.00");
	private boolean paymentExists;

	@BeforeEach
	void createServiceAndAnOpenableAppointment() {
		WorkOrderAccessPolicy policy = new WorkOrderAccessPolicy(actor);
		WorkOrderDetailAssembler assembler = new WorkOrderDetailAssembler(lineItems, payments, new WorkOrderMapper(), actor);
		service = new TransitionService(workOrderService, policy, machine, assembler, workOrders, payments, audit, actor,
				Clock.fixed(NOW, ZoneOffset.UTC));

		Customer customer = withId(TestData.customer().build(), CUSTOMER_ID);
		Vehicle vehicle = withId(TestData.vehicle(customer).build(), 30L);
		Employee admin = withId(TestData.employee().role(Role.ADMIN).fullName("Ada Admin").build(), 1L);
		mechanic = withId(TestData.employee().fullName("Mario Mechanic").build(), MECHANIC_ID);
		order = withId(TestData.workOrder(customer, vehicle, admin), ORDER_ID);
		order.setMechanic(mechanic);
		order.setTotal(new BigDecimal("100.00"));

		lenient().when(workOrderService.loadForUpdate(ORDER_ID)).thenReturn(order);
		lenient().when(workOrders.findById(ORDER_ID)).thenReturn(Optional.of(order));
		lenient().when(lineItems.findByWorkOrderIdOrderByIdAsc(any())).thenReturn(List.of());
		lenient().when(payments.sumAmountByWorkOrderId(any())).thenAnswer(call -> paid);
		lenient().when(payments.existsByWorkOrderId(any())).thenAnswer(call -> paymentExists);
		actingAs(Role.ADMIN);
	}

	// one audit entry per successful move

	static Stream<TransitionRule> everyEdge() {
		return new WorkOrderStateMachine().rules().stream();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("everyEdge")
	void auditsExactlyOnceWithOldStatusNewStatusReasonAndTheActionOfTheEdgesKind(TransitionRule rule) {
		order.setStatus(rule.from());
		if (rule.to() == WorkOrderStatus.PAID) {
			paid = order.getTotal();
			paymentExists = true;
		}
		AuditAction expected = switch (rule.kind()) {
			case CANCEL -> AuditAction.STATUS_CANCEL;
			case ROLLBACK -> AuditAction.STATUS_ROLLBACK;
			case FORWARD, HOLD, RESUME -> AuditAction.STATUS_CHANGE;
		};

		WorkOrderDetailResponse result = service.transition(ORDER_ID, new TransitionRequestDto(rule.to(), REASON));

		assertThat(result.status()).isEqualTo(rule.to());
		assertThat(order.getStatus()).isEqualTo(rule.to());
		verify(audit, times(1)).record(AuditService.WORK_ORDER, ORDER_ID, expected, rule.from().name(), rule.to().name(), REASON);
		verify(audit, times(1)).record(any(), any(), any(), any(), any(), any());
		verify(workOrders).flush();
	}

	@Test
	void auditsAForwardMoveWithoutAReasonAsNone() {
		order.setStatus(WorkOrderStatus.WORK_ORDER);

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null));

		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.STATUS_CHANGE, "WORK_ORDER", "IN_PROGRESS", null);
	}

	@Test
	void stripsTheReasonAndTreatsABlankOneAsNone() {
		order.setStatus(WorkOrderStatus.IN_PROGRESS);

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.ON_HOLD, "  waiting for the brake pads \n"));
		order.setStatus(WorkOrderStatus.ON_HOLD);
		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, "   "));

		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.STATUS_CHANGE, "IN_PROGRESS", "ON_HOLD",
				"waiting for the brake pads");
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.STATUS_CHANGE, "ON_HOLD", "IN_PROGRESS", null);
	}

	@Test
	void auditsTheActorsMoveWhenAMechanicTakesAWorkEdgeOnTheirOwnOrder() {
		order.setStatus(WorkOrderStatus.IN_PROGRESS);
		actingAs(Role.MECHANIC);

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.READY, null));

		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.STATUS_CHANGE, "IN_PROGRESS", "READY", null);
		assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.READY);
	}

	// the state machine's refusals write nothing

	@Test
	void rejectsSkippingAStatusWithoutChangingOrAuditing() {
		order.setStatus(WorkOrderStatus.APPOINTMENT);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, REASON)))
				.isInstanceOf(IllegalTransitionException.class);

		assertNothingWritten(WorkOrderStatus.APPOINTMENT);
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"CLOSED", "CANCELLED"})
	void rejectsEveryMoveOutOfATerminalStatusWithoutChangingOrAuditing(WorkOrderStatus terminal) {
		order.setStatus(terminal);

		for (WorkOrderStatus target : WorkOrderStatus.values()) {
			assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(target, REASON)))
					.as("%s -> %s", terminal, target).isInstanceOf(IllegalTransitionException.class);
		}

		assertNothingWritten(terminal);
	}

	@Test
	void rejectsAMoveToTheCurrentStatus() {
		order.setStatus(WorkOrderStatus.READY);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.READY, REASON)))
				.isInstanceOf(IllegalTransitionException.class);

		assertNothingWritten(WorkOrderStatus.READY);
	}

	@ParameterizedTest(name = "paid {0} of 100.00")
	@ValueSource(strings = {"0.00", "99.99", "100.01", "150.00"})
	void rejectsReadyToPaidWhileTheBalanceIsNotZeroWithoutChangingOrAuditing(String paidAmount) {
		order.setStatus(WorkOrderStatus.READY);
		order.setTotal(new BigDecimal("100.00"));
		paymentExists = true;
		paid = new BigDecimal(paidAmount);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.PAID, null)))
				.isInstanceOf(PreconditionFailedException.class);

		assertNothingWritten(WorkOrderStatus.READY);
	}

	@Test
	void movesReadyToPaidWhenTwoPaymentsSumExactlyToTheTotal() {
		order.setStatus(WorkOrderStatus.READY);
		order.setTotal(new BigDecimal("0.30"));
		paymentExists = true;
		paid = new BigDecimal("0.10").add(new BigDecimal("0.20"));

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.PAID, null));

		assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.PAID);
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.STATUS_CHANGE, "READY", "PAID", null);
	}

	@Test
	void movesAZeroTotalOrderToPaidWithNoPayments() {
		order.setStatus(WorkOrderStatus.READY);
		order.setTotal(new BigDecimal("0.00"));

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.PAID, null));

		assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.PAID);
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER"})
	void rejectsCancellationWithoutAReasonWithoutChangingOrAuditing(WorkOrderStatus from) {
		order.setStatus(from);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.CANCELLED, "  ")))
				.isInstanceOf(MissingReasonException.class);

		assertNothingWritten(from);
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER"})
	void rejectsCancellationWhileAPaymentIsRecordedWithoutChangingOrAuditing(WorkOrderStatus from) {
		order.setStatus(from);
		paymentExists = true;

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.CANCELLED, REASON)))
				.isInstanceOf(PreconditionFailedException.class);

		assertNothingWritten(from);
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"WORK_ORDER", "IN_PROGRESS", "READY", "PAID"})
	void rejectsARollbackWithoutAReasonWithoutChangingOrAuditing(WorkOrderStatus from) {
		order.setStatus(from);
		WorkOrderStatus back = machine.rules().stream()
				.filter(rule -> rule.from() == from && rule.kind() == TransitionKind.ROLLBACK).findFirst().orElseThrow().to();

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(back, null)))
				.isInstanceOf(MissingReasonException.class);

		assertNothingWritten(from);
	}

	@Test
	void keepsRecordedPaymentsWhenRollingPaidBackToReady() {
		order.setStatus(WorkOrderStatus.PAID);
		paymentExists = true;
		paid = new BigDecimal("100.00");

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.READY, REASON));

		assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.READY);
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.STATUS_ROLLBACK, "PAID", "READY", REASON);
	}

	@Test
	void rejectsOpeningWithoutAMechanicWithoutChangingOrAuditing() {
		order.setMechanic(null);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.WORK_ORDER, null)))
				.isInstanceOf(PreconditionFailedException.class);

		assertNothingWritten(WorkOrderStatus.APPOINTMENT);
	}

	@Test
	void rejectsOpeningWhenTheAssignedMechanicWasDeactivated() {
		mechanic.setActive(false);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.WORK_ORDER, null)))
				.isInstanceOf(PreconditionFailedException.class);

		assertNothingWritten(WorkOrderStatus.APPOINTMENT);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "   ", "\t\n"})
	void rejectsOpeningWithoutAComplaintWithoutChangingOrAuditing(String complaint) {
		order.setComplaint(complaint.isEmpty() ? null : complaint);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.WORK_ORDER, null)))
				.isInstanceOf(PreconditionFailedException.class).hasMessageContaining("complaint");

		assertNothingWritten(WorkOrderStatus.APPOINTMENT);
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "READY", "PAID"})
	void rejectsAMechanicOnEdgesThatAreNotTheirsWithoutChangingOrAuditing(WorkOrderStatus from) {
		order.setStatus(from);
		actingAs(Role.MECHANIC);
		WorkOrderStatus adminOnlyTarget = machine.rules().stream()
				.filter(rule -> rule.from() == from && !machine.rulesFrom(from, Role.MECHANIC).contains(rule)).findFirst().orElseThrow().to();

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(adminOnlyTarget, REASON)))
				.isInstanceOf(TransitionForbiddenException.class);

		assertNothingWritten(from);
	}

	@Test
	void reportsAMissingTargetOrBodyAsAnInvalidRequest() {
		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(null, REASON)))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.transition(ORDER_ID, null)).isInstanceOf(InvalidRequestException.class);

		assertNothingWritten(WorkOrderStatus.APPOINTMENT);
	}

	@Test
	void rejectsAReasonLongerThanTheAuditColumnWithoutChangingOrAuditing() {
		order.setStatus(WorkOrderStatus.WORK_ORDER);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.CANCELLED, "x".repeat(1001))))
				.isInstanceOf(InvalidRequestException.class).satisfies(ex -> assertThat(((InvalidRequestException) ex).getField()).isEqualTo("reason"));
		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.CANCELLED, "x".repeat(1000)));

		assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.CANCELLED);
	}

	// access comes before the state machine

	@Test
	void refusesACustomerBeforeAnythingElseIsLookedAt() {
		actingAs(Role.CUSTOMER);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.WORK_ORDER, null)))
				.isInstanceOf(AccessDeniedException.class);

		assertNothingWritten(WorkOrderStatus.APPOINTMENT);
		verify(payments, never()).existsByWorkOrderId(any());
	}

	@Test
	void refusesAMechanicOnAnotherMechanicsOrderBeforeTheStateMachine() {
		order.setStatus(WorkOrderStatus.WORK_ORDER);
		actingAs(Role.MECHANIC);
		when(actor.employeeId()).thenReturn(MECHANIC_ID + 1);

		assertThatThrownBy(() -> service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null)))
				.isInstanceOf(AccessDeniedException.class);

		assertNothingWritten(WorkOrderStatus.WORK_ORDER);
	}

	@Test
	void takesTheOrderThroughTheLockingLoadFirst() {
		order.setStatus(WorkOrderStatus.WORK_ORDER);

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null));

		verify(workOrderService).loadForUpdate(ORDER_ID);
		verify(workOrders, never()).findById(any());
	}

	@Test
	void letsTheLockingLoadsNotFoundAndDenialReachTheCaller() {
		when(workOrderService.loadForUpdate(999L)).thenThrow(ResourceNotFoundException.of("Work order", 999L));

		assertThatThrownBy(() -> service.transition(999L, new TransitionRequestDto(WorkOrderStatus.WORK_ORDER, null)))
				.isInstanceOf(ResourceNotFoundException.class);

		verifyNoInteractions(audit);
	}

	// time stamps

	@Test
	void setsStartedAtFromTheClockOnTheFirstEntryToInProgressAndLeavesReadyAtEmpty() {
		order.setStatus(WorkOrderStatus.WORK_ORDER);

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null));

		assertThat(order.getStartedAt()).isEqualTo(NOW);
		assertThat(order.getReadyAt()).isNull();
	}

	@Test
	void keepsTheFirstStartedAtWhenTheOrderIsResumedFromOnHold() {
		order.setStatus(WorkOrderStatus.ON_HOLD);
		order.setStartedAt(EARLIER);

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null));

		assertThat(order.getStartedAt()).isEqualTo(EARLIER);
	}

	@Test
	void setsReadyAtFromTheClockWhenTheWorkIsFinished() {
		order.setStatus(WorkOrderStatus.IN_PROGRESS);
		order.setStartedAt(EARLIER);

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.READY, null));

		assertThat(order.getReadyAt()).isEqualTo(NOW);
		assertThat(order.getStartedAt()).isEqualTo(EARLIER);
	}

	@Test
	void clearsReadyAtWhenReadyIsRolledBackAndKeepsStartedAt() {
		order.setStatus(WorkOrderStatus.READY);
		order.setStartedAt(EARLIER);
		order.setReadyAt(EARLIER.plusSeconds(60));

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, REASON));

		assertThat(order.getReadyAt()).isNull();
		assertThat(order.getStartedAt()).isEqualTo(EARLIER);
	}

	@Test
	void setsReadyAtAgainWhenTheRolledBackOrderBecomesReadyAgain() {
		order.setStatus(WorkOrderStatus.READY);
		order.setStartedAt(EARLIER);
		order.setReadyAt(EARLIER.plusSeconds(60));
		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, REASON));

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.READY, null));

		assertThat(order.getReadyAt()).isEqualTo(NOW);
	}

	@Test
	void clearsStartedAtWhenInProgressIsRolledBackToWorkOrder() {
		order.setStatus(WorkOrderStatus.IN_PROGRESS);
		order.setStartedAt(EARLIER);

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.WORK_ORDER, REASON));

		assertThat(order.getStartedAt()).isNull();
	}

	@Test
	void keepsBothTimesWhenPaidIsRolledBackToReady() {
		order.setStatus(WorkOrderStatus.PAID);
		order.setStartedAt(EARLIER);
		order.setReadyAt(EARLIER.plusSeconds(60));

		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.READY, REASON));

		assertThat(order.getStartedAt()).isEqualTo(EARLIER);
		assertThat(order.getReadyAt()).isEqualTo(EARLIER.plusSeconds(60));
	}

	@Test
	void changesNoTimeStampWhenTheOrderIsCancelledOrClosed() {
		order.setStatus(WorkOrderStatus.WORK_ORDER);
		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.CANCELLED, REASON));
		assertThat(order.getStartedAt()).isNull();
		assertThat(order.getReadyAt()).isNull();

		order.setStatus(WorkOrderStatus.PAID);
		order.setStartedAt(EARLIER);
		order.setReadyAt(EARLIER.plusSeconds(60));
		service.transition(ORDER_ID, new TransitionRequestDto(WorkOrderStatus.CLOSED, null));

		assertThat(order.getStartedAt()).isEqualTo(EARLIER);
		assertThat(order.getReadyAt()).isEqualTo(EARLIER.plusSeconds(60));
	}

	// allowed transitions

	@Test
	void listsTheAdminsMovesFromReadyAndBlocksPaidWhileTheBalanceIsNotZero() {
		order.setStatus(WorkOrderStatus.READY);
		paymentExists = true;
		paid = new BigDecimal("40.00");

		List<AllowedTransitionResponse> allowed = service.allowed(ORDER_ID);

		assertThat(allowed).extracting(AllowedTransitionResponse::to)
				.containsExactly(WorkOrderStatus.PAID, WorkOrderStatus.IN_PROGRESS);
		AllowedTransitionResponse toPaid = allowed.get(0);
		assertThat(toPaid.kind()).isEqualTo(TransitionKind.FORWARD);
		assertThat(toPaid.requiresReason()).isFalse();
		assertThat(toPaid.blockedReason()).containsIgnoringCase("balance");
		AllowedTransitionResponse rollback = allowed.get(1);
		assertThat(rollback.kind()).isEqualTo(TransitionKind.ROLLBACK);
		assertThat(rollback.requiresReason()).isTrue();
		assertThat(rollback.blockedReason()).isNull();
	}

	@Test
	void doesNotBlockPaidWhenTheBalanceIsZero() {
		order.setStatus(WorkOrderStatus.READY);
		paid = new BigDecimal("100.00");
		paymentExists = true;

		assertThat(service.allowed(ORDER_ID)).filteredOn(entry -> entry.to() == WorkOrderStatus.PAID)
				.singleElement().extracting(AllowedTransitionResponse::blockedReason).isNull();
	}

	@Test
	void blocksPaidWhenTheOrderIsOverpaid() {
		order.setStatus(WorkOrderStatus.READY);
		paid = new BigDecimal("120.00");
		paymentExists = true;

		assertThat(service.allowed(ORDER_ID)).filteredOn(entry -> entry.to() == WorkOrderStatus.PAID)
				.singleElement().extracting(AllowedTransitionResponse::blockedReason).isNotNull();
	}

	@Test
	void blocksCancellationWhileAPaymentIsRecordedAndStillListsIt() {
		order.setStatus(WorkOrderStatus.WORK_ORDER);
		paymentExists = true;

		List<AllowedTransitionResponse> allowed = service.allowed(ORDER_ID);

		assertThat(allowed).extracting(AllowedTransitionResponse::to).containsExactlyInAnyOrder(WorkOrderStatus.IN_PROGRESS,
				WorkOrderStatus.CANCELLED, WorkOrderStatus.APPOINTMENT);
		AllowedTransitionResponse cancel = allowed.stream().filter(entry -> entry.to() == WorkOrderStatus.CANCELLED).findFirst().orElseThrow();
		assertThat(cancel.kind()).isEqualTo(TransitionKind.CANCEL);
		assertThat(cancel.requiresReason()).isTrue();
		assertThat(cancel.blockedReason()).containsIgnoringCase("payments");
		assertThat(allowed).filteredOn(entry -> entry.to() != WorkOrderStatus.CANCELLED)
				.extracting(AllowedTransitionResponse::blockedReason).containsOnlyNulls();
	}

	@Test
	void blocksOpeningWhenNoMechanicIsAssigned() {
		order.setMechanic(null);

		assertThat(service.allowed(ORDER_ID)).filteredOn(entry -> entry.to() == WorkOrderStatus.WORK_ORDER)
				.singleElement().extracting(AllowedTransitionResponse::blockedReason).isNotNull();
	}

	@Test
	void showsAnAssignedMechanicOnlyTheirWorkMoves() {
		order.setStatus(WorkOrderStatus.IN_PROGRESS);
		actingAs(Role.MECHANIC);

		assertThat(service.allowed(ORDER_ID)).extracting(AllowedTransitionResponse::to)
				.containsExactlyInAnyOrder(WorkOrderStatus.READY, WorkOrderStatus.ON_HOLD);
	}

	@Test
	void showsAnOwnerCustomerAnEmptyListAndNoOneElseAnything() {
		actingAs(Role.CUSTOMER);
		assertThat(service.allowed(ORDER_ID)).isEmpty();

		when(actor.customerId()).thenReturn(CUSTOMER_ID + 1);
		assertThatThrownBy(() -> service.allowed(ORDER_ID)).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void refusesAMechanicWhoIsNotAssignedAndGivesAnUnknownIdTheSameAnswerExceptToAnAdmin() {
		actingAs(Role.MECHANIC);
		when(actor.employeeId()).thenReturn(MECHANIC_ID + 1);
		assertThatThrownBy(() -> service.allowed(ORDER_ID)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.allowed(404L)).isInstanceOf(AccessDeniedException.class);

		actingAs(Role.ADMIN);
		assertThatThrownBy(() -> service.allowed(404L)).isInstanceOf(ResourceNotFoundException.class);
	}

	static Stream<Arguments> everyStatusAndStaffRole() {
		return EnumSet.allOf(WorkOrderStatus.class).stream()
				.flatMap(status -> Stream.of(Role.values()).map(role -> Arguments.of(status, role)));
	}

	@ParameterizedTest(name = "{0} as {1}")
	@MethodSource("everyStatusAndStaffRole")
	void listsExactlyTheTargetsTheStateMachineAllowsAndBlocksExactlyWhatItWouldRefuse(WorkOrderStatus status, Role role) {
		order.setStatus(status);
		actingAs(role);
		paymentExists = true;
		paid = new BigDecimal("30.00");

		List<AllowedTransitionResponse> allowed = service.allowed(ORDER_ID);

		assertThat(allowed).extracting(AllowedTransitionResponse::to)
				.containsExactlyInAnyOrderElementsOf(machine.allowedTransitions(status, role));
		for (AllowedTransitionResponse entry : allowed) {
			TransitionRequest request = new TransitionRequest(status, entry.to(), role, "placeholder", new BigDecimal("70.00"), true,
					true, true);
			if (entry.blockedReason() == null) {
				assertThat(machine.validate(request)).as("%s -> %s", status, entry.to()).isNotNull();
			} else {
				assertThatThrownBy(() -> machine.validate(request)).isInstanceOf(PreconditionFailedException.class)
						.hasMessage(entry.blockedReason());
			}
		}
	}

	// helpers

	private void assertNothingWritten(WorkOrderStatus expectedStatus) {
		assertThat(order.getStatus()).isEqualTo(expectedStatus);
		verifyNoInteractions(audit);
		verify(workOrders, never()).flush();
	}

	private void actingAs(Role role) {
		lenient().when(actor.role()).thenReturn(role);
		lenient().when(actor.employeeId()).thenReturn(role == Role.MECHANIC ? MECHANIC_ID : 1L);
		lenient().when(actor.customerId()).thenReturn(role == Role.CUSTOMER ? CUSTOMER_ID : null);
	}

	private static <T> T withId(T entity, long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
