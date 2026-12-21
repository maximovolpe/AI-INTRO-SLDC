package com.epam.carrepair.support;

import java.math.BigDecimal;
import java.time.Instant;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.LineItem;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.Payment;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.entity.WorkOrderPhoto;

/**
 * Builders for the entities used by integration tests. Defaults are deterministic and valid; tests that need
 * several rows override the unique fields (VIN) explicitly. Builders return unsaved entities.
 */
public final class TestData {

	/** The instant every default timestamp is built from, so assertions never depend on the wall clock. */
	public static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

	/** Not a real credential: a string shaped like a bcrypt hash for rows that only need a non-empty value. */
	public static final String PASSWORD_HASH = "{bcrypt}$2a$10$testonlyplaceholderhashvalue000000000000000000000";

	private TestData() {
	}

	public static CustomerBuilder customer() {
		return new CustomerBuilder();
	}

	public static VehicleBuilder vehicle(Customer owner) {
		return new VehicleBuilder(owner);
	}

	public static RepairServiceBuilder repairService() {
		return new RepairServiceBuilder();
	}

	public static PartBuilder part() {
		return new PartBuilder();
	}

	public static EmployeeBuilder employee() {
		return new EmployeeBuilder();
	}

	/** An enabled login for the employee, with a placeholder hash that is not a real credential. */
	public static UserAccount accountFor(Employee employee, String username) {
		return UserAccount.forEmployee(username, PASSWORD_HASH, employee);
	}

	/** An enabled CUSTOMER login for the customer id, with a placeholder hash that is not a real credential. */
	public static UserAccount accountForCustomer(Long customerId, String username) {
		return UserAccount.forCustomer(username, PASSWORD_HASH, customerId);
	}

	/** An appointment created at {@link #NOW} with a complaint, a total of 0.00 and no mechanic. */
	public static WorkOrder workOrder(Customer customer, Vehicle vehicle, Employee advisor) {
		WorkOrder order = new WorkOrder(customer, vehicle, advisor, NOW);
		order.setComplaint("Strange noise when braking");
		return order;
	}

	/** A service line for the order, performed at {@link #NOW} with no performer. */
	public static LineItem serviceLine(WorkOrder order, RepairService service, String quantity, String unitPrice) {
		return LineItem.forService(order, service, new BigDecimal(quantity), new BigDecimal(unitPrice), null, NOW);
	}

	/** A part line for the order, performed at {@link #NOW} with no performer. */
	public static LineItem partLine(WorkOrder order, Part part, String quantity, String unitPrice) {
		return LineItem.forPart(order, part, new BigDecimal(quantity), new BigDecimal(unitPrice), null, NOW);
	}

	/** A payment recorded at {@link #NOW}. */
	public static Payment payment(WorkOrder order, String amount, UserAccount recordedBy) {
		return new Payment(order, new BigDecimal(amount), NOW, recordedBy);
	}

	public static WorkOrderPhoto photo(WorkOrder order, String filePath, UserAccount uploadedBy) {
		return new WorkOrderPhoto(order, filePath, "image/jpeg", uploadedBy, NOW);
	}

	public static final class RepairServiceBuilder {

		private String code = "OIL-CHANGE";

		private String name = "Oil change";

		private BigDecimal standardHours = new BigDecimal("0.50");

		private BigDecimal price = new BigDecimal("49.90");

		private boolean active = true;

		private RepairServiceBuilder() {
		}

		public RepairServiceBuilder code(String code) {
			this.code = code;
			return this;
		}

		public RepairServiceBuilder name(String name) {
			this.name = name;
			return this;
		}

		public RepairServiceBuilder standardHours(String standardHours) {
			this.standardHours = new BigDecimal(standardHours);
			return this;
		}

		public RepairServiceBuilder price(String price) {
			this.price = new BigDecimal(price);
			return this;
		}

		public RepairServiceBuilder active(boolean active) {
			this.active = active;
			return this;
		}

		public RepairService build() {
			RepairService service = new RepairService(code, name, standardHours, price);
			service.setActive(active);
			return service;
		}

	}

	public static final class PartBuilder {

		private String sku = "FLT-0001";

		private String name = "Oil filter";

		private BigDecimal purchasePrice = new BigDecimal("6.40");

