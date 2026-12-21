package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.util.List;

import com.epam.carrepair.domain.money.OrderTotalCalculator;
import com.epam.carrepair.entity.LineItem;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Builds the single-order detail (header, line items, outstanding balance) for the caller's role. Every endpoint that
 * returns one order goes through here, so the line items and the balance are always read from the database and never
 * from a client or a cached value. Runs inside the caller's transaction.
 */
@Component
@RequiredArgsConstructor
public class WorkOrderDetailAssembler {

	private final LineItemRepository lineItems;
	private final PaymentRepository payments;
	private final WorkOrderMapper mapper;
	private final CurrentActor actor;

	/** Loads the order's lines (one query, catalogue entry and performer fetched) and its payment sum (one query). */
	public WorkOrderDetailResponse assemble(WorkOrder order) {
		return assemble(order, lineItems.findByWorkOrderIdOrderByIdAsc(order.getId()));
	}

	/** For a caller that has just loaded the lines itself, for example to recompute the total. */
	public WorkOrderDetailResponse assemble(WorkOrder order, List<LineItem> lines) {
		BigDecimal paid = payments.sumAmountByWorkOrderId(order.getId());
		BigDecimal outstanding = OrderTotalCalculator.outstanding(order.getTotal(), List.of(paid));
		return mapper.toDetail(order, actor.role(), lines, outstanding);
	}

}
