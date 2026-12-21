package com.epam.carrepair.service.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import com.epam.carrepair.support.ImageFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileStorageTest {

	private static final long LIMIT = 1024;
	private static final String KEY_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(png|jpg|webp)";

	@TempDir
	Path workDir;

	private Path root;
	private LocalFileStorage storage;

	@BeforeEach
	void createStorageUnderAnotherDirectoryThanTheTempRoot() {
		// The root is a child of the temp dir, so "outside the root" can be asserted inside the temp dir.
		root = workDir.resolve("uploads");
		storage = new LocalFileStorage(new StorageProperties(root.toString(), DataSize.ofBytes(LIMIT)));
	}

	// store and read

	@Test
	void storesAPngAndReadsBackTheSameBytesWithItsContentType() {
		byte[] png = ImageFixtures.png();

		StoredFile stored = storage.store(new ByteArrayInputStream(png));

		assertThat(stored.contentType()).isEqualTo("image/png");
		assertThat(stored.size()).isEqualTo(png.length);
		assertThat(stored.key()).matches(KEY_PATTERN).endsWith(".png");
		StoredContent content = storage.read(stored.key()).orElseThrow();
		assertThat(content.bytes()).isEqualTo(png);
		assertThat(content.contentType()).isEqualTo("image/png");
	}

	@Test
	void recognisesJpegAndWebpFromTheirBytes() {
		StoredFile jpeg = storage.store(new ByteArrayInputStream(ImageFixtures.jpeg()));
		StoredFile webp = storage.store(new ByteArrayInputStream(ImageFixtures.webp()));

		assertThat(jpeg.contentType()).isEqualTo("image/jpeg");
		assertThat(jpeg.key()).matches(KEY_PATTERN).endsWith(".jpg");
		assertThat(webp.contentType()).isEqualTo("image/webp");
		assertThat(webp.key()).matches(KEY_PATTERN).endsWith(".webp");
		assertThat(storage.read(jpeg.key()).orElseThrow().contentType()).isEqualTo("image/jpeg");
		assertThat(storage.read(webp.key()).orElseThrow().bytes()).isEqualTo(ImageFixtures.webp());
	}

	@Test
	void givesEveryStoredFileItsOwnRandomKeyAndKeepsExactlyOneFilePerStore() throws IOException {
		StoredFile first = storage.store(new ByteArrayInputStream(ImageFixtures.png()));
		StoredFile second = storage.store(new ByteArrayInputStream(ImageFixtures.png()));

		assertThat(first.key()).isNotEqualTo(second.key());
		assertThat(filesIn(root)).containsExactlyInAnyOrder(first.key(), second.key());
	}

	@Test
	void doesNotCreateTheRootBeforeTheFirstStore() {
		assertThat(root).doesNotExist();
		assertThat(storage.read(UUID.randomUUID() + ".png")).isEmpty();
		assertThat(root).doesNotExist();

		storage.store(new ByteArrayInputStream(ImageFixtures.png()));

		assertThat(root).isDirectory();
	}

	@Test
	void doesNotCloseTheStreamItIsGiven() {
		boolean[] closed = {false};
		InputStream stream = new ByteArrayInputStream(ImageFixtures.png()) {
			@Override
			public void close() throws IOException {
				closed[0] = true;
				super.close();
			}
		};

		storage.store(stream);

		assertThat(closed[0]).isFalse();
	}

	// content validation

	@Test
	void rejectsTextThatIsOnlyNamedLikeAnImage() throws IOException {
		// The storage never sees a name: this is the content of a "photo.jpg" that holds plain text.
		InputStream text = new ByteArrayInputStream("this is not a jpeg at all".getBytes(StandardCharsets.UTF_8));

		assertThatThrownBy(() -> storage.store(text))
				.isInstanceOf(InvalidFileException.class)
				.hasMessageContaining("not a supported image");

		assertThat(filesIn(root)).isEmpty();
	}

	@ParameterizedTest(name = "{0} content is rejected")
	@MethodSource("contentThatIsNotASupportedImage")
	void rejectsContentThatCouldBeServedAsSomethingElse(String description, byte[] content) throws IOException {
		assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(content)))
				.isInstanceOf(InvalidFileException.class);

		assertThat(filesIn(root)).isEmpty();
	}

	static Stream<Arguments> contentThatIsNotASupportedImage() {
		byte[] truncatedPng = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A};
		byte[] riffButNotWebp = "RIFF\u0000\u0000\u0000\u0000WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1);
		return Stream.of(
				Arguments.of("HTML", "<html><script>alert(1)</script></html>"
						.getBytes(StandardCharsets.UTF_8)),
				Arguments.of("SVG",
						"<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>".getBytes(StandardCharsets.UTF_8)),
				Arguments.of("GIF", "GIF89a......".getBytes(StandardCharsets.US_ASCII)),
				Arguments.of("PDF", "%PDF-1.7 ....".getBytes(StandardCharsets.US_ASCII)),
				Arguments.of("truncated PNG signature", truncatedPng),
				Arguments.of("RIFF that is not WebP", riffButNotWebp),
				Arguments.of("a PNG signature that is not at the start",
						concat(new byte[] {' '}, ImageFixtures.png())));
	}

	@Test
	void rejectsAnEmptyFile() throws IOException {
		assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(new byte[0])))
				.isInstanceOf(InvalidFileException.class)
				.hasMessageContaining("empty");

		assertThat(filesIn(root)).isEmpty();
	}

	// size

	@Test
	void acceptsAFileOfExactlyTheLimit() {
		byte[] atLimit = ImageFixtures.pngOfSize((int) LIMIT);

		StoredFile stored = storage.store(new ByteArrayInputStream(atLimit));

		assertThat(stored.size()).isEqualTo(LIMIT);
		assertThat(storage.read(stored.key()).orElseThrow().bytes()).isEqualTo(atLimit);
	}

	@Test
	void rejectsAFileOneByteOverTheLimitAndLeavesNothingBehind() throws IOException {
		byte[] overLimit = ImageFixtures.pngOfSize((int) LIMIT + 1);

		assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(overLimit)))
				.isInstanceOf(FileTooLargeException.class);

		assertThat(filesIn(root)).as("no stored file and no partial upload").isEmpty();
	}

	@Test
	void stopsReadingAnEndlessStreamAtTheLimit() throws IOException {
		byte[] signature = ImageFixtures.pngOfSize(8);
		InputStream endless = new InputStream() {
			private int served;

			@Override
			public int read() {
				return served < signature.length ? signature[served++] & 0xFF : 'x';
			}
		};

		assertThatThrownBy(() -> storage.store(endless)).isInstanceOf(FileTooLargeException.class);

		assertThat(filesIn(root)).isEmpty();
	}

	@Test
	void leavesNoPartialFileWhenTheStreamFailsHalfWay() throws IOException {
		byte[] png = ImageFixtures.pngOfSize(600);
		InputStream failing = new InputStream() {
			private int position;

			@Override
			public int read() throws IOException {
				if (position >= 300) {
					throw new IOException("connection reset");
				}
				return png[position++] & 0xFF;
			}
		};

		assertThatThrownBy(() -> storage.store(failing)).isInstanceOf(StorageException.class);

		assertThat(filesIn(root)).isEmpty();
	}

	// keys: nothing escapes the root

	@ParameterizedTest(name = "key \"{0}\" is refused")
	@ValueSource(strings = {"../../x", "..\\..\\x", "../outside.png", "/etc/passwd", "C:\\Windows\\win.ini",
			"C:/Windows/win.ini", "\\\\server\\share\\x.png", "uploads/00000000-0000-4000-8000-000000000000.png",
			"./00000000-0000-4000-8000-000000000000.png", "00000000-0000-4000-8000-000000000000.png/../../x",
			"00000000-0000-4000-8000-000000000000.png.txt", "00000000-0000-4000-8000-000000000000.html",
			"00000000-0000-4000-8000-000000000000.PNG", "upload-abc.part", "", " ", "x"})
	void refusesKeysThatCouldReachOutsideTheRootOrAreNotGenerated(String key) {
		assertThatThrownBy(() -> storage.read(key)).isInstanceOf(StorageException.class);
		assertThatThrownBy(() -> storage.delete(key)).isInstanceOf(StorageException.class);
	}

	@Test
	void refusesANullKey() {
		assertThatThrownBy(() -> storage.read(null)).isInstanceOf(StorageException.class);
		assertThatThrownBy(() -> storage.delete(null)).isInstanceOf(StorageException.class);
	}

	@Test
	void neverReadsOrDeletesAFileOutsideTheRootEvenWhenItHasAValidName() throws IOException {
		String name = UUID.randomUUID() + ".png";
		Path outside = Files.write(workDir.resolve(name), ImageFixtures.png());
		storage.store(new ByteArrayInputStream(ImageFixtures.png()));

		assertThatThrownBy(() -> storage.read("../" + name)).isInstanceOf(StorageException.class);
		assertThatThrownBy(() -> storage.delete("../" + name)).isInstanceOf(StorageException.class);
		assertThatThrownBy(() -> storage.delete(outside.toString())).isInstanceOf(StorageException.class);

		assertThat(outside).exists().hasBinaryContent(ImageFixtures.png());
		assertThat(storage.read(name)).as("the same name inside the root is simply absent").isEmpty();
	}

	@Test
	void anUploadCanOnlyEverCreateAFileDirectlyInsideTheRoot() throws IOException {
		// There is no way to pass a file name, so whatever a client sends as one cannot influence the target.
		storage.store(new ByteArrayInputStream(ImageFixtures.png()));

		try (Stream<Path> walk = Files.walk(workDir)) {
			List<Path> created = walk.filter(Files::isRegularFile).toList();
			assertThat(created).hasSize(1).allSatisfy(file -> assertThat(file.getParent()).isEqualTo(root));
		}
	}

	// delete and replace

	@Test
	void deletesAStoredFileAndIgnoresAFileThatIsAlreadyGone() {
		StoredFile stored = storage.store(new ByteArrayInputStream(ImageFixtures.png()));

		storage.delete(stored.key());
		storage.delete(stored.key());

		assertThat(storage.read(stored.key())).isEqualTo(Optional.empty());
	}

	@Test
	void keepsTheNewFileAndRemovesTheOldOneWhenAPhotoIsReplaced() throws IOException {
		StoredFile old = storage.store(new ByteArrayInputStream(ImageFixtures.png()));
		StoredFile replacement = storage.store(new ByteArrayInputStream(ImageFixtures.jpeg()));

		storage.delete(old.key());

		assertThat(filesIn(root)).containsExactly(replacement.key());
		assertThat(storage.read(old.key())).isEmpty();
		assertThat(storage.read(replacement.key()).orElseThrow().bytes()).isEqualTo(ImageFixtures.jpeg());
	}

	@Test
	void answersEmptyForAnUnknownButWellFormedKey() {
		assertThat(storage.read(UUID.randomUUID() + ".jpg")).isEmpty();
	}

	private static List<String> filesIn(Path directory) throws IOException {
		if (!Files.exists(directory)) {
			return List.of();
		}
		try (Stream<Path> entries = Files.list(directory)) {
			return entries.map(path -> path.getFileName().toString()).toList();
		}
	}

	private static byte[] concat(byte[] first, byte[] second) {
		byte[] all = new byte[first.length + second.length];
		System.arraycopy(first, 0, all, 0, first.length);
		System.arraycopy(second, 0, all, first.length, second.length);
		return all;
	}

}
