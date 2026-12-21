package com.epam.carrepair.service.storage;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoragePropertiesTest {

	@TempDir
	Path dir;

	@Test
	void bindsTheRootAndTheSizeLimitFromConfiguration() {
		StorageProperties properties = bind(Map.of("app.storage.root", dir.toString(), "app.storage.max-file-size", "2MB"));

		assertThat(properties.rootPath()).isEqualTo(dir.toAbsolutePath().normalize());
		assertThat(properties.maxFileSize()).isEqualTo(DataSize.ofMegabytes(2));
	}

	@Test
	void defaultsTheSizeLimitToFiveMegabytes() {
		assertThat(bind(Map.of("app.storage.root", dir.toString())).maxFileSize()).isEqualTo(DataSize.ofMegabytes(5));
	}

	@Test
	void makesTheRootAbsoluteAndNormalised() {
		StorageProperties properties = new StorageProperties(dir.resolve("a").resolve("..").resolve("b").toString(),
				DataSize.ofMegabytes(1));

		assertThat(properties.rootPath()).isAbsolute().isEqualTo(dir.resolve("b"));
	}

	@Test
	void failsTheStartWhenTheRootIsMissing() {
		assertThatThrownBy(() -> bind(Map.of())).isInstanceOf(BindException.class);
	}

	@Test
	void failsTheStartWhenTheRootIsBlank() {
		assertThatThrownBy(() -> bind(Map.of("app.storage.root", "  "))).isInstanceOf(BindException.class)
				.hasRootCauseMessage("app.storage.root must be set (environment variable STORAGE_ROOT)");
	}

	@Test
	void rejectsANonPositiveSizeLimit() {
		assertThatThrownBy(() -> new StorageProperties(dir.toString(), DataSize.ofBytes(0)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new StorageProperties(dir.toString(), null)).isInstanceOf(IllegalArgumentException.class);
	}

	private static StorageProperties bind(Map<String, String> source) {
		return new Binder(new MapConfigurationPropertySource(source)).bindOrCreate("app.storage", StorageProperties.class);
	}

}
