package com.epam.carrepair.service.audit;

import java.time.Clock;
import java.time.ZoneOffset;

import com.epam.carrepair.entity.AuditLogEntry;
import com.epam.carrepair.repository.AuditLogRepository;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

	@Mock
	private AuditLogRepository auditLog;
	@Mock
	private CurrentActor actor;

	private AuditService audit;

	@BeforeEach
	void createService() {
		audit = new AuditService(auditLog, actor, Clock.fixed(TestData.NOW, ZoneOffset.UTC));
	}

	@Test
	void writesTheActorTheClockTimeAndEveryGivenField() {
		when(actor.username()).thenReturn("ada");
		when(actor.accountId()).thenReturn(42L);

		audit.record("WORK_ORDER", 7L, AuditAction.STATUS_ROLLBACK, "READY", "IN_PROGRESS", "Customer disputed the bill");

		AuditLogEntry entry = savedEntry();
		assertThat(entry.getActorUsername()).isEqualTo("ada");
		assertThat(entry.getActorAccountId()).isEqualTo(42L);
		assertThat(entry.getOccurredAt()).isEqualTo(TestData.NOW);
		assertThat(entry.getEntityType()).isEqualTo("WORK_ORDER");
		assertThat(entry.getEntityId()).isEqualTo(7L);
		assertThat(entry.getAction()).isEqualTo("STATUS_ROLLBACK");
		assertThat(entry.getOldValue()).isEqualTo("READY");
		assertThat(entry.getNewValue()).isEqualTo("IN_PROGRESS");
		assertThat(entry.getReason()).isEqualTo("Customer disputed the bill");
	}

	@Test
	void storesAbsentValuesAndAReasonThatIsBlankAsNull() {
		when(actor.username()).thenReturn("ada");
		when(actor.accountId()).thenReturn(42L);

		audit.record("PAYMENT", 3L, AuditAction.PAYMENT_RECORDED, null, "amount=50.00", "   ");

		AuditLogEntry entry = savedEntry();
		assertThat(entry.getOldValue()).isNull();
		assertThat(entry.getNewValue()).isEqualTo("amount=50.00");
		assertThat(entry.getReason()).isNull();
	}

	@Test
	void takesTheActorFromTheCurrentCallerAndNeverFromTheArguments() {
		when(actor.username()).thenReturn("mario");
		when(actor.accountId()).thenReturn(5L);

		audit.record("WORK_ORDER", 1L, AuditAction.STATUS_CHANGE, "WORK_ORDER", "IN_PROGRESS", null);

		assertThat(savedEntry().getActorUsername()).isEqualTo("mario");
		assertThat(savedEntry().getActorAccountId()).isEqualTo(5L);
	}

	@Test
	void requiresAnExistingTransaction() throws NoSuchMethodException {
		Transactional onClass = AuditService.class.getAnnotation(Transactional.class);

		assertThat(onClass).isNotNull();
		assertThat(onClass.propagation()).isEqualTo(Propagation.MANDATORY);
		assertThat(AuditService.class.getMethod("record", String.class, Long.class, AuditAction.class, String.class,
				String.class, String.class).getAnnotation(Transactional.class)).isNull();
	}

	@Test
	void cutsTextThatDoesNotFitTheColumnsAndMarksTheCut() {
		when(actor.username()).thenReturn("ada");
		when(actor.accountId()).thenReturn(42L);

		audit.record("WORK_ORDER", 7L, AuditAction.TOTAL_CHANGE, "x".repeat(2001), "y".repeat(2000), "z".repeat(1001));

		AuditLogEntry entry = savedEntry();
		assertThat(entry.getOldValue()).hasSize(AuditRecord.MAX_VALUE_LENGTH).endsWith(AuditRecord.TRUNCATION_MARKER);
		assertThat(entry.getNewValue()).isEqualTo("y".repeat(2000));
		assertThat(entry.getReason()).hasSize(AuditRecord.MAX_REASON_LENGTH).endsWith(AuditRecord.TRUNCATION_MARKER);
	}

	@Test
	void keepsTextOfExactlyTheColumnLengthWhole() {
		when(actor.username()).thenReturn("ada");
		when(actor.accountId()).thenReturn(42L);

		audit.record("WORK_ORDER", 7L, AuditAction.STATUS_CANCEL, null, null, "r".repeat(1000));

		assertThat(savedEntry().getReason()).isEqualTo("r".repeat(1000));
	}

	@Test
	void doesNotSplitASurrogatePairWhenCutting() {
		when(actor.username()).thenReturn("ada");
		when(actor.accountId()).thenReturn(42L);
		int cut = AuditRecord.MAX_REASON_LENGTH - AuditRecord.TRUNCATION_MARKER.length();
		String reason = "a".repeat(cut - 1) + "🚗" + "b".repeat(50);

		audit.record("WORK_ORDER", 7L, AuditAction.STATUS_CANCEL, null, null, reason);

		String stored = savedEntry().getReason();
		assertThat(stored).isEqualTo("a".repeat(cut - 1) + AuditRecord.TRUNCATION_MARKER);
		assertThat(stored.length()).isLessThanOrEqualTo(AuditRecord.MAX_REASON_LENGTH);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "work_order", "WORK ORDER", "1ORDER", "WORK-ORDER", "ORDER'; DROP TABLE x", "É"})
	void rejectsAnEntityTypeThatIsNotUpperCaseWithUnderscores(String entityType) {
		assertThatThrownBy(() -> audit.record(entityType, 1L, AuditAction.STATUS_CHANGE, null, null, null))
				.isInstanceOf(IllegalArgumentException.class);

		verify(auditLog, never()).save(any(AuditLogEntry.class));
	}

	@Test
	void rejectsAnEntityTypeLongerThanTheColumn() {
		when(actor.username()).thenReturn("ada");
		assertThatThrownBy(() -> audit.record("A".repeat(51), 1L, AuditAction.STATUS_CHANGE, null, null, null))
				.isInstanceOf(IllegalArgumentException.class);

		audit.record("A".repeat(50), 1L, AuditAction.STATUS_CHANGE, null, null, null);
		verify(auditLog).save(any(AuditLogEntry.class));
	}

	@ParameterizedTest
	@ValueSource(longs = {0, -1, Long.MIN_VALUE})
	void rejectsAnEntityIdThatIsNotPositive(long entityId) {
		assertThatThrownBy(() -> audit.record("WORK_ORDER", entityId, AuditAction.STATUS_CHANGE, null, null, null))
				.isInstanceOf(IllegalArgumentException.class);

		verify(auditLog, never()).save(any(AuditLogEntry.class));
	}

	@Test
	void rejectsMissingEntityTypeIdOrAction() {
		assertThatThrownBy(() -> audit.record(null, 1L, AuditAction.STATUS_CHANGE, null, null, null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> audit.record("WORK_ORDER", null, AuditAction.STATUS_CHANGE, null, null, null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> audit.record("WORK_ORDER", 1L, null, null, null, null))
				.isInstanceOf(NullPointerException.class);

		verify(auditLog, never()).save(any(AuditLogEntry.class));
	}

	@Test
	void keepsTheFreeTextOutOfTheStringFormOfARecord() {
		AuditRecord record = new AuditRecord("WORK_ORDER", 7L, AuditAction.STATUS_CHANGE, "secret-old", "secret-new",
				"secret-reason");

		assertThat(record.toString()).contains("WORK_ORDER", "7", "STATUS_CHANGE")
				.doesNotContain("secret-old", "secret-new", "secret-reason");
	}

	@Test
	void everyActionFitsTheActionColumn() {
		for (AuditAction action : AuditAction.values()) {
			assertThat(action.name().length()).isLessThanOrEqualTo(50);
		}
	}

	private AuditLogEntry savedEntry() {
		ArgumentCaptor<AuditLogEntry> captor = ArgumentCaptor.forClass(AuditLogEntry.class);
		verify(auditLog).save(captor.capture());
		return captor.getValue();
	}

}