		private BigDecimal salePrice = new BigDecimal("12.99");

		private boolean active = true;

		private PartBuilder() {
		}

		public PartBuilder sku(String sku) {
			this.sku = sku;
			return this;
		}

		public PartBuilder name(String name) {
			this.name = name;
			return this;
		}

		public PartBuilder purchasePrice(String purchasePrice) {
			this.purchasePrice = new BigDecimal(purchasePrice);
			return this;
		}

		public PartBuilder salePrice(String salePrice) {
			this.salePrice = new BigDecimal(salePrice);
			return this;
		}

		public PartBuilder active(boolean active) {
			this.active = active;
			return this;
		}

		public Part build() {
			Part part = new Part(sku, name, purchasePrice, salePrice);
			part.setActive(active);
			return part;
		}

	}

	public static final class EmployeeBuilder {

		private String fullName = "Mario Mechanic";

		private Role role = Role.MECHANIC;

		private BigDecimal hourlyRate = new BigDecimal("32.50");

		private String specialization = "Engines";

		private boolean active = true;

		private EmployeeBuilder() {
		}

		public EmployeeBuilder fullName(String fullName) {
			this.fullName = fullName;
			return this;
		}

		public EmployeeBuilder role(Role role) {
			this.role = role;
			return this;
		}

		public EmployeeBuilder hourlyRate(String hourlyRate) {
			this.hourlyRate = new BigDecimal(hourlyRate);
			return this;
		}

		public EmployeeBuilder specialization(String specialization) {
			this.specialization = specialization;
			return this;
		}

		public EmployeeBuilder active(boolean active) {
			this.active = active;
			return this;
		}

		public Employee build() {
			Employee employee = new Employee(fullName, role, hourlyRate);
			employee.setSpecialization(specialization);
			employee.setActive(active);
			return employee;
		}

	}

	public static final class CustomerBuilder {

		private String fullName = "Alice Example";

		private String phone = "+34600111222";

		private String email = "alice@example.com";

		private Instant createdAt = NOW;

		private CustomerBuilder() {
		}

		public CustomerBuilder fullName(String fullName) {
			this.fullName = fullName;
			return this;
		}

		public CustomerBuilder phone(String phone) {
			this.phone = phone;
			return this;
		}

		public CustomerBuilder email(String email) {
			this.email = email;
			return this;
		}

		public CustomerBuilder createdAt(Instant createdAt) {
			this.createdAt = createdAt;
			return this;
		}

		public Customer build() {
			return new Customer(fullName, phone, email, createdAt);
		}

	}

	public static final class VehicleBuilder {

		private Customer owner;

		private String make = "Toyota";

		private String model = "Corolla";

		private Integer modelYear = 2018;

		private String vin = "JTDKN3DU0A0000001";

		private String licensePlate = "ABC-1234";

		private int mileage = 85_000;

		private String color = "Blue";

		private String photoPath;

		private VehicleBuilder(Customer owner) {
			this.owner = owner;
		}

		public VehicleBuilder owner(Customer owner) {
			this.owner = owner;
			return this;
		}

		public VehicleBuilder make(String make) {
			this.make = make;
			return this;
		}

		public VehicleBuilder model(String model) {
			this.model = model;
			return this;
		}

		public VehicleBuilder modelYear(Integer modelYear) {
			this.modelYear = modelYear;
			return this;
		}

		public VehicleBuilder vin(String vin) {
			this.vin = vin;
			return this;
		}

		public VehicleBuilder licensePlate(String licensePlate) {
			this.licensePlate = licensePlate;
			return this;
		}

		public VehicleBuilder mileage(int mileage) {
			this.mileage = mileage;
			return this;
		}

		public VehicleBuilder color(String color) {
			this.color = color;
			return this;
		}

		public VehicleBuilder photoPath(String photoPath) {
			this.photoPath = photoPath;
			return this;
		}

		public Vehicle build() {
			Vehicle vehicle = new Vehicle(owner, make, model, vin, licensePlate);
			vehicle.setModelYear(modelYear);
			vehicle.setMileage(mileage);
			vehicle.setColor(color);
			vehicle.setPhotoPath(photoPath);
			return vehicle;
		}

	}

}
