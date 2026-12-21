package com.epam.carrepair.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the real Flyway migrations on the test database and asserts the work-order objects and constraints V2 creates.
 * Every test is rolled back, so tests stay independent of each other.
 */
@SpringBootTest
@Transactional
class MigrationV2IT {

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@ParameterizedTest
	@ValueSource(strings = { "work_order", "line_item", "payment", "work_order_photo", "audit_log" })
	void createsTheWorkOrderTable(String table) throws SQLException {
		try (Connection connection = dataSource.getConnection();
				ResultSet tables = connection.getMetaData().getTables(null, null, table, new String[] { "TABLE" })) {
			assertThat(tables.next()).as("table %s exists", table).isTrue();
		}
	}

	@Test
	void recordsVersionTwoAsSuccessfullyApplied() {
		Integer applied = jdbc.queryForObject(
				"SELECT COUNT(*) FROM flyway_schema_history WHERE version = '2' AND success = TRUE", Integer.class);

		assertThat(applied).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "status", "mechanic_id", "vehicle_id", "customer_id", "intake_date" })
	void indexesTheWorkOrderColumn(String column) throws SQLException {
		assertThat(indexesStartingWith("work_order", column)).isNotEmpty();
	}

	@Test
	void indexesTheLineItemAndPaymentOrderReference() throws SQLException {
		assertThat(indexesStartingWith("line_item", "work_order_id")).isNotEmpty();
		assertThat(indexesStartingWith("payment", "work_order_id")).isNotEmpty();
	}

	@Test
	void indexesTheAuditLogByEntityAndByTime() throws SQLException {
		assertThat(indexColumns("audit_log")).containsValue(List.of("entity_type", "entity_id"));
		assertThat(indexesStartingWith("audit_log", "occurred_at")).isNotEmpty();
	}

	@Test
	void declaresTheColumnsThatIncrementNineMaps() throws SQLException {
		assertThat(columnsOf("work_order")).containsExactlyInAnyOrder("id", "customer_id", "vehicle_id", "status",
				"complaint", "intake_date", "advisor_id", "mechanic_id", "diagnostic_notes", "total", "started_at",
				"ready_at", "created_at", "version");
		assertThat(columnsOf("line_item")).containsExactlyInAnyOrder("id", "work_order_id", "service_id", "part_id",
				"quantity", "unit_price", "performed_by", "performed_at");
		assertThat(columnsOf("payment")).containsExactlyInAnyOrder("id", "work_order_id", "amount", "paid_at",
				"recorded_by");
		assertThat(columnsOf("work_order_photo")).containsExactlyInAnyOrder("id", "work_order_id", "file_path",
				"content_type", "uploaded_by", "uploaded_at");
		assertThat(columnsOf("audit_log")).containsExactlyInAnyOrder("id", "actor_username", "actor_account_id",
				"occurred_at", "entity_type", "entity_id", "action", "old_value", "new_value", "reason");
	}

	@Test
	void appliesDefaultsToANewWorkOrder() {
		Fixture fixture = fixture("+15551000001", "VIN-V2-DEFAULT");
		long order = insertOrder(fixture, "APPOINTMENT");

		Map<String, Object> row = jdbc.queryForMap(
				"SELECT total, version, created_at, intake_date, mechanic_id, started_at, ready_at FROM work_order WHERE id = ?",
				order);

		assertThat(row.get("total")).hasToString("0.00");
		assertThat(((Number) row.get("version")).longValue()).isZero();
		assertThat(row.get("created_at")).isNotNull();
		assertThat(row.get("intake_date")).isNotNull();
		assertThat(row.get("mechanic_id")).isNull();
		assertThat(row.get("started_at")).isNull();
		assertThat(row.get("ready_at")).isNull();
	}

	@Test
	void acceptsEveryStatusOfTheLifecycle() {
		Fixture fixture = fixture("+15551000002", "VIN-V2-STATUS");

		assertThatCode(() -> {
			for (String status : List.of("APPOINTMENT", "WORK_ORDER", "IN_PROGRESS", "ON_HOLD", "READY", "PAID",
					"CLOSED", "CANCELLED")) {
				insertOrder(fixture, status);
			}
		}).doesNotThrowAnyException();
	}

	@Test
	void rejectsAnUnknownStatus() {
		Fixture fixture = fixture("+15551000003", "VIN-V2-BADSTATUS");

		assertThatThrownBy(() -> insertOrder(fixture, "ARCHIVED")).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsANegativeTotal() {
		Fixture fixture = fixture("+15551000004", "VIN-V2-NEGTOTAL");

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO work_order (customer_id, vehicle_id, status, advisor_id, total)
				VALUES (?, ?, 'APPOINTMENT', ?, -0.01)""", fixture.customer, fixture.vehicle, fixture.advisor))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAnOrderWithoutAnAdvisor() {
		Fixture fixture = fixture("+15551000005", "VIN-V2-NOADVISOR");

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO work_order (customer_id, vehicle_id, status, advisor_id)
				VALUES (?, ?, 'APPOINTMENT', NULL)""", fixture.customer, fixture.vehicle))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAnOrderWithAnUnknownCustomerVehicleOrMechanic() {
		Fixture fixture = fixture("+15551000006", "VIN-V2-UNKNOWNREFS");

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO work_order (customer_id, vehicle_id, status, advisor_id)
				VALUES (987654, ?, 'APPOINTMENT', ?)""", fixture.vehicle, fixture.advisor))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO work_order (customer_id, vehicle_id, status, advisor_id)
				VALUES (?, 987654, 'APPOINTMENT', ?)""", fixture.customer, fixture.advisor))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO work_order (customer_id, vehicle_id, status, advisor_id, mechanic_id)
				VALUES (?, ?, 'APPOINTMENT', ?, 987654)""", fixture.customer, fixture.vehicle, fixture.advisor))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsDeletingACustomerThatHasWorkOrders() {
		Fixture fixture = fixture("+15551000007", "VIN-V2-DELCUST");
		insertOrder(fixture, "APPOINTMENT");

		assertThatThrownBy(() -> jdbc.update("DELETE FROM customer WHERE id = ?", fixture.customer))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsDeletingAVehicleThatHasWorkOrders() {
		Fixture fixture = fixture("+15551000008", "VIN-V2-DELVEH");
		insertOrder(fixture, "APPOINTMENT");

		assertThatThrownBy(() -> jdbc.update("DELETE FROM vehicle WHERE id = ?", fixture.vehicle))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void keepsTheWorkOrderWhenTheCustomerAndVehicleAreOnlySoftDeleted() {
		Fixture fixture = fixture("+15551000009", "VIN-V2-SOFTDEL");
		long order = insertOrder(fixture, "CLOSED");

		jdbc.update("UPDATE vehicle SET deleted = TRUE WHERE id = ?", fixture.vehicle);
		jdbc.update("UPDATE customer SET deleted = TRUE WHERE id = ?", fixture.customer);

		Integer remaining = jdbc.queryForObject("SELECT COUNT(*) FROM work_order WHERE id = ?", Integer.class, order);
		assertThat(remaining).isEqualTo(1);
	}

	@Test
	void rejectsDeletingAnEmployeeThatIsAdvisorOrMechanicOfAnOrder() {
		Fixture fixture = fixture("+15551000010", "VIN-V2-DELEMP");
		insertOrder(fixture, "WORK_ORDER", fixture.mechanic);

		assertThatThrownBy(() -> jdbc.update("DELETE FROM employee WHERE id = ?", fixture.advisor))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("DELETE FROM employee WHERE id = ?", fixture.mechanic))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void acceptsAServiceLineAndAPartLine() {
		Fixture fixture = fixture("+15551000011", "VIN-V2-LINES");
		long order = insertOrder(fixture, "IN_PROGRESS");
		long service = insertService("SVC-V2-OK");
		long part = insertPart("SKU-V2-OK");

		assertThatCode(() -> {
			insertLine(order, service, null, "2", "49.99");
			insertLine(order, null, part, "1.50", "12.35");
		}).doesNotThrowAnyException();

		Map<String, Object> row = jdbc.queryForMap(
				"SELECT quantity, unit_price, performed_by, performed_at FROM line_item WHERE part_id = ?", part);
		assertThat(row.get("quantity")).hasToString("1.50");
		assertThat(row.get("unit_price")).hasToString("12.35");
		assertThat(row.get("performed_by")).isNull();
		assertThat(row.get("performed_at")).isNotNull();
	}

	@Test
	void rejectsALineWithBothAServiceAndAPart() {
		Fixture fixture = fixture("+15551000012", "VIN-V2-BOTH");
		long order = insertOrder(fixture, "IN_PROGRESS");
		long service = insertService("SVC-V2-BOTH");
		long part = insertPart("SKU-V2-BOTH");

		assertThatThrownBy(() -> insertLine(order, service, part, "1", "10.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsALineWithNeitherAServiceNorAPart() {
		Fixture fixture = fixture("+15551000013", "VIN-V2-NEITHER");
		long order = insertOrder(fixture, "IN_PROGRESS");

		assertThatThrownBy(() -> insertLine(order, null, null, "1", "10.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "0.00", "-1" })
	void rejectsANonPositiveLineQuantity(String quantity) {
		Fixture fixture = fixture("+15551000014", "VIN-V2-QTY");
		long order = insertOrder(fixture, "IN_PROGRESS");
		long service = insertService("SVC-V2-QTY");

		assertThatThrownBy(() -> insertLine(order, service, null, quantity, "10.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsANegativeUnitPriceButAcceptsAFreeLine() {
		Fixture fixture = fixture("+15551000015", "VIN-V2-PRICE");
		long order = insertOrder(fixture, "IN_PROGRESS");
		long service = insertService("SVC-V2-PRICE");

		assertThatThrownBy(() -> insertLine(order, service, null, "1", "-0.01"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatCode(() -> insertLine(order, service, null, "1", "0.00")).doesNotThrowAnyException();
	}

	@Test
	void rejectsALineForAnUnknownOrderOrUnknownPerformer() {
		Fixture fixture = fixture("+15551000016", "VIN-V2-LINEREFS");
		long order = insertOrder(fixture, "IN_PROGRESS");
		long service = insertService("SVC-V2-REFS");

		assertThatThrownBy(() -> insertLine(987654L, service, null, "1", "10.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO line_item (work_order_id, service_id, quantity, unit_price, performed_by)
				VALUES (?, ?, 1, 10.00, 987654)""", order, service))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsDeletingAServiceOrPartThatALineReferences() {
		Fixture fixture = fixture("+15551000017", "VIN-V2-DELCAT");
		long order = insertOrder(fixture, "IN_PROGRESS");
		long service = insertService("SVC-V2-DELCAT");
		long part = insertPart("SKU-V2-DELCAT");
		insertLine(order, service, null, "1", "10.00");
		insertLine(order, null, part, "1", "10.00");

		assertThatThrownBy(() -> jdbc.update("DELETE FROM repair_service WHERE id = ?", service))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("DELETE FROM part WHERE id = ?", part))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void acceptsAPositivePaymentAndKeepsTwoDecimals() {
		Fixture fixture = fixture("+15551000018", "VIN-V2-PAY");
		long order = insertOrder(fixture, "READY");
		long account = insertAdminAccount(fixture.advisor, "pay-admin");

		insertPayment(order, "0.01", account);

		Map<String, Object> row = jdbc.queryForMap("SELECT amount, paid_at FROM payment WHERE work_order_id = ?", order);
		assertThat(row.get("amount")).hasToString("0.01");
		assertThat(row.get("paid_at")).isNotNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "0.00", "-0.01", "-50.00" })
	void rejectsANonPositivePayment(String amount) {
		Fixture fixture = fixture("+15551000019", "VIN-V2-PAYBAD");
		long order = insertOrder(fixture, "READY");
		long account = insertAdminAccount(fixture.advisor, "pay-bad-admin");

		assertThatThrownBy(() -> insertPayment(order, amount, account))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAPaymentForAnUnknownOrderOrWithoutARecordingAccount() {
		Fixture fixture = fixture("+15551000020", "VIN-V2-PAYREFS");
		long order = insertOrder(fixture, "READY");
		long account = insertAdminAccount(fixture.advisor, "pay-refs-admin");

		assertThatThrownBy(() -> insertPayment(987654L, "10.00", account))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> insertPayment(order, "10.00", 987654L))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO payment (work_order_id, amount, recorded_by) VALUES (?, 10.00, NULL)", order))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void storesAPhotoForAnOrderAndRejectsOneWithoutAnUploader() {
		Fixture fixture = fixture("+15551000021", "VIN-V2-PHOTO");
		long order = insertOrder(fixture, "IN_PROGRESS");
		long account = insertAdminAccount(fixture.advisor, "photo-admin");

		assertThatCode(() -> jdbc.update("""
				INSERT INTO work_order_photo (work_order_id, file_path, content_type, uploaded_by)
				VALUES (?, 'photos/abc.jpg', 'image/jpeg', ?)""", order, account)).doesNotThrowAnyException();
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO work_order_photo (work_order_id, file_path, content_type, uploaded_by)
				VALUES (?, 'photos/def.jpg', 'image/jpeg', 987654)""", order))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO work_order_photo (work_order_id, file_path, content_type, uploaded_by)
				VALUES (987654, 'photos/ghi.jpg', 'image/jpeg', ?)""", account))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void storesAnAuditEntryWithAnyOldAndNewValue() {
		jdbc.update("""
				INSERT INTO audit_log (actor_username, actor_account_id, entity_type, entity_id, action, old_value, new_value, reason)
				VALUES ('admin', 1, 'WORK_ORDER', 42, 'STATUS_CHANGE', 'READY', 'PAID', NULL)""");
		jdbc.update("""
				INSERT INTO audit_log (actor_username, entity_type, entity_id, action, old_value, new_value, reason)
				VALUES ('admin', 'PAYMENT', 7, 'PAYMENT_UPDATED', '100.00', '80.00', 'customer correction')""");

		Map<String, Object> row = jdbc.queryForMap(
				"SELECT occurred_at, old_value, new_value, reason, actor_account_id FROM audit_log WHERE entity_type = 'PAYMENT'");
		assertThat(row.get("occurred_at")).isNotNull();
		assertThat(row.get("old_value")).isEqualTo("100.00");
		assertThat(row.get("new_value")).isEqualTo("80.00");
		assertThat(row.get("reason")).isEqualTo("customer correction");
		assertThat(row.get("actor_account_id")).isNull();
	}

	@Test
	void rejectsAnAuditEntryWithoutActorTargetOrAction() {
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO audit_log (actor_username, entity_type, entity_id, action) VALUES (NULL, 'WORK_ORDER', 1, 'X')"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO audit_log (actor_username, entity_type, entity_id, action) VALUES ('a', NULL, 1, 'X')"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO audit_log (actor_username, entity_type, entity_id, action) VALUES ('a', 'WORK_ORDER', NULL, 'X')"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO audit_log (actor_username, entity_type, entity_id, action) VALUES ('a', 'WORK_ORDER', 1, NULL)"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	/** Names of the indexes of the table whose first column is the given column. */
	private List<String> indexesStartingWith(String table, String column) throws SQLException {
		return indexColumns(table).entrySet().stream()
				.filter(entry -> entry.getValue().get(0).equalsIgnoreCase(column))
				.map(Map.Entry::getKey)
				.toList();
	}

	/** Index name to its ordered columns, for every index of the table. */
	private Map<String, List<String>> indexColumns(String table) throws SQLException {
		Map<String, Map<Integer, String>> perIndex = new TreeMap<>();
		try (Connection connection = dataSource.getConnection();
				ResultSet rs = connection.getMetaData().getIndexInfo(null, null, table, false, false)) {
			while (rs.next()) {
				String indexName = rs.getString("INDEX_NAME");
				String columnName = rs.getString("COLUMN_NAME");
				if (indexName != null && columnName != null) {
					perIndex.computeIfAbsent(indexName.toLowerCase(), k -> new TreeMap<>())
							.put(rs.getInt("ORDINAL_POSITION"), columnName.toLowerCase());
				}
			}
		}
		Map<String, List<String>> result = new TreeMap<>();
		perIndex.forEach((name, columns) -> result.put(name, new ArrayList<>(columns.values())));
		return result;
	}

	private List<String> columnsOf(String table) throws SQLException {
		List<String> columns = new ArrayList<>();
		try (Connection connection = dataSource.getConnection();
				ResultSet rs = connection.getMetaData().getColumns(null, null, table, null)) {
			while (rs.next()) {
				columns.add(rs.getString("COLUMN_NAME").toLowerCase());
			}
		}
		return columns;
	}

	private record Fixture(long customer, long vehicle, long advisor, long mechanic) {
	}

	private Fixture fixture(String phone, String vin) {
		long customer = insertReturningId("INSERT INTO customer (full_name, phone) VALUES ('Test Customer', ?)", phone);
		long vehicle = insertReturningId("""
				INSERT INTO vehicle (customer_id, make, model, vin, license_plate)
				VALUES (?, 'Ford', 'Focus', ?, 'V2-PLATE')""", customer, vin);
		long advisor = insertReturningId(
				"INSERT INTO employee (full_name, role, hourly_rate) VALUES ('Advisor', 'ADMIN', 25.00)");
		long mechanic = insertReturningId(
				"INSERT INTO employee (full_name, role, hourly_rate) VALUES ('Mechanic', 'MECHANIC', 25.00)");
		return new Fixture(customer, vehicle, advisor, mechanic);
	}

	private long insertOrder(Fixture fixture, String status) {
		return insertReturningId("""
				INSERT INTO work_order (customer_id, vehicle_id, status, advisor_id)
				VALUES (?, ?, ?, ?)""", fixture.customer, fixture.vehicle, status, fixture.advisor);
	}

	private long insertOrder(Fixture fixture, String status, long mechanic) {
		return insertReturningId("""
				INSERT INTO work_order (customer_id, vehicle_id, status, advisor_id, mechanic_id)
				VALUES (?, ?, ?, ?, ?)""", fixture.customer, fixture.vehicle, status, fixture.advisor, mechanic);
	}

	private long insertService(String code) {
		return insertReturningId("""
				INSERT INTO repair_service (code, name, standard_hours, price)
				VALUES (?, 'Service', 1.00, 50.00)""", code);
	}

	private long insertPart(String sku) {
		return insertReturningId("""
				INSERT INTO part (sku, name, purchase_price, sale_price)
				VALUES (?, 'Part', 5.00, 9.00)""", sku);
	}

	private long insertAdminAccount(long employeeId, String username) {
		return insertReturningId("""
				INSERT INTO user_account (username, password_hash, role, employee_id)
				VALUES (?, 'hash', 'ADMIN', ?)""", username, employeeId);
	}

	private void insertLine(long orderId, Long serviceId, Long partId, String quantity, String unitPrice) {
		jdbc.update("""
				INSERT INTO line_item (work_order_id, service_id, part_id, quantity, unit_price)
				VALUES (?, ?, ?, CAST(? AS NUMERIC(10,2)), CAST(? AS NUMERIC(12,2)))""",
				orderId, serviceId, partId, quantity, unitPrice);
	}

	private void insertPayment(long orderId, String amount, long accountId) {
		jdbc.update("""
				INSERT INTO payment (work_order_id, amount, recorded_by)
				VALUES (?, CAST(? AS NUMERIC(12,2)), ?)""", orderId, amount, accountId);
	}

	private long insertReturningId(String sql, Object... args) {
		GeneratedKeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, new String[] { "id" });
			for (int i = 0; i < args.length; i++) {
				statement.setObject(i + 1, args[i]);
			}
			return statement;
		}, keys);
		return Objects.requireNonNull(keys.getKey(), "generated id").longValue();
	}

}
