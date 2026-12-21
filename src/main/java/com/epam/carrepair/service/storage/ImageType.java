package com.epam.carrepair.service.storage;

import java.util.Arrays;
import java.util.Optional;

/**
 * The image formats the storage accepts. A format is recognised from the first bytes of the content, never from a
 * client-supplied file name or content type, and the content type served back is fixed per format here, so an upload
 * can never be delivered as HTML, SVG or anything else a browser would execute.
 */
enum ImageType {

	PNG("png", "image/png"),
	JPEG("jpg", "image/jpeg"),
	WEBP("webp", "image/webp");

	/** Enough bytes to tell every supported format apart. */
	static final int HEADER_LENGTH = 12;

	private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
	private static final byte[] JPEG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
	private static final byte[] RIFF_TAG = {'R', 'I', 'F', 'F'};
	private static final byte[] WEBP_TAG = {'W', 'E', 'B', 'P'};

	private final String extension;
	private final String contentType;

	ImageType(String extension, String contentType) {
		this.extension = extension;
		this.contentType = contentType;
	}

	String extension() {
		return extension;
	}

	String contentType() {
		return contentType;
	}

	/** The format whose signature the header starts with, or empty when it is none of the supported formats. */
	static Optional<ImageType> detect(byte[] header, int length) {
		if (startsWith(header, length, 0, PNG_SIGNATURE)) {
			return Optional.of(PNG);
		}
		if (startsWith(header, length, 0, JPEG_SIGNATURE)) {
			return Optional.of(JPEG);
		}
		if (startsWith(header, length, 0, RIFF_TAG) && startsWith(header, length, 8, WEBP_TAG)) {
			return Optional.of(WEBP);
		}
		return Optional.empty();
	}

	static Optional<ImageType> ofExtension(String extension) {
		return Arrays.stream(values()).filter(type -> type.extension.equals(extension)).findFirst();
	}

	private static boolean startsWith(byte[] header, int length, int offset, byte[] signature) {
		if (length < offset + signature.length) {
			return false;
		}
		return Arrays.equals(header, offset, offset + signature.length, signature, 0, signature.length);
	}

}
