package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** A payment as an administrator sees it; {@code recordedBy} is the username of the login that recorded it. */
public record StaffPaymentResponse(Long id, BigDecimal amount, Instant paidAt, String recordedBy) implements PaymentResponse {
}
