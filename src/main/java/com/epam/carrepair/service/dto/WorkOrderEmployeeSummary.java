package com.epam.carrepair.service.dto;

/** An employee as shown on an order: identity and name, nothing about pay. */
public record WorkOrderEmployeeSummary(Long id, String fullName) {
}
