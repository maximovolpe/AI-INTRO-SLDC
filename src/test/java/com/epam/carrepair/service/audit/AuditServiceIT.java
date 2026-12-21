package com.epam.carrepair.service.audit;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import com.epam.carrepair.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The transaction behaviour of {@link AuditService} against the real transaction manager and database. The test is not
 * transactional, so its rows are really committed: every row it writes is removed again, and it creates no login, so
 * {@code AdminBootstrapRunnerIT} is unaffected.
 */
@SpringBootTest
class AuditServiceIT {

	private static final String ENTITY_TYPE = "AUDIT_IT";
	private static final String PHONE = "+34600123987";

	@Autowired
	private AuditService audit;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Clock clock;

	private TransactionTemplate transaction;

	@BeforeEach
	void signInAndStartClean() {
		transaction = new TransactionTemplate(transactionManager);
		Jwt jwt = Jwt.withTokenValue("not-a-real-token").header("alg", "none").subject("audit-it-admin")
				.claim(JwtService.CLAIM_ROLE, "ADMIN").claim(JwtService.CLAIM_ACCOUNT_ID, 99L).build();
		SecurityContextHolder.setContext(new SecurityContextImpl(
				new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))));
		removeCommittedRows();
	}

	@AfterEach
	void signOutAndRemoveTheCommittedRows() {
		SecurityContextHolder.clearContext();
		removeCommittedRows();
	}

	@Test
	void refusesToRecordWithoutAnActiveTransactionAndWritesNothing() {
		assertThatThrownBy(() -> audit.record(ENTITY_TYPE, 1L, AuditAction.STATUS_CHANGE, "READY", "PAID", null))
				.isInstanceOf(IllegalTransactionStateException.class);

		assertThat(auditRows()).isZero();
	}

	@Test
	void keepsTheEntryWhenTheSurroundingTransactionCommits() {
		Instant before = clock.instant();

		transaction.executeWithoutResult(status ->
				audit.record(ENTITY_TYPE, 7L, AuditAction.STATUS_ROLLBACK, "READY", "IN_PROGRESS", "Wrong total"));

		Instant after = clock.instant();
		Map<String, Object> row = jdbc.queryForMap(
				"select actor_username, actor_account_id, entity_type, entity_id, action, old_value, "
						+ "new_value, reason from audit_log where entity_type = ?", ENTITY_TYPE);
		assertThat(row).containsEntry("actor_username", "audit-it-admin")
				.containsEntry("entity_type", ENTITY_TYPE)
				.containsEntry("action", "STATUS_ROLLBACK")
				.containsEntry("old_value", "READY")
				.containsEntry("new_value", "IN_PROGRESS")
				.containsEntry("reason", "Wrong total");
		assertThat(((Number) row.get("actor_account_id")).longValue()).isEqualTo(99L);
		assertThat(((Number) row.get("entity_id")).longValue()).isEqualTo(7L);
		Instant occurredAt = jdbc.queryForObject("select occurred_at from audit_log where entity_type = ?",
				OffsetDateTime.class, ENTITY_TYPE).toInstant();
		assertThat(occurredAt).isBetween(before.minusMillis(1), after.plusMillis(1));
	}

	@Test
	void leavesNoEntryWhenTheSurroundingTransactionRollsBack() {
		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			audit.record(ENTITY_TYPE, 7L, AuditAction.TOTAL_CHANGE, "100.00", "120.00", null);
			throw new IllegalStateException("the audited change failed afterwards");
		})).isInstanceOf(IllegalStateException.class).hasMessage("the audited change failed afterwards");

		assertThat(auditRows()).isZero();
	}

	@Test
	void rollsTheChangeBackWhenTheAuditWriteFails() {
		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			jdbc.update("insert into customer (full_name, phone) values (?, ?)", "Audit IT Customer", PHONE);
			audit.record("not valid", 7L, AuditAction.TOTAL_CHANGE, "100.00", "120.00", null);
		})).isInstanceOf(IllegalArgumentException.class);

		assertThat(jdbc.queryForObject("select count(*) from customer where phone = ?", Integer.class, PHONE)).isZero();
		assertThat(auditRows()).isZero();
	}

	@Test
	void storesTheLongestReasonAndValuesTheColumnsAccept() {
		transaction.executeWithoutResult(status -> audit.record(ENTITY_TYPE, 7L, AuditAction.STATUS_CANCEL,
				"o".repeat(2500), "n".repeat(2000), "r".repeat(1000) + "extra"));

		Map<String, Object> row = jdbc.queryForMap(
				"select old_value, new_value, reason from audit_log where entity_type = ?", ENTITY_TYPE);
		assertThat((String) row.get("old_value")).hasSize(AuditRecord.MAX_VALUE_LENGTH)
				.endsWith(AuditRecord.TRUNCATION_MARKER);
		assertThat((String) row.get("new_value")).isEqualTo("n".repeat(2000));
		assertThat((String) row.get("reason")).hasSize(AuditRecord.MAX_REASON_LENGTH)
				.endsWith(AuditRecord.TRUNCATION_MARKER);
	}

	private int auditRows() {
		Integer count = jdbc.queryForObject("select count(*) from audit_log where entity_type = ?", Integer.class,
				ENTITY_TYPE);
		return count == null ? 0 : count;
	}

	private void removeCommittedRows() {
		jdbc.update("delete from audit_log where entity_type = ?", ENTITY_TYPE);
		jdbc.update("delete from customer where phone = ?", PHONE);
	}

}
