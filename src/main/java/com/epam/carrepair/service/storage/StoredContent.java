package com.epam.carrepair.service.storage;

/**
 * A stored file read back. The size is bounded by the configured maximum, so holding the bytes is safe.
 *
 * @param contentType the content type fixed when the file was stored, never taken from a client
 * @param bytes       the file content; callers must not modify it
 */
public record StoredContent(String contentType, byte[] bytes) {
}
