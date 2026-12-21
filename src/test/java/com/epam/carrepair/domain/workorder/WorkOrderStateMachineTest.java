package com.epam.carrepair.domain.workorder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static com.epam.carrepair.domain.Role.ADMIN;
import static com.epam.carrepair.domain.Role.CUSTOMER;
import static com.epam.carrepair.domain.Role.MECHANIC;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.APPOINTMENT;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.CANCELLED;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.CLOSED;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.IN_PROGRESS;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.ON_HOLD;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.PAID;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.READY;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.WORK_ORDER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkOrderStateMachineTest {

	private static final String REASON = "Customer withdrew";

	/** The complete edge catalogue (E1-E9 and rollbacks R1-R4), keyed by id. */
	private static final Map<String, Edge> CATALOGUE = Map.ofEntries(
			Map.entry("E1", new Edge(APPOINTMENT, WORK_ORDER)),
			Map.entry("E2", new Edge(WORK_ORDER, IN_PROGRESS)),
			Map.entry("E3", new Edge(IN_PROGRESS, READY)),
			Map.entry("E4", new Edge(READY, PAID)),
			Map.entry("E5", new Edge(PAID, CLOSED)),
			Map.entry("E6", new Edge(APPOINTMENT, CANCELLED)),
			Map.entry("E7", new Edge(WORK_ORDER, CANCELLED)),
			Map.entry("E8", new Edge(IN_PROGRESS, ON_HOLD)),
			Map.entry("E9", new Edge(ON_HOLD, IN_PROGRESS)),
			Map.entry("R1", new Edge(WORK_ORDER, APPOINTMENT)),
			Map.entry("R2", new Edge(IN_PROGRESS, WORK_ORDER)),
			Map.entry("R3", new Edge(READY, IN_PROGRESS)),
			Map.entry("R4", new Edge(PAID, READY)));

	/** Edges the mechanic may take; every other catalogue edge is admin only. */
	private static final Set<String> MECHANIC_EDGE_IDS = Set.of("E2", "E3", "E8", "E9");

	private final WorkOrderStateMachine machine = new WorkOrderStateMachine();

	private record Edge(WorkOrderStatus from, WorkOrderStatus to) {
	}

	/** A request with every fact set so that data guards pass. */
	private static TransitionRequest request(WorkOrderStatus from, WorkOrderStatus to, Role role) {
		return new TransitionRequest(from, to, role, REASON, BigDecimal.ZERO, true, true, false);
	}

	private static TransitionRequest request(WorkOrderStatus from, WorkOrderStatus to, Role role, String reason,
			boolean mechanicAssigned, boolean hasPayments) {
		return new TransitionRequest(from, to, role, reason, BigDecimal.ZERO, mechanicAssigned, true, hasPayments);
	}

	private static Stream<Map.Entry<String, Edge>> allowedEdges() {
		return CATALOGUE.entrySet().stream();
	}

	private static Stream<Edge> cancellationEdges() {
		return Stream.of(CATALOGUE.get("E6"), CATALOGUE.get("E7"));
	}

	private static Stream<Map.Entry<String, Edge>> rollbackEdges() {
		return Stream.of("R1", "R2", "R3", "R4").map(id -> Map.entry(id, CATALOGUE.get(id)));
	}

	private static TransitionRequest readyToPaid(BigDecimal outstandingBalance, Role role) {
		return new TransitionRequest(READY, PAID, role, null, outstandingBalance, true, true, true);
	}

	// --- allowed edges ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("allowedEdges")
	void returnsTheMatchingRuleForEveryAllowedEdgeWhenAdminTakesIt(Map.Entry<String, Edge> entry) {
		Edge edge = entry.getValue();

		TransitionRule rule = machine.validate(request(edge.from(), edge.to(), ADMIN));

		assertThat(rule.id()).isEqualTo(entry.getKey());
		assertThat(rule.from()).isEqualTo(edge.from());
		assertThat(rule.to()).isEqualTo(edge.to());
	}

	@Test
	void appointmentToWorkOrderIsE1() {
		assertThat(machine.validate(request(APPOINTMENT, WORK_ORDER, ADMIN)).id()).isEqualTo("E1");
	}

	@Test
	void workOrderToInProgressIsE2() {
		assertThat(machine.validate(request(WORK_ORDER, IN_PROGRESS, ADMIN)).id()).isEqualTo("E2");
	}

	@Test
	void inProgressToReadyIsE3() {
		assertThat(machine.validate(request(IN_PROGRESS, READY, ADMIN)).id()).isEqualTo("E3");
	}

	@Test
	void readyToPaidIsE4() {
		assertThat(machine.validate(request(READY, PAID, ADMIN)).id()).isEqualTo("E4");
	}

	@Test
	void workOrderToAppointmentIsR1() {
		assertThat(machine.validate(request(WORK_ORDER, APPOINTMENT, ADMIN)).id()).isEqualTo("R1");
	}

	@Test
	void inProgressToWorkOrderIsR2() {
		assertThat(machine.validate(request(IN_PROGRESS, WORK_ORDER, ADMIN)).id()).isEqualTo("R2");
	}

	@Test
	void readyToInProgressIsR3() {
		assertThat(machine.validate(request(READY, IN_PROGRESS, ADMIN)).id()).isEqualTo("R3");
	}

	@Test
	void paidToReadyIsR4() {
		assertThat(machine.validate(request(PAID, READY, ADMIN)).id()).isEqualTo("R4");
	}

	@Test
	void paidToClosedIsE5() {
		assertThat(machine.validate(request(PAID, CLOSED, ADMIN)).id()).isEqualTo("E5");
	}

	@Test
	void appointmentToCancelledIsE6() {
		assertThat(machine.validate(request(APPOINTMENT, CANCELLED, ADMIN)).id()).isEqualTo("E6");
	}

	@Test
	void workOrderToCancelledIsE7() {
		assertThat(machine.validate(request(WORK_ORDER, CANCELLED, ADMIN)).id()).isEqualTo("E7");
	}

	@Test
	void inProgressToOnHoldIsE8() {
		assertThat(machine.validate(request(IN_PROGRESS, ON_HOLD, ADMIN)).id()).isEqualTo("E8");
	}

	@Test
	void onHoldToInProgressIsE9() {
		assertThat(machine.validate(request(ON_HOLD, IN_PROGRESS, ADMIN)).id()).isEqualTo("E9");
	}

	@Test
	void ruleKindsDistinguishForwardCancelHoldResumeAndRollback() {
		assertThat(machine.validate(request(APPOINTMENT, WORK_ORDER, ADMIN)).kind()).isEqualTo(TransitionKind.FORWARD);
		assertThat(machine.validate(request(READY, PAID, ADMIN)).kind()).isEqualTo(TransitionKind.FORWARD);
		assertThat(machine.validate(request(PAID, READY, ADMIN)).kind()).isEqualTo(TransitionKind.ROLLBACK);
		assertThat(machine.validate(request(APPOINTMENT, CANCELLED, ADMIN)).kind()).isEqualTo(TransitionKind.CANCEL);
		assertThat(machine.validate(request(WORK_ORDER, CANCELLED, ADMIN)).kind()).isEqualTo(TransitionKind.CANCEL);
		assertThat(machine.validate(request(IN_PROGRESS, ON_HOLD, ADMIN)).kind()).isEqualTo(TransitionKind.HOLD);
		assertThat(machine.validate(request(ON_HOLD, IN_PROGRESS, ADMIN)).kind()).isEqualTo(TransitionKind.RESUME);
	}

	// --- exhaustive matrix ---

	@Test
	void allowsExactlyTheCataloguePairsForAdminAcrossTheFullStatusMatrix() {
		Set<Edge> allowed = new HashSet<>();
		List<Edge> rejected = new ArrayList<>();
		for (WorkOrderStatus from : WorkOrderStatus.values()) {
			for (WorkOrderStatus to : WorkOrderStatus.values()) {
				try {
					machine.validate(request(from, to, ADMIN, REASON, true, false));
					allowed.add(new Edge(from, to));
				}
				catch (IllegalTransitionException e) {
					rejected.add(new Edge(from, to));
				}
			}
		}

		assertThat(allowed).containsExactlyInAnyOrderElementsOf(CATALOGUE.values());
		assertThat(allowed).hasSize(13);
		assertThat(rejected).hasSize(64 - 13);
	}

	@Test
	void allowsExactlyTheMechanicEdgesForMechanicAcrossTheFullStatusMatrix() {
		Set<Edge> allowed = new HashSet<>();
		Set<Edge> forbidden = new HashSet<>();
		for (WorkOrderStatus from : WorkOrderStatus.values()) {
			for (WorkOrderStatus to : WorkOrderStatus.values()) {
				try {
					machine.validate(request(from, to, MECHANIC, REASON, true, false));
					allowed.add(new Edge(from, to));
				}
				catch (TransitionForbiddenException e) {
					forbidden.add(new Edge(from, to));
				}
				catch (IllegalTransitionException e) {
					// not an edge of the catalogue
				}
			}
		}

		Set<Edge> mechanicEdges = new HashSet<>();
		MECHANIC_EDGE_IDS.forEach(id -> mechanicEdges.add(CATALOGUE.get(id)));
		Set<Edge> adminOnlyEdges = new HashSet<>(CATALOGUE.values());
		adminOnlyEdges.removeAll(mechanicEdges);
		assertThat(allowed).containsExactlyInAnyOrderElementsOf(mechanicEdges).hasSize(4);
		assertThat(forbidden).containsExactlyInAnyOrderElementsOf(adminOnlyEdges).hasSize(9);
	}

	@Test
	void allowsNoEdgeForCustomerAcrossTheFullStatusMatrix() {
		Set<Edge> allowed = new HashSet<>();
		Set<Edge> forbidden = new HashSet<>();
		for (WorkOrderStatus from : WorkOrderStatus.values()) {
			for (WorkOrderStatus to : WorkOrderStatus.values()) {
				try {
					machine.validate(request(from, to, CUSTOMER, REASON, true, false));
					allowed.add(new Edge(from, to));
				}
				catch (TransitionForbiddenException e) {
					forbidden.add(new Edge(from, to));
				}
				catch (IllegalTransitionException e) {
					// not an edge of the catalogue
				}
			}
		}

		assertThat(allowed).isEmpty();
		assertThat(forbidden).containsExactlyInAnyOrderElementsOf(CATALOGUE.values()).hasSize(13);
	}

	@TestFactory
	Stream<DynamicTest> rejectsEveryNonCataloguePairWithIllegalTransition() {
		Set<Edge> catalogue = new HashSet<>(CATALOGUE.values());
		List<DynamicTest> tests = new ArrayList<>();
		for (WorkOrderStatus from : WorkOrderStatus.values()) {
			for (WorkOrderStatus to : WorkOrderStatus.values()) {
				if (!catalogue.contains(new Edge(from, to))) {
					tests.add(DynamicTest.dynamicTest(from + " -> " + to,
							() -> assertThatThrownBy(() -> machine.validate(request(from, to, ADMIN)))
									.isInstanceOf(IllegalTransitionException.class)));
				}
			}
		}
		return tests.stream();
	}

	@Test
	void illegalTransitionWinsOverRoleForNonexistentEdges() {
		assertThatThrownBy(() -> machine.validate(request(APPOINTMENT, IN_PROGRESS, CUSTOMER)))
				.isInstanceOf(IllegalTransitionException.class);
		assertThatThrownBy(() -> machine.validate(request(READY, CLOSED, MECHANIC)))
				.isInstanceOf(IllegalTransitionException.class);
	}

	// --- rejected examples named by the plan ---

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("skippingPairs")
	void rejectsSkippingStatuses(WorkOrderStatus from, WorkOrderStatus to) {
		assertThatThrownBy(() -> machine.validate(request(from, to, ADMIN)))
				.isInstanceOf(IllegalTransitionException.class);
	}

	private static Stream<Arguments> skippingPairs() {
		return Stream.of(
				Arguments.of(APPOINTMENT, IN_PROGRESS),
				Arguments.of(WORK_ORDER, READY),
				Arguments.of(IN_PROGRESS, PAID),
				Arguments.of(READY, CLOSED));
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("backwardPairs")
	void rejectsBackwardMovesThatAreNotRollbackEdges(WorkOrderStatus from, WorkOrderStatus to) {
		assertThatThrownBy(() -> machine.validate(request(from, to, ADMIN)))
				.isInstanceOf(IllegalTransitionException.class);
	}

	private static Stream<Arguments> backwardPairs() {
		return Stream.of(
				Arguments.of(CLOSED, PAID),
				Arguments.of(CANCELLED, APPOINTMENT),
				Arguments.of(ON_HOLD, WORK_ORDER),
				Arguments.of(ON_HOLD, APPOINTMENT),
				Arguments.of(READY, WORK_ORDER),
				Arguments.of(READY, APPOINTMENT),
				Arguments.of(IN_PROGRESS, APPOINTMENT));
	}

	@ParameterizedTest
	@EnumSource(WorkOrderStatus.class)
	void rejectsSelfTransitions(WorkOrderStatus status) {
		assertThatThrownBy(() -> machine.validate(request(status, status, ADMIN)))
				.isInstanceOf(IllegalTransitionException.class);
	}

	@Test
	void rejectsOnHoldToReadyOnHoldToCancelledAndInProgressToCancelled() {
		assertThatThrownBy(() -> machine.validate(request(ON_HOLD, READY, ADMIN)))
				.isInstanceOf(IllegalTransitionException.class);
		assertThatThrownBy(() -> machine.validate(request(ON_HOLD, CANCELLED, ADMIN)))
				.isInstanceOf(IllegalTransitionException.class);
		assertThatThrownBy(() -> machine.validate(request(IN_PROGRESS, CANCELLED, ADMIN)))
				.isInstanceOf(IllegalTransitionException.class);
	}

	// --- terminal statuses ---

	@ParameterizedTest(name = "from {0}")
	@EnumSource(value = WorkOrderStatus.class, names = {"CLOSED", "CANCELLED"})
	void rejectsEveryTransitionOutOfATerminalStatusForAllTargetsAndRoles(WorkOrderStatus terminal) {
		for (WorkOrderStatus target : WorkOrderStatus.values()) {
			for (Role role : Role.values()) {
				assertThatThrownBy(() -> machine.validate(request(terminal, target, role)))
						.as("%s -> %s as %s", terminal, target, role)
						.isInstanceOf(IllegalTransitionException.class);
			}
		}
	}

	@Test
	void marksExactlyClosedAndCancelledAsTerminal() {
		Set<WorkOrderStatus> terminal = EnumSet.noneOf(WorkOrderStatus.class);
		for (WorkOrderStatus status : WorkOrderStatus.values()) {
			if (status.isTerminal()) {
				terminal.add(status);
			}
		}

		assertThat(terminal).containsExactlyInAnyOrder(CLOSED, CANCELLED);
	}

	@Test
	void hasEightStatuses() {
		assertThat(WorkOrderStatus.values()).hasSize(8);
	}

	// --- cancellation reason ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("cancellationEdges")
	void acceptsCancellationWithAReason(Edge edge) {
		TransitionRule rule = machine.validate(request(edge.from(), edge.to(), ADMIN, REASON, true, false));

		assertThat(rule.kind()).isEqualTo(TransitionKind.CANCEL);
	}

	@ParameterizedTest(name = "{0} reason=''{1}''")
	@MethodSource("cancellationEdgesWithBlankReasons")
	void rejectsCancellationWithoutAReason(Edge edge, String reason) {
		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), ADMIN, reason, true, false)))
				.isInstanceOf(MissingReasonException.class);
	}

	private static Stream<Arguments> cancellationEdgesWithBlankReasons() {
		return cancellationEdges().flatMap(edge -> Stream.of(null, "", " ", "   ", "\t\n")
				.map(reason -> Arguments.of(edge, reason)));
	}

	// --- cancellation with payments ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("cancellationEdges")
	void rejectsCancellationWhilePaymentsAreRecorded(Edge edge) {
		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), ADMIN, REASON, true, true)))
				.isInstanceOf(PreconditionFailedException.class);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cancellationEdges")
	void reportsAMissingReasonBeforeRecordedPayments(Edge edge) {
		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), ADMIN, " ", true, true)))
				.isInstanceOf(MissingReasonException.class);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cancellationEdges")
	void reportsAForbiddenRoleBeforeAMissingReasonOrRecordedPayments(Edge edge) {
		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), MECHANIC, null, true, true)))
				.isInstanceOf(TransitionForbiddenException.class);
	}

	// --- roles ---

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"E2", "E3", "E8", "E9"})
	void allowsMechanicOnWorkEdges(String id) {
		Edge edge = CATALOGUE.get(id);

		assertThat(machine.validate(request(edge.from(), edge.to(), MECHANIC)).id()).isEqualTo(id);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"E1", "E4", "E5", "E6", "E7", "R1", "R2", "R3", "R4"})
	void rejectsMechanicOnAdminOnlyEdges(String id) {
		Edge edge = CATALOGUE.get(id);

		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), MECHANIC)))
				.isInstanceOf(TransitionForbiddenException.class);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("allowedEdges")
	void rejectsCustomerOnEveryExistingEdge(Map.Entry<String, Edge> entry) {
		Edge edge = entry.getValue();

		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), CUSTOMER)))
				.isInstanceOf(TransitionForbiddenException.class);
	}

	// --- payment guard (E4) ---

	@ParameterizedTest(name = "balance {0}")
	@ValueSource(strings = {"0", "0.0", "0.00", "0.000", "-0", "-0.00"})
	void marksTheOrderPaidWhenTheBalanceIsZeroAtAnyScale(String balance) {
		TransitionRule rule = machine.validate(readyToPaid(new BigDecimal(balance), ADMIN));

		assertThat(rule.id()).isEqualTo("E4");
	}

	@ParameterizedTest(name = "balance {0}")
	@ValueSource(strings = {"100.00", "0.01", "0.001", "1", "1000000.00", "-0.01", "-100.00", "-1"})
	void rejectsMarkingPaidWhileTheBalanceIsNotZero(String balance) {
		assertThatThrownBy(() -> machine.validate(readyToPaid(new BigDecimal(balance), ADMIN)))
				.isInstanceOf(PreconditionFailedException.class);
	}

	@Test
	void rejectsMarkingPaidWhenTheBalanceIsUnknown() {
		assertThatThrownBy(() -> machine.validate(readyToPaid(null, ADMIN)))
				.isInstanceOf(PreconditionFailedException.class);
	}

	@Test
	void marksTheOrderPaidWithoutAReason() {
		assertThat(machine.validate(readyToPaid(new BigDecimal("0.00"), ADMIN)).reasonRequired()).isFalse();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = Role.class, names = {"MECHANIC", "CUSTOMER"})
	void reportsAForbiddenRoleBeforeTheBalanceOnTheTransitionToPaid(Role role) {
		assertThatThrownBy(() -> machine.validate(readyToPaid(new BigDecimal("100.00"), role)))
				.isInstanceOf(TransitionForbiddenException.class);
		assertThatThrownBy(() -> machine.validate(readyToPaid(BigDecimal.ZERO, role)))
				.isInstanceOf(TransitionForbiddenException.class);
	}

	// --- rollbacks (R1-R4) ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rollbackEdges")
	void acceptsRollbackForAdminWithAReasonEvenWhenPaymentsAreRecorded(Map.Entry<String, Edge> entry) {
		Edge edge = entry.getValue();

		TransitionRule withPayments = machine.validate(request(edge.from(), edge.to(), ADMIN, REASON, true, true));
		TransitionRule withoutPayments = machine.validate(request(edge.from(), edge.to(), ADMIN, REASON, true, false));

		assertThat(withPayments.id()).isEqualTo(entry.getKey());
		assertThat(withoutPayments.id()).isEqualTo(entry.getKey());
		assertThat(withPayments.kind()).isEqualTo(TransitionKind.ROLLBACK);
	}

	@ParameterizedTest(name = "{0} reason=''{1}''")
	@MethodSource("rollbackEdgesWithBlankReasons")
	void rejectsRollbackWithoutAReason(Map.Entry<String, Edge> entry, String reason) {
		Edge edge = entry.getValue();

		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), ADMIN, reason, true, true)))
				.isInstanceOf(MissingReasonException.class);
	}

	private static Stream<Arguments> rollbackEdgesWithBlankReasons() {
		return rollbackEdges().flatMap(entry -> Stream.of(null, "", " ", "   ", "\t\n")
				.map(reason -> Arguments.of(entry, reason)));
	}

	@ParameterizedTest(name = "{0} as {1}")
	@MethodSource("rollbackEdgesForNonAdminRoles")
	void rejectsRollbackForMechanicAndCustomerAsForbidden(Map.Entry<String, Edge> entry, Role role) {
		Edge edge = entry.getValue();

		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), role, REASON, true, false)))
				.isInstanceOf(TransitionForbiddenException.class);
		assertThatThrownBy(() -> machine.validate(request(edge.from(), edge.to(), role, null, true, true)))
				.isInstanceOf(TransitionForbiddenException.class);
	}

	private static Stream<Arguments> rollbackEdgesForNonAdminRoles() {
		return rollbackEdges().flatMap(entry -> Stream.of(MECHANIC, CUSTOMER)
				.map(role -> Arguments.of(entry, role)));
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("rollbacksFromStatusesWithoutOne")
	void rejectsRollbacksFromClosedCancelledAppointmentAndOnHold(WorkOrderStatus from, WorkOrderStatus to) {
		assertThatThrownBy(() -> machine.validate(request(from, to, ADMIN)))
				.isInstanceOf(IllegalTransitionException.class);
	}

	private static Stream<Arguments> rollbacksFromStatusesWithoutOne() {
		Set<Edge> catalogue = new HashSet<>(CATALOGUE.values());
		return Stream.of(CLOSED, CANCELLED, APPOINTMENT, ON_HOLD).flatMap(from ->
				Stream.of(APPOINTMENT, WORK_ORDER, IN_PROGRESS, READY, PAID)
						.filter(to -> !catalogue.contains(new Edge(from, to)))
						.map(to -> Arguments.of(from, to)));
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("twoStepRollbacks")
	void rejectsTwoStepRollbacks(WorkOrderStatus from, WorkOrderStatus to) {
		assertThatThrownBy(() -> machine.validate(request(from, to, ADMIN)))
				.isInstanceOf(IllegalTransitionException.class);
	}

	private static Stream<Arguments> twoStepRollbacks() {
		return Stream.of(
				Arguments.of(PAID, IN_PROGRESS),
				Arguments.of(PAID, WORK_ORDER),
				Arguments.of(PAID, APPOINTMENT),
				Arguments.of(READY, WORK_ORDER),
				Arguments.of(READY, APPOINTMENT),
				Arguments.of(IN_PROGRESS, APPOINTMENT));
	}

	@Test
	void doesNotLetAMechanicRollBackThroughTheBalanceGuardOrAMissingReason() {
		assertThatThrownBy(() -> machine.validate(request(PAID, READY, MECHANIC, null, true, true)))
				.isInstanceOf(TransitionForbiddenException.class);
		assertThatThrownBy(() -> machine.validate(request(PAID, IN_PROGRESS, MECHANIC)))
				.isInstanceOf(IllegalTransitionException.class);
	}

	// --- mechanic assignment ---

	@Test
	void rejectsOpeningTheWorkOrderWithoutAnAssignedMechanic() {
		assertThatThrownBy(() -> machine.validate(request(APPOINTMENT, WORK_ORDER, ADMIN, null, false, false)))
				.isInstanceOf(PreconditionFailedException.class);
	}

	@Test
	void rejectsOpeningTheWorkOrderWithoutAComplaint() {
		TransitionRequest withoutComplaint = new TransitionRequest(APPOINTMENT, WORK_ORDER, ADMIN, null, BigDecimal.ZERO, true,
				false, false);

		assertThatThrownBy(() -> machine.validate(withoutComplaint)).isInstanceOf(PreconditionFailedException.class)
				.hasMessageContaining("complaint");
	}

	@Test
	void checksTheComplaintOnlyOnTheOpeningEdgeAndAfterTheRole() {
		TransitionRequest mechanicOpening = new TransitionRequest(APPOINTMENT, WORK_ORDER, MECHANIC, null, BigDecimal.ZERO,
				true, false, false);
		TransitionRequest startingWithoutComplaint = new TransitionRequest(WORK_ORDER, IN_PROGRESS, MECHANIC, null,
				BigDecimal.ZERO, true, false, false);

		assertThatThrownBy(() -> machine.validate(mechanicOpening)).isInstanceOf(TransitionForbiddenException.class);
		assertThatCode(() -> machine.validate(startingWithoutComplaint)).doesNotThrowAnyException();
	}

	@Test
	void opensTheWorkOrderWithoutAReasonWhenAMechanicIsAssigned() {
		assertThatCode(() -> machine.validate(request(APPOINTMENT, WORK_ORDER, ADMIN, null, true, false)))
				.doesNotThrowAnyException();
	}

	@Test
	void doesNotRequireAMechanicOrAReasonOnOtherForwardEdges() {
		assertThat(machine.validate(request(WORK_ORDER, IN_PROGRESS, ADMIN, null, false, true)).id()).isEqualTo("E2");
		assertThat(machine.validate(request(IN_PROGRESS, READY, MECHANIC, null, false, true)).id()).isEqualTo("E3");
		assertThat(machine.validate(request(PAID, CLOSED, ADMIN, null, false, true)).id()).isEqualTo("E5");
		assertThat(machine.validate(request(IN_PROGRESS, ON_HOLD, MECHANIC, null, false, true)).id()).isEqualTo("E8");
		assertThat(machine.validate(request(ON_HOLD, IN_PROGRESS, MECHANIC, null, false, true)).id()).isEqualTo("E9");
	}

	// --- request validation ---

	@Test
	void rejectsRequestsWithoutStatusesOrRole() {
		assertThatThrownBy(() -> new TransitionRequest(null, READY, ADMIN, null, null, true, true, false))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new TransitionRequest(READY, null, ADMIN, null, null, true, true, false))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new TransitionRequest(READY, PAID, null, null, null, true, true, false))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// --- line items and allowed transitions ---

	@ParameterizedTest(name = "{0}")
	@EnumSource(WorkOrderStatus.class)
	void reportsLineItemEditabilityForEveryStatus(WorkOrderStatus status) {
		Set<WorkOrderStatus> editable = Set.of(APPOINTMENT, WORK_ORDER, IN_PROGRESS, ON_HOLD);

		assertThat(machine.isLineItemEditable(status)).isEqualTo(editable.contains(status));
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(WorkOrderStatus.class)
	void letsAnAdminEditLinesBeforeReadyAndAMechanicOnlyWhileTheWorkIsDone(WorkOrderStatus status) {
		assertThat(machine.isLineItemEditableBy(ADMIN, status)).isEqualTo(machine.isLineItemEditable(status));
		assertThat(machine.isLineItemEditableBy(MECHANIC, status))
				.isEqualTo(status == IN_PROGRESS || status == ON_HOLD);
		assertThat(machine.isLineItemEditableBy(CUSTOMER, status)).isFalse();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(WorkOrderStatus.class)
	void allowsEditingTheComplaintAndMechanicOnlyBeforeReady(WorkOrderStatus status) {
		Set<WorkOrderStatus> editable = Set.of(APPOINTMENT, WORK_ORDER, IN_PROGRESS, ON_HOLD);

		assertThat(machine.isDetailEditable(status)).isEqualTo(editable.contains(status));
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(WorkOrderStatus.class)
	void letsStaffRecordDiagnosticsInEveryNonTerminalStatusBeforePaidAndACustomerNever(WorkOrderStatus status) {
		Set<WorkOrderStatus> open = Set.of(APPOINTMENT, WORK_ORDER, IN_PROGRESS, ON_HOLD, READY);

		assertThat(machine.isDiagnosticsEditableBy(ADMIN, status)).isEqualTo(open.contains(status));
		assertThat(machine.isDiagnosticsEditableBy(MECHANIC, status)).isEqualTo(open.contains(status));
		assertThat(machine.isDiagnosticsEditableBy(CUSTOMER, status)).isFalse();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(WorkOrderStatus.class)
	void allowsPaymentsOnlyWhileTheOrderIsReady(WorkOrderStatus status) {
		assertThat(machine.isPaymentEditable(status)).isEqualTo(status == READY);
	}

	@ParameterizedTest
	@EnumSource(WorkOrderStatus.class)
	void listsTheRulesOfARoleOutOfAStatusInDocumentationOrderConsistentWithAllowedTransitions(WorkOrderStatus status) {
		for (Role role : Role.values()) {
			List<TransitionRule> rules = machine.rulesFrom(status, role);

			assertThat(rules).allMatch(rule -> rule.from() == status && rule.allowedRoles().contains(role));
			assertThat(rules).extracting(TransitionRule::to)
					.containsExactlyInAnyOrderElementsOf(machine.allowedTransitions(status, role));
			assertThat(machine.rules().stream().filter(rules::contains).toList()).isEqualTo(rules);
		}
	}

	@Test
	void listsTheRollbackAndTheForwardRuleOutOfReadyForAdminAndNoneForCustomer() {
		assertThat(machine.rulesFrom(READY, ADMIN)).extracting(TransitionRule::id).containsExactly("E4", "R3");
		assertThat(machine.rulesFrom(IN_PROGRESS, MECHANIC)).extracting(TransitionRule::id).containsExactly("E3", "E8");
		assertThat(machine.rulesFrom(READY, CUSTOMER)).isEmpty();
	}

	@Test
	void listsAllowedTargetsForAdmin() {
		assertThat(machine.allowedTransitions(APPOINTMENT, ADMIN)).containsExactlyInAnyOrder(WORK_ORDER, CANCELLED);
		assertThat(machine.allowedTransitions(WORK_ORDER, ADMIN))
				.containsExactlyInAnyOrder(IN_PROGRESS, CANCELLED, APPOINTMENT);
		assertThat(machine.allowedTransitions(IN_PROGRESS, ADMIN))
				.containsExactlyInAnyOrder(READY, ON_HOLD, WORK_ORDER);
		assertThat(machine.allowedTransitions(ON_HOLD, ADMIN)).containsExactly(IN_PROGRESS);
		assertThat(machine.allowedTransitions(READY, ADMIN)).containsExactlyInAnyOrder(PAID, IN_PROGRESS);
		assertThat(machine.allowedTransitions(PAID, ADMIN)).containsExactlyInAnyOrder(CLOSED, READY);
		assertThat(machine.allowedTransitions(CLOSED, ADMIN)).isEmpty();
		assertThat(machine.allowedTransitions(CANCELLED, ADMIN)).isEmpty();
	}

	@Test
	void listsAllowedTargetsForMechanic() {
		assertThat(machine.allowedTransitions(WORK_ORDER, MECHANIC)).containsExactly(IN_PROGRESS);
		assertThat(machine.allowedTransitions(IN_PROGRESS, MECHANIC)).containsExactlyInAnyOrder(READY, ON_HOLD);
		assertThat(machine.allowedTransitions(ON_HOLD, MECHANIC)).containsExactly(IN_PROGRESS);
		assertThat(machine.allowedTransitions(APPOINTMENT, MECHANIC)).isEmpty();
		assertThat(machine.allowedTransitions(READY, MECHANIC)).isEmpty();
		assertThat(machine.allowedTransitions(PAID, MECHANIC)).isEmpty();
		assertThat(machine.allowedTransitions(CLOSED, MECHANIC)).isEmpty();
		assertThat(machine.allowedTransitions(CANCELLED, MECHANIC)).isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(WorkOrderStatus.class)
	void listsNoAllowedTargetsForCustomer(WorkOrderStatus status) {
		assertThat(machine.allowedTransitions(status, CUSTOMER)).isEmpty();
	}

	// --- rule documentation ---

	@Test
	void everyRuleHasAUniqueIdAndANonBlankDescription() {
		List<TransitionRule> rules = machine.rules();

		assertThat(rules).extracting(TransitionRule::id).doesNotHaveDuplicates();
		assertThat(rules).allSatisfy(rule -> {
			assertThat(rule.description()).isNotBlank();
			assertThat(rule.allowedRoles()).isNotEmpty().doesNotContain(CUSTOMER);
		});
		assertThat(rules).extracting(TransitionRule::id)
				.containsExactlyInAnyOrder("E1", "E2", "E3", "E4", "E5", "E6", "E7", "E8", "E9", "R1", "R2", "R3", "R4");
		assertThat(rules).hasSize(13);
		assertThat(rules).filteredOn(rule -> rule.kind() == TransitionKind.ROLLBACK)
				.extracting(TransitionRule::id).containsExactlyInAnyOrder("R1", "R2", "R3", "R4");
		assertThat(rules).filteredOn(rule -> rule.kind() == TransitionKind.ROLLBACK)
				.allSatisfy(rule -> {
					assertThat(rule.allowedRoles()).containsExactly(ADMIN);
					assertThat(rule.reasonRequired()).isTrue();
				});
	}

	@Test
	void everyEdgeConnectsAUniquePairOfStatuses() {
		assertThat(machine.rules()).extracting(rule -> new Edge(rule.from(), rule.to())).doesNotHaveDuplicates();
	}

	@Test
	void everyRuleWithAGuardExplainsItsFailure() {
		assertThat(machine.rules())
				.filteredOn(rule -> rule.id().equals("E1") || rule.id().equals("E4") || rule.id().equals("E6") || rule.id().equals("E7"))
				.allSatisfy(rule -> assertThat(rule.preconditionMessage()).isNotBlank());
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\t"})
	void ignoresTheReasonOnEdgesThatDoNotRequireOne(String reason) {
		assertThat(machine.validate(request(IN_PROGRESS, READY, ADMIN, reason, true, false)).id()).isEqualTo("E3");
	}

}
