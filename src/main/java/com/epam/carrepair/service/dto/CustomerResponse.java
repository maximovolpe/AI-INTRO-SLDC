package com.epam.carrepair.service.dto;

import java.time.Instant;

/**
 * @param deleted   true for a soft-deleted customer, which {@code GET /api/customers/{id}} still returns
 * @param deletedAt when the customer was deleted, {@code null} otherwise
 * @param account   the customer's login, {@code null} when it has none
 */
public record CustomerResponse(Long id, String fullName, String phone, String email, boolean deleted,
		Instant deletedAt, Instant createdAt, CustomerAccountResponse account) {
}
