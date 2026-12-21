package com.epam.carrepair.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The answer to recording, changing or removing a payment: the payment concerned (the removed one for a delete) and
 * the order with its new outstanding balance, so the client needs no second request.
 *
 * @param payment the payment that was recorded, changed or removed
 * @param order   the order after the change, with {@code outstandingBalance} = total - sum of its payments
 */
public record PaymentChangeResponse(
		StaffPaymentResponse payment,
		@Schema(description = "The order after the change") WorkOrderDetailResponse order) {
}
