package com.epam.carrepair.service.dto;

import java.time.Instant;

/**
 * Metadata of a photo attached to a work order, shown to staff only (customers never see work-order photos,
 * Assumption 15). The image itself is downloaded from {@code GET /api/work-orders/{id}/photos/{photoId}}.
 *
 * @param id          the photo id within the order
 * @param contentType the type recognised from the bytes when it was uploaded ({@code image/png}, {@code image/jpeg} or
 *                    {@code image/webp})
 * @param uploadedAt  server time of the upload
 * @param uploadedBy  username of the login that uploaded it
 */
public record WorkOrderPhotoResponse(Long id, String contentType, Instant uploadedAt, String uploadedBy) {
}
