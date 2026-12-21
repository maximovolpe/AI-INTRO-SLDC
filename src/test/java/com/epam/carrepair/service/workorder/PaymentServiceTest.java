package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Payment;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.audit.AuditAction;
import com.epam.carrepair.service.audit.AuditService;
import com.epam.carrepair.service.dto.CustomerPaymentResponse;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.PaymentChangeResponse;
import com.epam.carrepair.service.dto.PaymentRequest;
import com.epam.carrepair.service.dto.PaymentResponse;
import com.epam.carrepair.service.dto.StaffPaymentResponse;
import com.epam.carrepair.support.TestData;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Rules of {@link PaymentService} without a database. The payment repository is a small in-memory stand-in so the
 * balance is read from the payments the service really stored; real persistence, locking, the version bump and audit
 * rollback are proven by the integration tests.
 */
@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-17T09:30:00Z");
	private static final long ORDER_ID = 100L;
	private static final long ADMIN_EMPLOYEE_ID = 1L;
	private static final long ADMIN_ACCOUNT_ID = 900L;
	private static final long MECHANIC_ID = 20L;
	private static final long CUSTOMER_ID = 10L;
	private static final long OTHER_CUSTOMER_ID = 11L;

	@Mock
	private WorkOrderService workOrderService;
	@Mock
	private WorkOrderRepository workOrders;
	@Mock
	private PaymentRepository payments;
	@Mock
	private UserAccountRepository accounts;
	@Mock
	private LineItemRepository lineItems;
	@Mock
	private AuditService audit;
	@Mock
	private CurrentActor actor;
	@Mock
	private EntityManager entityManager;

	private final List<Payment> stored = new ArrayList<>();
	private long nextPaymentId = 700L;

	private PaymentService service;
	private WorkOrder order;
	private UserAccount adminAccount;

	@BeforeEach
	void createServiceAndFixtures() {
		WorkOrderAccessPolicy policy = new WorkOrderAccessPolicy(actor);
		WorkOrderDetailAssembler assembler = new WorkOrderDetailAssembler(lineItems, payments, new WorkOrderMapper(), actor);
		service = new PaymentService(workOrderService, policy, new WorkOrderStateMachine(), assembler, workOrders, payments,
				accounts, audit, actor, Clock.fixed(NOW, ZoneOffset.UTC), entityManager);

		Customer customer = withId(TestData.customer().build(), CUSTOMER_ID);
		Vehicle vehicle = withId(TestData.vehicle(customer).build(), 30L);
		Employee admin = withId(TestData.employee().role(Role.ADMIN).fullName("Ada Admin").build(), ADMIN_EMPLOYEE_ID);
		Employee mechanic = withId(TestData.employee().fullName("Mario Mechanic").build(), MECHANIC_ID);
		adminAccount = withId(TestData.accountFor(admin, "ada"), ADMIN_ACCOUNT_ID);
		order = withId(TestData.workOrder(customer, vehicle, admin), ORDER_ID);
		order.setMechanic(mechanic);
		order.setStatus(WorkOrderStatus.READY);
		order.setTotal(new BigDecimal("100.00"));

		lenient().when(workOrderService.loadForUpdate(ORDER_ID)).thenReturn(order);
		lenient().when(workOrders.findById(ORDER_ID)).thenReturn(Optional.of(order));
		lenient().when(accounts.findById(ADMIN_ACCOUNT_ID)).thenReturn(Optional.of(adminAccount));
		lenient().when(lineItems.findByWorkOrderIdOrderByIdAsc(any())).thenReturn(List.of());
		lenient().when(payments.sumAmountByWorkOrderId(any())).thenAnswer(call -> stored.stream().map(Payment::getAmount)
				.reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add));
		lenient().when(payments.saveAndFlush(any(Payment.class))).thenAnswer(call -> {
			Payment payment = call.getArgument(0);
			ReflectionTestUtils.setField(payment, "id", nextPaymentId++);
			stored.add(payment);
			return payment;
		});
		lenient().when(payments.findByIdAndWorkOrderId(anyLong(), eq(ORDER_ID))).thenAnswer(call ->
				stored.stream().filter(payment -> payment.getId().equals(call.getArgument(0))).findFirst());
		lenient().doAnswer(call -> stored.remove((Payment) call.getArgument(0))).when(payments).delete(any(Payment.class));
		actingAsAdmin();
	}

	// recording

	@Test
	void recordsAPaymentThatReducesTheBalanceAndAuditsTheAmount() {
		PaymentChangeResponse result = service.record(ORDER_ID, request("40.00"));

		assertThat(result.order().total()).isEqualByComparingTo("100.00");
		assertThat(result.order().outstandingBalance()).isEqualByComparingTo("60.00");
		assertThat(result.order().outstandingBalance().scale()).isEqualTo(2);
		assertThat(result.payment().amount()).isEqualByComparingTo("40.00");
		assertThat(result.payment().paidAt()).isEqualTo(NOW);
		assertThat(result.payment().recordedBy()).isEqualTo("ada");
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.PAYMENT_RECORDED, null, "payment=700 amount=40.00", null);
		verify(audit, times(1)).record(any(), any(), any(), any(), any(), any());
	}

	@Test
	void takesTheRecordingLoginFromTheCallersAccountAndTheTimeFromTheClock() {
		service.record(ORDER_ID, request("10.00"));

		Payment saved = stored.get(0);
		assertThat(saved.getRecordedBy()).isSameAs(adminAccount);
		assertThat(saved.getPaidAt()).isEqualTo(NOW);
		assertThat(saved.getWorkOrder()).isSameAs(order);
	}

	@Test
	void addsTwoPartialPaymentsExactlyTenCentsAndTwentyCentsAgainstThirtyCentsLeaveNothingOutstanding() {
		order.setTotal(new BigDecimal("0.30"));

		PaymentChangeResponse first = service.record(ORDER_ID, request("0.10"));
		PaymentChangeResponse second = service.record(ORDER_ID, request("0.20"));

		assertThat(first.order().outstandingBalance()).isEqualByComparingTo("0.20");
		assertThat(second.order().outstandingBalance()).isEqualByComparingTo("0.00");
		assertThat(second.order().outstandingBalance().scale()).isEqualTo(2);
		assertThat(stored).hasSize(2);
	}

	@Test
	void acceptsAPaymentOfExactlyTheOutstandingBalance() {
		service.record(ORDER_ID, request("99.99"));

		PaymentChangeResponse result = service.record(ORDER_ID, request("0.01"));

		assertThat(result.order().outstandingBalance()).isEqualByComparingTo("0.00");
	}

	@ParameterizedTest
	@ValueSource(strings = {"100.01", "150.00", "9999999999.99"})
	void rejectsAnOverpaymentWith409AndStoresNothing(String amount) {
		assertThatThrownBy(() -> service.record(ORDER_ID, request(amount))).isInstanceOf(ConflictException.class)
				.hasMessageContaining("outstanding balance");

		assertThat(stored).isEmpty();
		verifyNoInteractions(audit);
		verify(entityManager, never()).lock(any(), any());
	}

	@Test
	void rejectsAPaymentOnceThePreviousOnesLeaveLessOutstanding() {
		service.record(ORDER_ID, request("60.00"));

		assertThatThrownBy(() -> service.record(ORDER_ID, request("60.00"))).isInstanceOf(ConflictException.class);

		assertThat(stored).hasSize(1);
		verify(audit, times(1)).record(any(), any(), any(), any(), any(), any());
	}

	@Test
	void rejectsAnyPaymentOnAnOrderWithATotalOfZero() {
		order.setTotal(new BigDecimal("0.00"));

		assertThatThrownBy(() -> service.record(ORDER_ID, request("0.01"))).isInstanceOf(ConflictException.class);

		assertThat(stored).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "0.00", "-0.01", "-100", "0.001", "0.005", "10.505", "1E-999999999", "-1E999999999",
			"10000000000.00", "1E999999999"})
	void rejectsAnAmountThatIsNotAPositiveMoneyValueWith400AndStoresNothing(String amount) {
		assertThatThrownBy(() -> service.record(ORDER_ID, request(amount))).isInstanceOf(InvalidRequestException.class)
				.satisfies(ex -> assertThat(((InvalidRequestException) ex).getField()).isEqualTo("amount"));

		assertThat(stored).isEmpty();
		verifyNoInteractions(audit);
	}

	@Test
	void rejectsAMissingAmountAndAMissingBodyWith400() {
		assertThatThrownBy(() -> service.record(ORDER_ID, new PaymentRequest(null))).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.record(ORDER_ID, null)).isInstanceOf(InvalidRequestException.class);
	}

	@Test
	void acceptsAnAmountWrittenWithTrailingZerosAndStoresItAtScaleTwo() {
		service.record(ORDER_ID, request("12.500"));

		assertThat(stored.get(0).getAmount()).isEqualByComparingTo("12.50");
		assertThat(stored.get(0).getAmount().scale()).isEqualTo(2);
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "READY")
	void rejectsRecordingChangingAndRemovingWith409UnlessTheOrderIsReady(WorkOrderStatus status) {
		order.setStatus(status);

		assertThatThrownBy(() -> service.record(ORDER_ID, request("10.00"))).isInstanceOf(ConflictException.class)
				.hasMessageContaining(status.name());
		assertThatThrownBy(() -> service.update(ORDER_ID, 700L, request("10.00"))).isInstanceOf(ConflictException.class);
		assertThatThrownBy(() -> service.delete(ORDER_ID, 700L, "reason")).isInstanceOf(ConflictException.class);

		assertThat(stored).isEmpty();
		verifyNoInteractions(audit);
		verify(entityManager, never()).lock(any(), any());
	}

	@Test
	void answers409AndStoresNothingWhenTheCallersAccountNoLongerExists() {
		when(actor.accountId()).thenReturn(999L);
		when(accounts.findById(999L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.record(ORDER_ID, request("10.00"))).isInstanceOf(ConflictException.class);

		assertThat(stored).isEmpty();
	}

	// who may write

	@Test
	void refusesAnAssignedMechanicAnotherMechanicAndACustomerWith403AndChangesNothing() {
		service.record(ORDER_ID, request("20.00"));
		verify(audit, times(1)).record(any(), any(), any(), any(), any(), any());

		actingAsMechanic(MECHANIC_ID);
		assertDeniedEverywhere();
		actingAsMechanic(MECHANIC_ID + 1);
		assertDeniedEverywhere();
		actingAsCustomer(CUSTOMER_ID);
		assertDeniedEverywhere();

		assertThat(stored).hasSize(1);
		assertThat(stored.get(0).getAmount()).isEqualByComparingTo("20.00");
		verify(audit, times(1)).record(any(), any(), any(), any(), any(), any());
	}

	private void assertDeniedEverywhere() {
		assertThatThrownBy(() -> service.record(ORDER_ID, request("10.00"))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.update(ORDER_ID, 700L, request("5.00"))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.delete(ORDER_ID, 700L, "reason")).isInstanceOf(AccessDeniedException.class);
	}

	// updating

	@Test
	void changesTheAmountAndAuditsTheOldAndTheNewAmount() {
		service.record(ORDER_ID, request("40.00"));

		PaymentChangeResponse result = service.update(ORDER_ID, 700L, request("55.50"));

		assertThat(result.payment().amount()).isEqualByComparingTo("55.50");
		assertThat(result.order().outstandingBalance()).isEqualByComparingTo("44.50");
		assertThat(stored.get(0).getRecordedBy()).as("the recording login does not change").isSameAs(adminAccount);
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.PAYMENT_UPDATED, "payment=700 amount=40.00",
				"payment=700 amount=55.50", null);
	}

	@Test
	void lowersAnOverpaidPaymentAfterALineWasRemovedAndRecomputesTheBalanceEachTime() {
		order.setTotal(new BigDecimal("100.00"));
		service.record(ORDER_ID, request("100.00"));
		order.setTotal(new BigDecimal("60.00"));

		PaymentChangeResponse toNinety = service.update(ORDER_ID, 700L, request("90.00"));
		assertThat(toNinety.order().outstandingBalance()).isEqualByComparingTo("-30.00");

		PaymentChangeResponse toSixty = service.update(ORDER_ID, 700L, request("60.00"));
		assertThat(toSixty.order().outstandingBalance()).isEqualByComparingTo("0.00");
		assertThat(stored.get(0).getAmount()).isEqualByComparingTo("60.00");
	}

	@Test
	void acceptsALowerAmountEvenWhileTheOrderStaysOverpaid() {
		order.setTotal(new BigDecimal("100.00"));
		service.record(ORDER_ID, request("100.00"));
		order.setTotal(new BigDecimal("60.00"));

		PaymentChangeResponse result = service.update(ORDER_ID, 700L, request("99.99"));

		assertThat(result.order().outstandingBalance()).isEqualByComparingTo("-39.99");
	}

	@Test
	void rejectsRaisingAFullPaymentOfSixtyToSeventyWith409AndKeepsTheOldAmount() {
		order.setTotal(new BigDecimal("60.00"));
		service.record(ORDER_ID, request("60.00"));

		assertThatThrownBy(() -> service.update(ORDER_ID, 700L, request("70.00"))).isInstanceOf(ConflictException.class);

		assertThat(stored.get(0).getAmount()).isEqualByComparingTo("60.00");
		verify(audit, never()).record(any(), any(), eq(AuditAction.PAYMENT_UPDATED), any(), any(), any());
	}

	@Test
	void countsTheOtherPaymentsWhenRaisingOne() {
		service.record(ORDER_ID, request("50.00"));
		service.record(ORDER_ID, request("30.00"));

		assertThatThrownBy(() -> service.update(ORDER_ID, 700L, request("70.01"))).isInstanceOf(ConflictException.class);
		PaymentChangeResponse result = service.update(ORDER_ID, 700L, request("70.00"));

		assertThat(result.order().outstandingBalance()).isEqualByComparingTo("0.00");
	}

	@Test
	void treatsAnUpdateToTheSameAmountAsANoOpEvenWhenTheOrderIsOverpaid() {
		order.setTotal(new BigDecimal("100.00"));
		service.record(ORDER_ID, request("100.00"));
		order.setTotal(new BigDecimal("60.00"));
		clearInvocations(audit, entityManager);

		PaymentChangeResponse result = service.update(ORDER_ID, 700L, request("100.00"));

		assertThat(result.payment().amount()).isEqualByComparingTo("100.00");
		verifyNoInteractions(audit);
		verify(entityManager, never()).lock(any(), any());
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-5.00", "1.005"})
	void rejectsAnInvalidAmountOnUpdateWith400(String amount) {
		service.record(ORDER_ID, request("40.00"));

		assertThatThrownBy(() -> service.update(ORDER_ID, 700L, request(amount))).isInstanceOf(InvalidRequestException.class);

		assertThat(stored.get(0).getAmount()).isEqualByComparingTo("40.00");
	}

	@Test
	void findsAPaymentOnlyThroughItsOwnOrder() {
		service.record(ORDER_ID, request("40.00"));

		assertThatThrownBy(() -> service.update(ORDER_ID, 12345L, request("10.00"))).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.delete(ORDER_ID, 12345L, "reason")).isInstanceOf(ResourceNotFoundException.class);
		verify(payments, times(2)).findByIdAndWorkOrderId(12345L, ORDER_ID);
		assertThat(stored).hasSize(1);
	}

	// removing

	@Test
	void removesAPaymentWithAReasonAndAuditsTheRemovedAmountAndTheReason() {
		service.record(ORDER_ID, request("40.00"));

		PaymentChangeResponse result = service.delete(ORDER_ID, 700L, "  Customer disputed the charge  ");

		assertThat(stored).isEmpty();
		assertThat(result.payment().amount()).isEqualByComparingTo("40.00");
		assertThat(result.order().outstandingBalance()).isEqualByComparingTo("100.00");
		verify(audit).record(AuditService.WORK_ORDER, ORDER_ID, AuditAction.PAYMENT_DELETED, "payment=700 amount=40.00", null,
				"Customer disputed the charge");
	}

	@Test
	void removesAnOverpaidPaymentWhateverItsAmount() {
		service.record(ORDER_ID, request("100.00"));
		order.setTotal(new BigDecimal("60.00"));

		PaymentChangeResponse result = service.delete(ORDER_ID, 700L, "overpaid after a line was removed");

		assertThat(stored).isEmpty();
		assertThat(result.order().outstandingBalance()).isEqualByComparingTo("60.00");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "\t\n"})
	void rejectsABlankOrMissingReasonOnDeleteWith400AndKeepsThePayment(String reason) {
		service.record(ORDER_ID, request("40.00"));

		assertThatThrownBy(() -> service.delete(ORDER_ID, 700L, reason)).isInstanceOf(InvalidRequestException.class)
				.satisfies(ex -> assertThat(((InvalidRequestException) ex).getField()).isEqualTo("reason"));
		assertThatThrownBy(() -> service.delete(ORDER_ID, 700L, null)).isInstanceOf(InvalidRequestException.class);

		assertThat(stored).hasSize(1);
		verify(audit, never()).record(any(), any(), eq(AuditAction.PAYMENT_DELETED), any(), any(), any());
	}

	@Test
	void acceptsAReasonOfExactlyTheAuditColumnSizeAndRejectsOneCharacterMore() {
		service.record(ORDER_ID, request("40.00"));
		String tooLong = "x".repeat(1001);

		assertThatThrownBy(() -> service.delete(ORDER_ID, 700L, tooLong)).isInstanceOf(InvalidRequestException.class);
		assertThat(stored).hasSize(1);

		service.delete(ORDER_ID, 700L, "x".repeat(1000));
		ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
		verify(audit).record(any(), any(), eq(AuditAction.PAYMENT_DELETED), any(), any(), reason.capture());
		assertThat(reason.getValue()).hasSize(1000);
	}

	// the version

	@Test
	void movesTheOrderVersionOnEveryChangeThroughAPessimisticForceIncrement() {
		service.record(ORDER_ID, request("40.00"));
		service.update(ORDER_ID, 700L, request("50.00"));
		service.delete(ORDER_ID, 700L, "mistake");

		verify(entityManager, times(3)).lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
	}

	// reading

	@Test
	void listsAnOrdersPaymentsForAnAdminWithTheRecordingLogin() {
		Payment payment = withId(TestData.payment(order, "40.00", adminAccount), 700L);
		when(payments.findByWorkOrderId(eq(ORDER_ID), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(payment)));

		PageResponse<PaymentResponse> result = service.list(ORDER_ID, PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "paidAt")));

		assertThat(result.content()).containsExactly(new StaffPaymentResponse(700L, new BigDecimal("40.00"), TestData.NOW, "ada"));
		assertThat(result.totalElements()).isEqualTo(1);
	}

	@Test
	void listsAnOrdersPaymentsForTheCustomerItWasPlacedUnderWithoutTheRecordingLogin() {
		actingAsCustomer(CUSTOMER_ID);
		Payment payment = withId(TestData.payment(order, "40.00", adminAccount), 700L);
		when(payments.findByWorkOrderId(eq(ORDER_ID), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(payment)));

		PageResponse<PaymentResponse> result = service.list(ORDER_ID, PageRequest.of(0, 20));

		assertThat(result.content()).containsExactly(new CustomerPaymentResponse(700L, new BigDecimal("40.00"), TestData.NOW));
	}

	@Test
	void addsTheIdAsATieBreakerInTheDirectionOfTheFirstSortOrder() {
		when(payments.findByWorkOrderId(eq(ORDER_ID), any(Pageable.class))).thenReturn(Page.empty());

		service.list(ORDER_ID, PageRequest.of(2, 5, Sort.by(Sort.Direction.ASC, "amount")));

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
		verify(payments).findByWorkOrderId(eq(ORDER_ID), pageable.capture());
		assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
		assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
		assertThat(pageable.getValue().getSort().toList()).extracting(Sort.Order::getProperty, Sort.Order::getDirection)
				.containsExactly(tuple("amount", Sort.Direction.ASC),
						tuple("id", Sort.Direction.ASC));
	}

	@Test
	void refusesAMechanicBeforeLookingAtTheOrderWhetherItExistsOrNot() {
		actingAsMechanic(MECHANIC_ID);

		assertThatThrownBy(() -> service.list(ORDER_ID, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.list(9999L, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(workOrders, payments);
	}

	@Test
	void refusesAnotherCustomerAndAnUnknownOrderToACustomerWithTheSame403() {
		actingAsCustomer(OTHER_CUSTOMER_ID);
		when(workOrders.findById(9999L)).thenReturn(Optional.empty());

		AccessDeniedException foreign = catchAccessDenied(ORDER_ID);
		AccessDeniedException unknown = catchAccessDenied(9999L);

		assertThat(foreign).hasMessage(unknown.getMessage());
		verifyNoInteractions(payments);
	}

	@Test
	void answers404ForAnUnknownOrderToAnAdmin() {
		when(workOrders.findById(9999L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.list(9999L, PageRequest.of(0, 20))).isInstanceOf(ResourceNotFoundException.class);
	}

	@Test
	void keysACustomersAccessOnTheOrdersCustomerAndNeverOnAMissingCustomerId() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(null);

		assertThatThrownBy(() -> service.list(ORDER_ID, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);
	}

	private AccessDeniedException catchAccessDenied(long orderId) {
		return catchThrowableOfType(AccessDeniedException.class, () -> service.list(orderId, PageRequest.of(0, 20)));
	}

	// helpers

	private void actingAsAdmin() {
		lenient().when(actor.role()).thenReturn(Role.ADMIN);
		lenient().when(actor.employeeId()).thenReturn(ADMIN_EMPLOYEE_ID);
		lenient().when(actor.accountId()).thenReturn(ADMIN_ACCOUNT_ID);
		lenient().when(actor.customerId()).thenReturn(null);
	}

	private void actingAsMechanic(long employeeId) {
		lenient().when(actor.role()).thenReturn(Role.MECHANIC);
		lenient().when(actor.employeeId()).thenReturn(employeeId);
		lenient().when(actor.customerId()).thenReturn(null);
	}

	private void actingAsCustomer(long customerId) {
		lenient().when(actor.role()).thenReturn(Role.CUSTOMER);
		lenient().when(actor.employeeId()).thenReturn(null);
		lenient().when(actor.customerId()).thenReturn(customerId);
	}

	private static PaymentRequest request(String amount) {
		return new PaymentRequest(new BigDecimal(amount));
	}

	private static <T> T withId(T entity, long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
