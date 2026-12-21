package com.epam.carrepair.support;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;

/**
 * Small image files for upload tests. PNG and JPEG are real, decodable images; the WebP is only a RIFF container
 * header with filler, which is all the storage looks at.
 */
public final class ImageFixtures {

	private ImageFixtures() {
	}

	public static byte[] png() {
		return encode("png", 7);
	}

	public static byte[] jpeg() {
		return encode("jpg", 3);
	}

	public static byte[] webp() {
		byte[] filler = "VP8 fake-but-recognisable-webp-body".getBytes(StandardCharsets.US_ASCII);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
		int riffSize = 4 + filler.length;
		out.write(riffSize & 0xFF);
		out.write((riffSize >> 8) & 0xFF);
		out.write((riffSize >> 16) & 0xFF);
		out.write((riffSize >> 24) & 0xFF);
		out.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
		out.writeBytes(filler);
		return out.toByteArray();
	}

	/** A valid PNG signature followed by filler up to the requested total size (at least the 8-byte signature). */
	public static byte[] pngOfSize(int size) {
		byte[] bytes = new byte[size];
		byte[] signature = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
		System.arraycopy(signature, 0, bytes, 0, Math.min(signature.length, size));
		for (int i = signature.length; i < size; i++) {
			bytes[i] = (byte) (i % 251);
		}
		return bytes;
	}

	private static byte[] encode(String format, int seed) {
		BufferedImage image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
		for (int x = 0; x < 4; x++) {
			for (int y = 0; y < 4; y++) {
				image.setRGB(x, y, (seed * 31 + x * 17 + y * 5) & 0xFFFFFF);
			}
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			if (!ImageIO.write(image, format, out)) {
				throw new IllegalStateException("No writer for " + format);
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		return out.toByteArray();
	}

}
