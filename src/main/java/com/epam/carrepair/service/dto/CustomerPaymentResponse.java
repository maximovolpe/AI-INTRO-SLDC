package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** A payment as the customer of the order sees it: what was paid and when. */
public record CustomerPaymentResponse(Long id, BigDecimal amount, Instant paidAt) implements PaymentResponse {
}
