package com.epam.carrepair.persistence;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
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
 * Runs the real Flyway migration on the test database and asserts the objects and constraints it creates.
 * Every test is rolled back, so tests stay independent of each other.
 */
@SpringBootTest
@Transactional
class MigrationV1IT {

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@ParameterizedTest
	@ValueSource(strings = { "user_account", "employee", "customer", "vehicle", "repair_service", "part" })
	void createsTheCoreTable(String table) throws SQLException {
		try (Connection connection = dataSource.getConnection();
				ResultSet tables = connection.getMetaData().getTables(null, null, table, new String[] { "TABLE" })) {
			assertThat(tables.next()).as("table %s exists", table).isTrue();
		}
	}

	@Test
	void recordsVersionOneAsSuccessfullyApplied() {
		Integer applied = jdbc.queryForObject(
				"SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = TRUE", Integer.class);

		assertThat(applied).isEqualTo(1);
	}

	@Test
	void indexesTheVinAsUnique() throws SQLException {
		Map<String, Boolean> vinIndexes = indexesOn("vehicle", "vin");

		assertThat(vinIndexes).isNotEmpty();
		assertThat(vinIndexes.values()).allMatch(unique -> unique);
	}

	@Test
	void indexesTheLicensePlate() throws SQLException {
		assertThat(indexesOn("vehicle", "license_plate")).containsKey("idx_vehicle_license_plate");
	}

	@Test
	void indexesTheCustomerPhone() throws SQLException {
		assertThat(indexesOn("customer", "phone")).containsKey("idx_customer_phone");
	}

	@Test
	void indexesTheCustomerFullNameAndTheVehicleOwner() throws SQLException {
		assertThat(indexesOn("customer", "full_name")).containsKey("idx_customer_full_name");
		assertThat(indexesOn("vehicle", "customer_id")).containsKey("idx_vehicle_customer_id");
	}

