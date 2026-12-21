package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.util.List;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.money.OrderTotalCalculator;
import com.epam.carrepair.domain.money.PricedLine;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.LineItem;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.service.dto.CustomerLineItemResponse;
import com.epam.carrepair.service.dto.CustomerWorkOrderDetailResponse;
import com.epam.carrepair.service.dto.CustomerWorkOrderResponse;
import com.epam.carrepair.service.dto.LineItemKind;
import com.epam.carrepair.service.dto.LineItemResponse;
import com.epam.carrepair.service.dto.StaffWorkOrderDetailResponse;
import com.epam.carrepair.service.dto.StaffWorkOrderResponse;
import com.epam.carrepair.service.dto.WorkOrderCustomerSummary;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.service.dto.WorkOrderEmployeeSummary;
import com.epam.carrepair.service.dto.WorkOrderResponse;
import com.epam.carrepair.service.dto.WorkOrderVehicleSummary;
import org.springframework.stereotype.Component;

/**
 * Builds the response variant for the caller's role: {@link #toResponse} the list item (no line items and no balance,
 * which would cost queries per row) and {@link #toDetail} the single-order detail with its line items. It reads lazy
 * associations, so it must run inside the transaction that loaded the order (open-in-view is off). The role switches
 * have no {@code default} branch: a new role does not compile until someone decides what it may see.
 */
@Component
public class WorkOrderMapper {

	public WorkOrderResponse toResponse(WorkOrder order, Role role) {
		return switch (role) {
			case ADMIN, MECHANIC -> toStaffResponse(order);
			case CUSTOMER -> toCustomerResponse(order);
		};
	}

	/**
	 * The order with its line items and balance. The caller loads the lines (their catalogue entry and performer
	 * fetched) and the outstanding balance, so the mapper stays free of repositories. A line shows a part by id, SKU,
	 * name and the snapshotted sale price only; there is no component for anything else.
	 */
	public WorkOrderDetailResponse toDetail(WorkOrder order, Role role, List<LineItem> lines, BigDecimal outstandingBalance) {
		return switch (role) {
			case ADMIN, MECHANIC -> new StaffWorkOrderDetailResponse(order.getId(), order.getStatus(), order.getComplaint(),
					order.getIntakeDate(), customerSummary(order.getCustomer()), vehicleSummary(order.getVehicle()),
					employeeSummary(order.getAdvisor()), employeeSummary(order.getMechanic()), order.getDiagnosticNotes(),
					lines.stream().map(WorkOrderMapper::staffLine).toList(), order.getTotal(), outstandingBalance,
					order.getStartedAt(), order.getReadyAt(), order.getCreatedAt());
			case CUSTOMER -> new CustomerWorkOrderDetailResponse(order.getId(), order.getStatus(), order.getComplaint(),
					order.getIntakeDate(), customerSummary(order.getCustomer()), vehicleSummary(order.getVehicle()),
					nameOf(order.getAdvisor()), nameOf(order.getMechanic()),
					lines.stream().map(WorkOrderMapper::customerLine).toList(), order.getTotal(), outstandingBalance,
					order.getStartedAt(), order.getReadyAt(), order.getCreatedAt());
		};
	}

	private StaffWorkOrderResponse toStaffResponse(WorkOrder order) {
		return new StaffWorkOrderResponse(order.getId(), order.getStatus(), order.getComplaint(), order.getIntakeDate(),
				customerSummary(order.getCustomer()), vehicleSummary(order.getVehicle()),
				employeeSummary(order.getAdvisor()), employeeSummary(order.getMechanic()), order.getDiagnosticNotes(),
				order.getTotal(), order.getStartedAt(), order.getReadyAt(), order.getCreatedAt());
	}

	private CustomerWorkOrderResponse toCustomerResponse(WorkOrder order) {
		return new CustomerWorkOrderResponse(order.getId(), order.getStatus(), order.getComplaint(),
				order.getIntakeDate(), customerSummary(order.getCustomer()), vehicleSummary(order.getVehicle()),
				nameOf(order.getAdvisor()), nameOf(order.getMechanic()), order.getTotal(), order.getStartedAt(),
				order.getReadyAt(), order.getCreatedAt());
	}

	private static LineItemResponse staffLine(LineItem line) {
		boolean service = line.isServiceLine();
		return new LineItemResponse(line.getId(), kindOf(line), service ? line.getService().getId() : null,
				service ? null : line.getPart().getId(), codeOf(line), descriptionOf(line), line.getQuantity(),
				line.getUnitPrice(), lineTotal(line), employeeSummary(line.getPerformedBy()), line.getPerformedAt());
	}

	private static CustomerLineItemResponse customerLine(LineItem line) {
		return new CustomerLineItemResponse(line.getId(), kindOf(line), codeOf(line), descriptionOf(line),
				line.getQuantity(), line.getUnitPrice(), lineTotal(line), nameOf(line.getPerformedBy()),
				line.getPerformedAt());
	}

	private static LineItemKind kindOf(LineItem line) {
		return line.isServiceLine() ? LineItemKind.SERVICE : LineItemKind.PART;
	}

	/** The service code or the part SKU. */
	private static String codeOf(LineItem line) {
		return line.isServiceLine() ? line.getService().getCode() : line.getPart().getSku();
	}

	private static String descriptionOf(LineItem line) {
		return line.isServiceLine() ? line.getService().getName() : line.getPart().getName();
	}

	private static BigDecimal lineTotal(LineItem line) {
		return OrderTotalCalculator.lineTotal(new PricedLine(line.getQuantity(), line.getUnitPrice()));
	}

	private static WorkOrderCustomerSummary customerSummary(Customer customer) {
		return new WorkOrderCustomerSummary(customer.getId(), customer.getFullName(), customer.isDeleted());
	}

	private static WorkOrderVehicleSummary vehicleSummary(Vehicle vehicle) {
		return new WorkOrderVehicleSummary(vehicle.getId(), vehicle.getMake(), vehicle.getModel(),
				vehicle.getModelYear(), vehicle.getVin(), vehicle.getLicensePlate(), vehicle.isDeleted());
	}

	private static WorkOrderEmployeeSummary employeeSummary(Employee employee) {
		return employee == null ? null : new WorkOrderEmployeeSummary(employee.getId(), employee.getFullName());
	}

	private static String nameOf(Employee employee) {
		return employee == null ? null : employee.getFullName();
	}

}
