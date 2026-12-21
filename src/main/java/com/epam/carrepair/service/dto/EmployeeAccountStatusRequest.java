package com.epam.carrepair.service.dto;

import jakarta.validation.constraints.NotNull;

public record EmployeeAccountStatusRequest(@NotNull Boolean enabled) {
}
