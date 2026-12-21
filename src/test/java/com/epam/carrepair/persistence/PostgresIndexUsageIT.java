package com.epam.carrepair.persistence;

import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.SearchService;
import com.epam.carrepair.service.dto.SearchCustomerResult;
import com.epam.carrepair.service.dto.SearchResponse;
import com.epam.carrepair.service.dto.SearchVehicleResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AC-7 on real PostgreSQL 16: the application's own Flyway migrations run on a throw-away container, a few thousand
 * customers and vehicles are loaded, and {@code EXPLAIN} of the exact search SQL of the repositories (with
 * {@code enable_seqscan=off}) must show an index condition on the prefix indexes for the VIN, the license plate and
 * the phone. The same container also checks that the search returns the right rows on PostgreSQL.
 *
 * <p>Needs Docker. Without it the class is skipped by {@code @Testcontainers(disabledWithoutDocker = true)}; H2 cannot
 * show PostgreSQL plans, so nothing else covers this. The container belongs to this class alone, so the rows it loads
 * need no cleanup.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class PostgresIndexUsageIT {

	private static final Logger LOG = LoggerFactory.getLogger(PostgresIndexUsageIT.class);

	private static final int ROWS = 3000;

	// The JVM may run in a legacy zone alias (America/Buenos_Aires on the development machine) that the driver sends
	// and PostgreSQL rejects. CarRepairStationApplication pins UTC in its static initializer, but a test context may
	// open its first connection before that class is initialised, so the same rule is applied here first.
	static {
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
	}

	@Container
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

	@DynamicPropertySource
	static void usePostgres(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
	}

	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private NamedParameterJdbcTemplate namedJdbc;
	@Autowired
	private TransactionTemplate transactions;
	@Autowired
	private SearchService search;

	/**
	 * Customer {@code g} (1..3000): name {@code Customer g}, phone {@code +4930} and {@code g} padded to 7 digits, one
	 * vehicle with VIN {@code PGVIN} + {@code g} padded to 12 digits and plate {@code PG } + {@code g} padded to 5
	 * digits. Every customer whose id is a multiple of 7 is soft-deleted together with its vehicle.
	 */
	@BeforeEach
	void loadRowsOnce() {
		Integer existing = jdbc.queryForObject("select count(*) from customer", Integer.class);
		if (existing != null && existing > 0) {
			return;
		}
		jdbc.update("""
				insert into customer (full_name, phone, email, created_at)
				select 'Customer ' || g, '+4930' || lpad(g::text, 7, '0'), null, timestamptz '2026-12-16 10:00:00+00'
				  from generate_series(1, ?) g
				""", ROWS);
		jdbc.update("""
				insert into vehicle (customer_id, make, model, vin, license_plate)
				select c.id, 'Make', 'Model', 'PGVIN' || lpad(substr(c.phone, 6), 12, '0'), 'PG ' || substr(c.phone, 8)
				  from customer c
				""");
		jdbc.update("update customer set deleted = true, deleted_at = created_at where id % 7 = 0");
		jdbc.update("""
				update vehicle set deleted = true, deleted_at = timestamptz '2026-12-16 10:00:00+00'
				 where customer_id in (select id from customer where deleted)
				""");
		jdbc.execute("analyze customer");
		jdbc.execute("analyze vehicle");
	}

	@Test
	void runsTheMigrationsIncludingThePostgresPatternIndexes() {
		List<String> versions = jdbc.queryForList(
				"select version from flyway_schema_history where success order by installed_rank", String.class);
		Map<String, String> definitions = Map.of(
				"idx_vehicle_vin_prefix", "(vin varchar_pattern_ops)",
				"idx_vehicle_license_plate_prefix", "(license_plate varchar_pattern_ops)",
				"idx_customer_phone_prefix", "(phone varchar_pattern_ops)");

		assertThat(versions).containsExactly("1", "2", "2.1");
		definitions.forEach((name, column) -> assertThat(jdbc.queryForObject(
				"select indexdef from pg_indexes where schemaname = 'public' and indexname = ?", String.class, name))
				.as(name).endsWith(column));
		assertThat(jdbc.queryForObject("select count(*) from vehicle", Integer.class)).isEqualTo(ROWS);
	}

	@Test
	void answersTheVinAndPlatePrefixesOfTheVehicleSearchFromThePatternIndexes() {
		Map<String, Object> params = Map.of("vinPattern", "PGVIN00000000012%", "platePattern", "PGVIN00000000012%");
		Map<String, Object> plateParams = Map.of("vinPattern", "PG 0012%", "platePattern", "PG 0012%");

		List<String> page = explain(VehicleRepository.SEARCH_SQL + " limit 20", params);
		List<String> plate = explain(VehicleRepository.SEARCH_SQL + " limit 20", plateParams);
		List<String> count = explain("select count(*) " + VehicleRepository.SEARCH_FILTER_SQL, params);

		for (List<String> plan : List.of(page, plate, count)) {
			assertUsesPrefixIndex(plan, "idx_vehicle_vin_prefix", "vin");
			assertUsesPrefixIndex(plan, "idx_vehicle_license_plate_prefix", "license_plate");
			assertThat(String.join("\n", plan)).doesNotContain("Seq Scan");
		}
	}

	@Test
	void answersBothPhonePrefixesOfTheCustomerSearchFromThePatternIndex() {
		Map<String, Object> params = Map.of("phonePattern", "4930000012%", "plusPhonePattern", "+4930000012%");

		List<String> page = explain(CustomerRepository.PHONE_SEARCH_SQL + " limit 20", params);
		List<String> count = explain("select count(*) " + CustomerRepository.PHONE_SEARCH_FILTER_SQL, params);

		for (List<String> plan : List.of(page, count)) {
			assertThat(plan.stream().filter(line -> line.contains("idx_customer_phone_prefix"))).hasSize(2);
			assertUsesPrefixIndex(plan, "idx_customer_phone_prefix", "phone");
			assertThat(String.join("\n", plan)).doesNotContain("Seq Scan");
		}
	}

	@Test
	void findsTheRightLiveRowsOnPostgres() {
		// 120..129 match each prefix (plates "PG 00120" to "PG 00129"); 126 is a multiple of 7 and therefore deleted.
		List<Long> expected = List.of(120L, 121L, 122L, 123L, 124L, 125L, 127L, 128L, 129L);

		SearchResponse byVin = search.search("pgvin00000000012", PageRequest.of(0, 50));
		SearchResponse byPlate = search.search(" pg 0012", PageRequest.of(0, 50));
		SearchResponse byPhone = search.search("49 30 000 012", PageRequest.of(0, 50));
		SearchResponse byName = search.search("USTOMER", PageRequest.of(0, 50));
		SearchResponse wildcard = search.search("PG%0012", PageRequest.of(0, 50));

		assertThat(byVin.vehicles().content()).extracting(SearchVehicleResult::customerId).containsExactlyElementsOf(expected);
		assertThat(byPlate.vehicles().content()).extracting(SearchVehicleResult::customerId)
				.containsExactlyElementsOf(expected);
		assertThat(byPhone.customers().content()).extracting(SearchCustomerResult::id).containsExactlyElementsOf(expected);
		assertThat(byPhone.customers().totalElements()).isEqualTo(expected.size());
		assertThat(byName.customers().totalElements()).isEqualTo(ROWS - ROWS / 7);
		assertThat(byName.customers().content()).extracting(SearchCustomerResult::fullName)
				.allMatch(name -> name.startsWith("Customer "));
		assertThat(wildcard.vehicles().content()).isEmpty();
	}

	/** {@code EXPLAIN} of the statement on one connection with sequential scans disabled (as the plan prescribes). */
	private List<String> explain(String sql, Map<String, Object> params) {
		List<String> plan = transactions.execute(status -> {
			jdbc.execute("set local enable_seqscan = off");
			return namedJdbc.queryForList("explain " + sql, params, String.class);
		});
		LOG.info("EXPLAIN {} with {}:\n{}", sql.replaceAll("\\s+", " ").strip(), params, String.join("\n", plan));
		return plan;
	}

	/** The index is scanned with an index condition that uses the pattern operators, not read in full. */
	private static void assertUsesPrefixIndex(List<String> plan, String index, String column) {
		int scan = -1;
		for (int line = 0; line < plan.size(); line++) {
			if (plan.get(line).contains("Index Scan") && plan.get(line).contains(" " + index + " ")) {
				scan = line;
				break;
			}
		}
		assertThat(scan).as("index scan on %s in plan%n%s", index, String.join("\n", plan)).isNotNegative();
		assertThat(plan.get(scan + 1)).as("condition of %s", index)
				.contains("Index Cond")
				.contains("(" + column + ")::text ~>=~")
				.contains("(" + column + ")::text ~<~");
	}

}
