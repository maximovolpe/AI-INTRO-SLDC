package com.epam.carrepair.service.storage;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Settings of the local file storage under {@code app.storage}. The root directory comes from the environment
 * ({@code STORAGE_ROOT}) and has no default outside the {@code dev} and {@code test} profiles, so an unconfigured
 * deployment fails at startup instead of writing uploads to an arbitrary working directory.
 *
 * @param root        directory that holds every stored file; made absolute and normalised, created on first use
 * @param maxFileSize largest accepted file; the multipart limit of the web layer is a coarser first line of defence
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(String root, @DefaultValue("5MB") DataSize maxFileSize) {

	public StorageProperties {
		if (root == null || root.isBlank()) {
			throw new IllegalArgumentException("app.storage.root must be set (environment variable STORAGE_ROOT)");
		}
		try {
			root = Path.of(root.strip()).toAbsolutePath().normalize().toString();
		}
		catch (InvalidPathException ex) {
			throw new IllegalArgumentException("app.storage.root is not a valid path", ex);
		}
		if (maxFileSize == null || maxFileSize.toBytes() <= 0) {
			throw new IllegalArgumentException("app.storage.max-file-size must be positive");
		}
	}

	public Path rootPath() {
		return Path.of(root);
	}

}
