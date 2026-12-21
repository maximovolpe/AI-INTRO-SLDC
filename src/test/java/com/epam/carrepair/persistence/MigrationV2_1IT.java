package com.epam.carrepair.persistence;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Version 2.1 (search prefix indexes) on the test database. Flyway reads {@code db/vendor/{vendor}}, so H2 applies its
 * own, intentionally empty, script of that version: the history must list it as applied and H2 must not have the
 * PostgreSQL-only indexes. Their existence and use on PostgreSQL are checked by {@code PostgresIndexUsageIT}.
 */
@SpringBootTest
class MigrationV2_1IT {

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void recordsVersionTwoPointOneFromTheH2VendorFolderAsApplied() {
		List<String> scripts = jdbc.queryForList(
				"SELECT script FROM flyway_schema_history WHERE version = '2.1' AND success = TRUE", String.class);

		assertThat(scripts).containsExactly("V2_1__search_prefix_indexes.sql");
	}

	@Test
	void appliesTheVersionsInOrder() {
		List<String> versions = jdbc.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE AND version IS NOT NULL "
						+ "ORDER BY installed_rank", String.class);

		assertThat(versions).containsExactly("1", "2", "2.1");
	}

	@Test
	void createsNoPostgresPatternIndexesOnH2() {
		Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.indexes "
				+ "WHERE LOWER(index_name) LIKE '%!_prefix' ESCAPE '!'", Integer.class);

		assertThat(count).isZero();
	}

}
