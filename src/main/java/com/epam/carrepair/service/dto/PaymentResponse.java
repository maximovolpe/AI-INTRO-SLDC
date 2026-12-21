package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A recorded payment. An ADMIN receives {@link StaffPaymentResponse}, which names the login that recorded it; the
 * customer of the order receives {@link CustomerPaymentResponse} without it, so no staff account name leaves the staff
 * audience.
 */
@Schema(description = "A recorded payment. ADMIN receives StaffPaymentResponse; CUSTOMER receives CustomerPaymentResponse, "
		+ "which does not name the recording login.", oneOf = {StaffPaymentResponse.class, CustomerPaymentResponse.class})
public sealed interface PaymentResponse permits StaffPaymentResponse, CustomerPaymentResponse {

	Long id();

	BigDecimal amount();

	Instant paidAt();

}
