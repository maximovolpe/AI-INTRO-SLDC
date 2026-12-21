package com.epam.carrepair.repository;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import com.epam.carrepair.entity.AuditLogEntry;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The filter query behind the audit endpoint, on the test-profile database. Entries use entity types that no other
 * test writes, and the {@code @DataJpaTest} transaction is rolled back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class AuditLogRepositoryIT {

	private static final Instant T0 = TestData.NOW;

	@Autowired
	private AuditLogRepository auditLog;

	@BeforeEach
	void seed() {
		save("ada", "REPO_ORDER", 1L, "STATUS_CHANGE", T0);
		save("ada", "REPO_ORDER", 1L, "TOTAL_CHANGE", T0.plusSeconds(10));
		save("mario", "REPO_ORDER", 2L, "STATUS_CHANGE", T0.plusSeconds(20));
		save("ada", "REPO_PAYMENT", 1L, "PAYMENT_RECORDED", T0.plusSeconds(30));
		save("ada", "REPO_PAYMENT", 3L, "PAYMENT_DELETED", T0.plusSeconds(40));
	}

	@Test
	void returnsEveryEntryOfTheTypeWhenNoOtherFilterIsGiven() {
		Page<AuditLogEntry> page = search("REPO_ORDER", null, null, null, null, newestFirst());

		assertThat(page.getTotalElements()).isEqualTo(3);
		assertThat(actions(page)).containsExactly("STATUS_CHANGE", "TOTAL_CHANGE", "STATUS_CHANGE");
	}

	@Test
	void filtersByTypeAndIdTogether() {
		Page<AuditLogEntry> page = search("REPO_ORDER", 1L, null, null, null, newestFirst());

		assertThat(actions(page)).containsExactly("TOTAL_CHANGE", "STATUS_CHANGE");
	}

	@Test
	void filtersByTheExactActor() {
		assertThat(search("REPO_ORDER", null, "mario", null, null, newestFirst()).getTotalElements()).isEqualTo(1);
		assertThat(search("REPO_ORDER", null, "Mario", null, null, newestFirst()).getTotalElements()).isZero();
		assertThat(search("REPO_ORDER", null, "mar", null, null, newestFirst()).getTotalElements()).isZero();
	}

	@Test
	void includesBothBoundsOfTheTimeRange() {
		Page<AuditLogEntry> page = search("REPO_ORDER", null, null, T0.plusSeconds(10), T0.plusSeconds(20),
				newestFirst());

		assertThat(page.getTotalElements()).isEqualTo(2);
		assertThat(page.getContent()).extracting(AuditLogEntry::getOccurredAt)
				.containsExactly(T0.plusSeconds(20), T0.plusSeconds(10));
	}

	@Test
	void supportsAnOpenEndedRangeOnEitherSide() {
		assertThat(search("REPO_ORDER", null, null, T0.plusSeconds(11), null, newestFirst()).getTotalElements())
				.isEqualTo(1);
		assertThat(search("REPO_ORDER", null, null, null, T0.plusSeconds(9), newestFirst()).getTotalElements())
				.isEqualTo(1);
	}

	@Test
	void combinesEveryFilterWithAnd() {
		Page<AuditLogEntry> page = search("REPO_ORDER", 1L, "ada", T0, T0.plusSeconds(5), newestFirst());

		assertThat(actions(page)).containsExactly("STATUS_CHANGE");
	}

	@Test
	void pagesTheResultAndReportsTheTotal() {
		Page<AuditLogEntry> first = search("REPO_ORDER", null, null, null, null,
				PageRequest.of(0, 2, newestFirst()));
		Page<AuditLogEntry> second = search("REPO_ORDER", null, null, null, null,
				PageRequest.of(1, 2, newestFirst()));

		assertThat(first.getTotalElements()).isEqualTo(3);
		assertThat(first.getTotalPages()).isEqualTo(2);
		assertThat(first.getContent()).hasSize(2);
		assertThat(second.getContent()).hasSize(1);
		assertThat(second.getContent().get(0).getOccurredAt()).isEqualTo(T0);
	}

	@Test
	void returnsAnEmptyPageWhenNothingMatches() {
		Page<AuditLogEntry> page = search("REPO_ORDER", 99L, null, null, null, newestFirst());

		assertThat(page.getContent()).isEmpty();
		assertThat(page.getTotalElements()).isZero();
	}

	@Test
	void sortsAscendingAndByAnotherProperty() {
		assertThat(search("REPO_ORDER", null, null, null, null, Sort.by("occurredAt")).getContent())
				.extracting(AuditLogEntry::getOccurredAt)
				.containsExactly(T0, T0.plusSeconds(10), T0.plusSeconds(20));
		assertThat(search("REPO_ORDER", null, null, null, null, Sort.by(Sort.Direction.DESC, "entityId", "id"))
				.getContent()).extracting(AuditLogEntry::getEntityId).containsExactly(2L, 1L, 1L);
	}

	@Test
	void treatsTheFilterValuesAsDataAndNotAsQueryText() {
		assertThat(search("REPO_ORDER' or '1'='1", null, "ada' or '1'='1", null, null, newestFirst())
				.getTotalElements()).isZero();
	}

	@Test
	void rejectsASortPropertyThatTheEntityDoesNotHave() {
		assertThatThrownBy(() -> search("REPO_ORDER", null, null, null, null, Sort.by("passwordHash")))
				.isInstanceOf(RuntimeException.class);
	}

	@Test
	void exposesNoMethodThatChangesOrRemovesEntries() {
		assertThat(Arrays.stream(AuditLogRepository.class.getMethods()).map(method -> method.getName()))
				.noneMatch(name -> name.startsWith("delete") || name.startsWith("update")
						|| name.startsWith("remove") || name.equals("saveAll") || name.equals("flush"));
	}

	private Page<AuditLogEntry> search(String type, Long id, String actor, Instant from, Instant to,
			Sort sort) {
		return search(type, id, actor, from, to, PageRequest.of(0, 50, sort));
	}

	private Page<AuditLogEntry> search(String type, Long id, String actor, Instant from, Instant to,
			PageRequest pageable) {
		return auditLog.search(type, id, actor, from, to, pageable);
	}

	private static Sort newestFirst() {
		return Sort.by(Sort.Direction.DESC, "occurredAt", "id");
	}

	private static List<String> actions(Page<AuditLogEntry> page) {
		return page.getContent().stream().map(AuditLogEntry::getAction).toList();
	}

	private void save(String actor, String type, long id, String action, Instant at) {
		auditLog.save(new AuditLogEntry(actor, null, at, type, id, action, null, null, null));
	}

}