	@Test
	void rejectsDuplicateVinEvenForASoftDeletedVehicle() {
		long owner = insertCustomer("+15550000001");
		insertVehicle(owner, "VIN-DUP-0001", "AB-100");
		jdbc.update("UPDATE vehicle SET deleted = TRUE, deleted_at = CURRENT_TIMESTAMP WHERE vin = 'VIN-DUP-0001'");

		assertThatThrownBy(() -> insertVehicle(owner, "VIN-DUP-0001", "AB-101"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void allowsTwoVehiclesWithTheSameLicensePlate() {
		long owner = insertCustomer("+15550000002");
		insertVehicle(owner, "VIN-PLATE-001", "SAME-1");

		assertThatCode(() -> insertVehicle(owner, "VIN-PLATE-002", "SAME-1")).doesNotThrowAnyException();
	}

	@Test
	void rejectsNegativeMileage() {
		long owner = insertCustomer("+15550000003");

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO vehicle (customer_id, make, model, vin, license_plate, mileage)
				VALUES (?, 'Ford', 'Focus', 'VIN-MILEAGE-1', 'MI-1', -1)""", owner))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAVehicleWithoutAnExistingOwner() {
		assertThatThrownBy(() -> insertVehicle(987_654L, "VIN-NOOWNER-1", "NO-1"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsDuplicateServiceCode() {
		insertService("SVC-DUP", "10.00", "1.00");

		assertThatThrownBy(() -> insertService("SVC-DUP", "20.00", "2.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsNegativeServicePrice() {
		assertThatThrownBy(() -> insertService("SVC-NEG", "-0.01", "1.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1.00" })
	void rejectsNonPositiveStandardHours(String hours) {
		assertThatThrownBy(() -> insertService("SVC-HOURS", "10.00", hours))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void acceptsAFreeServiceWithPositiveStandardHours() {
		assertThatCode(() -> insertService("SVC-FREE", "0.00", "0.25")).doesNotThrowAnyException();
	}

	@Test
	void rejectsDuplicateSku() {
		insertPart("SKU-DUP", "5.00", "9.00");

		assertThatThrownBy(() -> insertPart("SKU-DUP", "6.00", "10.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsNegativePartPrices() {
		assertThatThrownBy(() -> insertPart("SKU-NEG-BUY", "-1.00", "9.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> insertPart("SKU-NEG-SELL", "5.00", "-9.00"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void storesMoneyWithTwoDecimals() {
		insertPart("SKU-SCALE", "5.5", "9.999");

		Map<String, Object> row = jdbc.queryForMap("SELECT purchase_price, sale_price FROM part WHERE sku = 'SKU-SCALE'");

		assertThat(row.get("purchase_price")).hasToString("5.50");
		assertThat(row.get("sale_price")).hasToString("10.00");
	}

	@Test
	void rejectsDuplicateUsername() {
		long first = insertEmployee("ADMIN");
		long second = insertEmployee("MECHANIC");
		insertEmployeeAccount("dup-user", "ADMIN", first);

		assertThatThrownBy(() -> insertEmployeeAccount("dup-user", "MECHANIC", second))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsASecondAccountForTheSameEmployee() {
		long employee = insertEmployee("MECHANIC");
		insertEmployeeAccount("mech-one", "MECHANIC", employee);

		assertThatThrownBy(() -> insertEmployeeAccount("mech-two", "MECHANIC", employee))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsASecondAccountForTheSameCustomer() {
		long customer = insertCustomer("+15550000004");
		insertCustomerAccount("cust-one", customer);

		assertThatThrownBy(() -> insertCustomerAccount("cust-two", customer))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void acceptsOneAccountPerRoleLinkedToTheMatchingRecord() {
		long admin = insertEmployee("ADMIN");
		long mechanic = insertEmployee("MECHANIC");
		long customer = insertCustomer("+15550000005");

		assertThatCode(() -> {
			insertEmployeeAccount("ok-admin", "ADMIN", admin);
			insertEmployeeAccount("ok-mechanic", "MECHANIC", mechanic);
			insertCustomerAccount("ok-customer", customer);
		}).doesNotThrowAnyException();
	}

	@Test
	void rejectsAnAccountWithAnUnknownRole() {
		long employee = insertEmployee("ADMIN");

		assertThatThrownBy(() -> insertEmployeeAccount("bad-role", "SUPERUSER", employee))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAnAccountWithoutAnyLink() {
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO user_account (username, password_hash, role) VALUES ('no-link', 'hash', 'ADMIN')"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAnAccountLinkedToBothAnEmployeeAndACustomer() {
		long employee = insertEmployee("ADMIN");
		long customer = insertCustomer("+15550000006");

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO user_account (username, password_hash, role, employee_id, customer_id)
				VALUES ('both-links', 'hash', 'ADMIN', ?, ?)""", employee, customer))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsACustomerAccountLinkedToAnEmployee() {
		long employee = insertEmployee("ADMIN");

		assertThatThrownBy(() -> insertEmployeeAccount("cust-as-emp", "CUSTOMER", employee))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAStaffAccountLinkedToACustomer() {
		long customer = insertCustomer("+15550000007");

		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO user_account (username, password_hash, role, customer_id)
				VALUES ('staff-as-cust', 'hash', 'MECHANIC', ?)""", customer))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAnEmployeeWithACustomerRole() {
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO employee (full_name, role, hourly_rate) VALUES ('Eve', 'CUSTOMER', 10.00)"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsANegativeHourlyRate() {
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO employee (full_name, role, hourly_rate) VALUES ('Eve', 'MECHANIC', -1.00)"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void appliesDefaultsToSoftDeleteVersionAndActiveFlags() {
		long customer = insertCustomer("+15550000008");
		long vehicle = insertVehicle(customer, "VIN-DEFAULT-1", "DF-1");
		long employee = insertEmployee("MECHANIC");

		Map<String, Object> customerRow = jdbc.queryForMap(
				"SELECT deleted, deleted_at, created_at, version FROM customer WHERE id = ?", customer);
		Map<String, Object> vehicleRow = jdbc.queryForMap(
				"SELECT deleted, deleted_at, version, mileage FROM vehicle WHERE id = ?", vehicle);
		Boolean employeeActive = jdbc.queryForObject("SELECT active FROM employee WHERE id = ?", Boolean.class, employee);

		assertThat(customerRow.get("deleted")).isEqualTo(false);
		assertThat(customerRow.get("deleted_at")).isNull();
		assertThat(customerRow.get("created_at")).isNotNull();
		assertThat(((Number) customerRow.get("version")).longValue()).isZero();
		assertThat(vehicleRow.get("deleted")).isEqualTo(false);
		assertThat(vehicleRow.get("deleted_at")).isNull();
		assertThat(((Number) vehicleRow.get("version")).longValue()).isZero();
		assertThat(((Number) vehicleRow.get("mileage")).intValue()).isZero();
		assertThat(employeeActive).isTrue();
	}

	@Test
	void declaresTheColumnsThatLaterIncrementsMap() throws SQLException {
		assertThat(columnsOf("user_account")).containsExactlyInAnyOrder("id", "username", "password_hash", "role",
				"employee_id", "customer_id", "enabled");
		assertThat(columnsOf("employee")).containsExactlyInAnyOrder("id", "full_name", "role", "hourly_rate",
				"specialization", "active");
		assertThat(columnsOf("customer")).containsExactlyInAnyOrder("id", "full_name", "phone", "email", "deleted",
				"deleted_at", "created_at", "version");
		assertThat(columnsOf("vehicle")).containsExactlyInAnyOrder("id", "customer_id", "make", "model", "model_year",
				"vin", "license_plate", "mileage", "color", "photo_path", "deleted", "deleted_at", "version");
		assertThat(columnsOf("repair_service")).containsExactlyInAnyOrder("id", "code", "name", "standard_hours",
				"price", "active");
		assertThat(columnsOf("part")).containsExactlyInAnyOrder("id", "sku", "name", "purchase_price", "sale_price",
				"active");
	}

	/** Index name to uniqueness, for every index of the table whose first column is the given column. */
	private Map<String, Boolean> indexesOn(String table, String column) throws SQLException {
		Map<String, Boolean> indexes = new TreeMap<>();
		try (Connection connection = dataSource.getConnection()) {
			DatabaseMetaData metaData = connection.getMetaData();
			try (ResultSet rs = metaData.getIndexInfo(null, null, table, false, false)) {
				while (rs.next()) {
					String indexName = rs.getString("INDEX_NAME");
					String columnName = rs.getString("COLUMN_NAME");
					if (indexName != null && column.equalsIgnoreCase(columnName) && rs.getInt("ORDINAL_POSITION") == 1) {
						indexes.put(indexName.toLowerCase(), !rs.getBoolean("NON_UNIQUE"));
					}
				}
			}
		}
		return indexes;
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

	private long insertCustomer(String phone) {
		return insertReturningId("INSERT INTO customer (full_name, phone) VALUES ('Test Customer', ?)", phone);
	}

	private long insertVehicle(long customerId, String vin, String plate) {
		return insertReturningId("""
				INSERT INTO vehicle (customer_id, make, model, vin, license_plate)
				VALUES (?, 'Ford', 'Focus', ?, ?)""", customerId, vin, plate);
	}

	private long insertEmployee(String role) {
		return insertReturningId(
				"INSERT INTO employee (full_name, role, hourly_rate) VALUES ('Test Employee', ?, 25.00)", role);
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

	private void insertEmployeeAccount(String username, String role, long employeeId) {
		jdbc.update("""
				INSERT INTO user_account (username, password_hash, role, employee_id)
				VALUES (?, 'hash', ?, ?)""", username, role, employeeId);
	}

	private void insertCustomerAccount(String username, long customerId) {
		jdbc.update("""
				INSERT INTO user_account (username, password_hash, role, customer_id)
				VALUES (?, 'hash', 'CUSTOMER', ?)""", username, customerId);
	}

	private void insertService(String code, String price, String standardHours) {
		jdbc.update("""
				INSERT INTO repair_service (code, name, standard_hours, price)
				VALUES (?, 'Service', CAST(? AS NUMERIC(6,2)), CAST(? AS NUMERIC(12,2)))""", code, standardHours, price);
	}

	private void insertPart(String sku, String purchasePrice, String salePrice) {
		jdbc.update("""
				INSERT INTO part (sku, name, purchase_price, sale_price)
				VALUES (?, 'Part', CAST(? AS NUMERIC(12,2)), CAST(? AS NUMERIC(12,2)))""", sku, purchasePrice, salePrice);
	}

}
