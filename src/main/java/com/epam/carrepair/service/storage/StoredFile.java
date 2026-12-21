package com.epam.carrepair.service.storage;

/**
 * Outcome of storing a file.
 *
 * @param key         opaque storage key, safe to keep in a database row
 * @param contentType the content type derived from the bytes, one of the supported image types
 * @param size        number of bytes stored
 */
public record StoredFile(String key, String contentType, long size) {
}
