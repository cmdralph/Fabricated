package io.github.cmdralph.fabricated.core.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TranslationCacheTest {
	@Test
	void storesAndVerifiesEntries(@TempDir Path game) throws Exception {
		TranslationCache cache = new TranslationCache(game, true, true);
		assertTrue(cache.root().startsWith(game.toRealPath()));
		String name = TranslationCache.entryName("my_mod", "ab".repeat(32));
		cache.store(name, Map.of("overlay.jar", new byte[] {1, 2, 3}), Map.of("modId", "my_mod"));
		TranslationCache.Entry entry = cache.lookup(name).orElseThrow();
		assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(entry.file("overlay.jar")));
		assertEquals("my_mod", entry.metadata().get("modId"));
	}

	@Test
	void detectsTamperingAndRebuilds(@TempDir Path game) throws Exception {
		TranslationCache cache = new TranslationCache(game, true, true);
		String name = TranslationCache.entryName("my_mod", "cd".repeat(32));
		TranslationCache.Entry entry = cache.store(name, Map.of("overlay.jar", new byte[] {1}), Map.of());
		Files.write(entry.file("overlay.jar"), new byte[] {9});
		assertTrue(cache.lookup(name).isEmpty(), "tampered entry is rejected");
		assertFalse(Files.exists(entry.dir()), "and deleted");
		assertTrue(cache.notes().stream().anyMatch(n -> n.contains("failed verification")));
	}

	@Test
	void disabledReuseNeverReturnsEntries(@TempDir Path game) throws Exception {
		TranslationCache cache = new TranslationCache(game, false, true);
		String name = TranslationCache.entryName("my_mod", "ef".repeat(32));
		cache.store(name, Map.of("overlay.jar", new byte[] {1}), Map.of());
		assertTrue(cache.lookup(name).isEmpty());
	}

	@Test
	void refusesSymlinkedCacheDirectories(@TempDir Path game, @TempDir Path elsewhere) throws Exception {
		Files.createSymbolicLink(game.resolve(".fabricated"), elsewhere);
		assertThrows(IOException.class, () -> new TranslationCache(game, true, true));
	}

	@Test
	void refusesSymlinkedCacheSubdirectories(@TempDir Path game, @TempDir Path elsewhere) throws Exception {
		Path root = new TranslationCache(game, true, true).root();
		Files.delete(root.resolve("tmp"));
		Files.createSymbolicLink(root.resolve("tmp"), elsewhere);
		assertThrows(IOException.class, () -> new TranslationCache(game, true, true));
	}

	@Test
	void verifiesBlobs(@TempDir Path game) throws Exception {
		TranslationCache cache = new TranslationCache(game, true, true);
		Path blob = cache.storeBlob("table.bin", new byte[] {1, 2, 3});
		assertArrayEquals(new byte[] {1, 2, 3}, cache.readBlob("table.bin").orElseThrow());
		byte[] damaged = Files.readAllBytes(blob);
		damaged[damaged.length - 1] = 9;
		Files.write(blob, damaged);
		assertTrue(cache.readBlob("table.bin").isEmpty(), "damaged blob is rejected");
		assertFalse(Files.exists(blob), "and deleted");
	}

	@Test
	void requiresExpectedFiles(@TempDir Path game) throws Exception {
		TranslationCache cache = new TranslationCache(game, true, true);
		String name = TranslationCache.entryName("my_mod", "12".repeat(32));
		cache.store(name, Map.of("overlay.jar", new byte[] {1}), Map.of());
		assertTrue(cache.lookup(name, "overlay.jar", "remapped.jar").isEmpty());
	}

	@Test
	void remembersNestedJarsAcrossLaunches(@TempDir Path game) throws Exception {
		TranslationCache first = new TranslationCache(game, true, true);
		Path stored = first.storeNested(new byte[] {7, 8, 9}, "parent", "META-INF/jars/lib.jar");
		first.finish(5);
		TranslationCache next = new TranslationCache(game, true, true);
		assertEquals(stored, next.nested("parent", "META-INF/jars/lib.jar").orElseThrow());
		assertTrue(next.nested("other", "META-INF/jars/lib.jar").isEmpty());
		Files.write(stored, new byte[] {1});
		assertTrue(next.nested("parent", "META-INF/jars/lib.jar").isEmpty(), "a damaged copy is not reused");
	}

	/** A jar written to the cache as it is read is stored, found and remembered as one handed over whole. */
	@Test
	void storesAStreamedNestedJarAsAWholeOne(@TempDir Path game) throws Exception {
		byte[] data = new byte[200_000];
		new java.util.Random(7).nextBytes(data);
		TranslationCache first = new TranslationCache(game, true, true);
		Path streamed = first.storeNested(out -> {
			out.write(data, 0, 1000);
			out.write(data, 1000, data.length - 1000);
		}, "bundler", "META-INF/versions/x/server.jar");
		assertEquals(first.storeNested(data), streamed, "content-addressed as the whole jar is");
		assertArrayEquals(data, Files.readAllBytes(streamed));
		assertEquals(first.sha256(streamed), TranslationCache.nestedSha(streamed));
		try (var leftovers = Files.list(first.root().resolve("tmp"))) {
			assertEquals(0, leftovers.count(), "no temporary file is left");
		}
		// Stored again: the copy there stays, and the temporary file goes.
		assertEquals(streamed, first.storeNested(out -> out.write(data), "bundler", "META-INF/versions/x/server.jar"));
		first.finish(5);
		TranslationCache next = new TranslationCache(game, true, true);
		assertEquals(streamed, next.nested("bundler", "META-INF/versions/x/server.jar").orElseThrow());

		IOException failure = assertThrows(IOException.class, () -> next.storeNested(out -> {
			out.write(data, 0, 10);
			throw new IOException("cut off");
		}, "bundler", "META-INF/versions/y/server.jar"));
		assertEquals("cut off", failure.getMessage());
		assertTrue(next.nested("bundler", "META-INF/versions/y/server.jar").isEmpty(), "a failed copy is not remembered");
		try (var leftovers = Files.list(next.root().resolve("tmp"))) {
			assertEquals(0, leftovers.count(), "nor left behind");
		}
	}

	@Test
	void findsANestedJarByItsHash(@TempDir Path game) throws Exception {
		TranslationCache first = new TranslationCache(game, true, true);
		Path stored = first.storeNested(new byte[] {4, 5, 6});
		first.finish(5);
		TranslationCache next = new TranslationCache(game, true, true);
		assertEquals(stored, next.storedNested(TranslationCache.nestedSha(stored)).orElseThrow());
		assertTrue(next.storedNested("ab".repeat(32)).isEmpty());
		assertTrue(next.storedNested("../" + TranslationCache.nestedSha(stored)).isEmpty(), "only a hash names a stored jar");
		assertTrue(new TranslationCache(game, false, true).storedNested(TranslationCache.nestedSha(stored)).isEmpty(), "nothing is reused when reuse is off");
		Files.write(stored, new byte[] {1});
		assertTrue(next.storedNested(TranslationCache.nestedSha(stored)).isEmpty(), "a damaged copy is not reused");
	}

	@Test
	void rejectsUnsafeNames(@TempDir Path game) throws Exception {
		TranslationCache cache = new TranslationCache(game, true, true);
		assertThrows(IllegalArgumentException.class, () -> TranslationCache.entryName("../x", "00".repeat(32)));
		assertThrows(IllegalArgumentException.class, () -> cache.store("ok", Map.of("../evil", new byte[0]), Map.of()));
		assertThrows(IllegalArgumentException.class, () -> cache.storeBlob("a/b", new byte[0]));
	}

	@Test
	void contentAddressesNestedJarsAndMemoisesHashes(@TempDir Path game) throws Exception {
		TranslationCache cache = new TranslationCache(game, true, true);
		Path a = cache.storeNested(new byte[] {5, 6});
		Path b = cache.storeNested(new byte[] {5, 6});
		assertEquals(a, b);
		Path file = Files.write(game.resolve("mod.jar"), new byte[] {1, 2});
		assertEquals(cache.sha256(file), cache.sha256(file));
	}

	@Test
	void garbageCollectsUnusedEntries(@TempDir Path game) throws Exception {
		String name = TranslationCache.entryName("old_mod", "11".repeat(32));
		TranslationCache first = new TranslationCache(game, true, true);
		first.store(name, Map.of("overlay.jar", new byte[] {1}), Map.of());
		first.finish(1);
		for (int i = 0; i < 3; i++) {
			TranslationCache next = new TranslationCache(game, true, true);
			next.finish(1);
		}
		assertFalse(Files.exists(new TranslationCache(game, true, true).root().resolve("entries").resolve(name)));
	}

	/** A blob a launch keeps without reading it (the mapping table, PERF-2) outlives cleanup; one nothing keeps doesn't. */
	@Test
	void keepsABlobALaunchKeepsUnread(@TempDir Path game) throws Exception {
		TranslationCache first = new TranslationCache(game, true, true);
		Path kept = first.storeBlob("kept.bin", new byte[] {1});
		Path dropped = first.storeBlob("dropped.bin", new byte[] {2});
		first.finish(1);
		for (int i = 0; i < 3; i++) {
			TranslationCache next = new TranslationCache(game, true, true);
			next.keepBlob("kept.bin");
			next.finish(1);
		}
		assertTrue(Files.isRegularFile(kept));
		assertFalse(Files.exists(dropped));
		assertThrows(IllegalArgumentException.class, () -> first.keepBlob("../x"));
	}

	/** CACHE-3: a name looked up but never stored (its translation failed) leaves the index too, though it has no file. */
	@Test
	void forgetsNamesNeverStored(@TempDir Path game) throws Exception {
		String name = TranslationCache.entryName("failed_mod", "22".repeat(32));
		TranslationCache first = new TranslationCache(game, true, true);
		assertTrue(first.lookup(name, "overlay.jar").isEmpty());
		first.finish(1);
		assertTrue(Files.readString(first.root().resolve("index.json")).contains(name));
		for (int i = 0; i < 3; i++) {
			new TranslationCache(game, true, true).finish(1);
		}
		assertFalse(Files.readString(first.root().resolve("index.json")).contains(name));
	}

	@Test
	void keepsNestedJarsAndEntriesUsedEveryLaunch(@TempDir Path game) throws Exception {
		// As in a real launch: Fabricated's game mod is extracted, then a mod entry and a nested library are used.
		String name = TranslationCache.entryName("my_mod", "ef".repeat(32));
		for (int launch = 0; launch < 12; launch++) {
			TranslationCache cache = new TranslationCache(game, true, true);
			Path gameMod = cache.storeNested(new byte[] {7, 7, 7});
			if (cache.lookup(name).isEmpty()) {
				assertEquals(0, launch, "entry rebuilt on launch " + launch);
				cache.store(name, Map.of("overlay.jar", new byte[] {1}), Map.of());
			}
			Path library = cache.storeNested(new byte[] {4, 2});
			cache.finish(2);
			assertTrue(Files.isRegularFile(gameMod), "game mod kept on launch " + launch);
			assertTrue(Files.isRegularFile(library), "nested library kept on launch " + launch);
		}
	}

	/**
	 * FC-6: a launch sharing the game directory that stores an entry another stored first keeps that one's files. Its
	 * record, where it differs (an edited entry.json, which reading it rejected), is written over, with a note: kept, the
	 * mod would be translated again each launch.
	 */
	@Test
	void keepsTheSameEntryAnotherLaunchStored(@TempDir Path game) throws Exception {
		String name = TranslationCache.entryName("shared_mod", "33".repeat(32));
		TranslationCache first = new TranslationCache(game, true, true);
		TranslationCache second = new TranslationCache(game, true, true);
		// Both missed it, then translated it: the first stores, and its game may be using the files.
		assertTrue(first.lookup(name).isEmpty());
		assertTrue(second.lookup(name).isEmpty());
		TranslationCache.Entry stored = first.store(name, Map.of("overlay.jar", new byte[] {1, 2}), Map.of("by", "first"));
		Object fileKey = Files.readAttributes(stored.file("overlay.jar"), BasicFileAttributes.class).fileKey();
		TranslationCache.Entry again = second.store(name, Map.of("overlay.jar", new byte[] {1, 2}), Map.of("by", "second"));
		assertEquals(stored.dir(), again.dir());
		assertEquals(fileKey, Files.readAttributes(again.file("overlay.jar"), BasicFileAttributes.class).fileKey(), "its file wasn't replaced");
		assertEquals("second", again.metadata().get("by"), "this translation's record");
		assertEquals("second", new TranslationCache(game, true, true).lookup(name).orElseThrow().metadata().get("by"));
		assertTrue(second.notes().stream().anyMatch(n -> n.contains(name) && n.endsWith(": rewritten")), second.notes().toString());
		// The same record but for the translation's time is kept as it is, without a note.
		TranslationCache third = new TranslationCache(game, true, true);
		third.store(name, Map.of("overlay.jar", new byte[] {1, 2}), Map.of("by", "second", "millis", 5));
		assertTrue(third.notes().isEmpty(), third.notes().toString());
	}

	/** FC-6: an entry already there with other files, or damaged ones, is replaced. */
	@Test
	void replacesAnEntryWithOtherOrDamagedFiles(@TempDir Path game) throws Exception {
		String name = TranslationCache.entryName("shared_mod", "44".repeat(32));
		TranslationCache cache = new TranslationCache(game, true, true);
		cache.store(name, Map.of("overlay.jar", new byte[] {1}), Map.of());
		TranslationCache.Entry other = cache.store(name, Map.of("overlay.jar", new byte[] {2}), Map.of());
		assertArrayEquals(new byte[] {2}, Files.readAllBytes(other.file("overlay.jar")));
		Files.write(other.file("overlay.jar"), new byte[] {9});
		TranslationCache.Entry repaired = new TranslationCache(game, true, true).store(name, Map.of("overlay.jar", new byte[] {2}), Map.of());
		assertArrayEquals(new byte[] {2}, Files.readAllBytes(repaired.file("overlay.jar")));
		try (var left = Files.list(cache.root().resolve("tmp"))) {
			assertEquals(0, left.count(), "what was set aside is deleted");
		}
	}

	/** FC-6: two launches that ran side by side both keep what they used, whichever saves the index last. */
	@Test
	void mergesTheIndexOfLaunchesSharingTheDirectory(@TempDir Path game) throws Exception {
		String a = TranslationCache.entryName("client_mod", "55".repeat(32));
		String b = TranslationCache.entryName("server_mod", "66".repeat(32));
		TranslationCache client = new TranslationCache(game, true, true);
		TranslationCache server = new TranslationCache(game, true, true);
		client.store(a, Map.of("overlay.jar", new byte[] {1}), Map.of());
		server.store(b, Map.of("overlay.jar", new byte[] {2}), Map.of());
		server.finish(5);
		client.finish(5);
		String index = Files.readString(client.root().resolve("index.json"));
		assertTrue(index.contains(a) && index.contains(b), index);
		// Each later launch counts from both: the entries stay until five launches have used neither.
		for (int i = 0; i < 5; i++) new TranslationCache(game, true, true).finish(5);
		TranslationCache later = new TranslationCache(game, true, true);
		assertTrue(later.lookup(a).isPresent() && later.lookup(b).isPresent());
	}

	/** FC-7: cleanup deletes a link inside the cache, never what it leads to. */
	@Test
	void deletesLinksNotWhatTheyLeadTo(@TempDir Path game, @TempDir Path elsewhere) throws Exception {
		Path outside = Files.write(elsewhere.resolve("keep.txt"), new byte[] {1});
		TranslationCache cache = new TranslationCache(game, true, true);
		Path dir = Files.createDirectories(cache.root().resolve("tmp").resolve("leftover"));
		Files.createSymbolicLink(dir.resolve("link"), elsewhere);
		TranslationCache.deleteQuietly(dir);
		assertFalse(Files.exists(dir));
		assertTrue(Files.isRegularFile(outside));
	}

	private static Path library(Path game, String name, int content) throws IOException {
		return TranslationCache.storeLibrary(game, name, new byte[] {1, 2, 3, (byte) content});
	}

	/** One more launch that keeps the libraries it is given, as a launch does for the copies FML read (CACHE-5). */
	private static TranslationCache launch(Path game, int maxUnusedLaunches, Path... libraries) throws IOException {
		TranslationCache cache = new TranslationCache(game, true, true);
		for (Path library : libraries) cache.keepLibrary(library);
		cache.finish(maxUnusedLaunches);
		return cache;
	}

	/** CACHE-5: a library is stored under its own file name (its module's name comes from it), in the cache. */
	@Test
	void storesALibraryUnderItsOwnNameAndReusesIt(@TempDir Path game) throws Exception {
		Path copy = library(game, "Forgified-Fabric-Loader-0.19+1.jar", 1);
		TranslationCache cache = new TranslationCache(game, true, true);
		assertEquals("Forgified-Fabric-Loader-0.19+1.jar", copy.getFileName().toString());
		assertEquals(cache.root().resolve("libs"), copy.getParent().getParent());
		assertArrayEquals(new byte[] {1, 2, 3, 1}, Files.readAllBytes(copy));
		String stamp = TranslationCache.stamp(copy);
		// The next launch finds the copy there and leaves it as it is.
		assertEquals(copy, library(game, "Forgified-Fabric-Loader-0.19+1.jar", 1));
		assertEquals(stamp, TranslationCache.stamp(copy));
		// A copy changed on disk is written again.
		Files.write(copy, new byte[] {9});
		assertEquals(copy, library(game, "Forgified-Fabric-Loader-0.19+1.jar", 1));
		assertArrayEquals(new byte[] {1, 2, 3, 1}, Files.readAllBytes(copy));
	}

	@Test
	void refusesALibraryNameThatIsAPath(@TempDir Path game) {
		for (String name : new String[] {"", ".", "..", "a/b.jar", "..\\b.jar", "a\0b.jar"}) {
			assertThrows(IllegalArgumentException.class, () -> library(game, name, 1), name);
		}
	}

	/** CACHE-5: the old copy goes once no launch uses it, the used one stays. */
	@Test
	void deletesALibraryNoLaunchUsesAnymore(@TempDir Path game) throws Exception {
		Path old = library(game, "loader.jar", 1);
		launch(game, 1, old);
		// The jar is updated: its new copy is a launch's, the old one nobody's.
		Path updated = library(game, "loader.jar", 2);
		assertNotEquals(old, updated);
		launch(game, 1, updated);
		assertTrue(Files.isRegularFile(old), "kept for the launches cleanup allows it");
		launch(game, 1, updated);
		assertFalse(Files.exists(old.getParent()), "the old copy and its folder are gone");
		assertTrue(Files.isRegularFile(updated));
		launch(game, 1, updated);
		launch(game, 1, updated);
		assertTrue(Files.isRegularFile(updated), "a copy every launch uses stays");
		// Both launches with the same jar share the one copy.
		assertEquals(updated, library(game, "loader.jar", 2));
	}

	/** CACHE-5: a library must be one of this cache's, and a link on the way to it is refused, nothing written through it. */
	@Test
	void refusesLibraryPathsThroughLinks(@TempDir Path game, @TempDir Path elsewhere) throws Exception {
		Path outside = Files.createDirectories(elsewhere.resolve("outside"));
		Files.createSymbolicLink(game.resolve(".fabricated"), outside);
		assertThrows(IOException.class, () -> library(game, "loader.jar", 1));
		try (var files = Files.list(outside)) {
			assertEquals(0, files.count(), "nothing written through the link");
		}
		Files.delete(game.resolve(".fabricated"));
		Path root = new TranslationCache(game, true, true).root();
		Files.deleteIfExists(root.resolve("libs"));
		Files.createSymbolicLink(root.resolve("libs"), outside);
		assertThrows(IOException.class, () -> library(game, "loader.jar", 1));
		assertThrows(IOException.class, () -> new TranslationCache(game, true, true));
		try (var files = Files.list(outside)) {
			assertEquals(0, files.count(), "nothing written through the link");
		}
		Files.delete(root.resolve("libs"));
		Path copy = library(game, "loader.jar", 1);
		Files.delete(copy.getParent().resolve("loader.jar"));
		Files.delete(copy.getParent());
		Files.createSymbolicLink(copy.getParent(), outside);
		assertThrows(IOException.class, () -> library(game, "loader.jar", 1));
		try (var files = Files.list(outside)) {
			assertEquals(0, files.count(), "nothing written through the link");
		}
		assertThrows(IllegalArgumentException.class, () -> new TranslationCache(game, true, true).keepLibrary(outside.resolve("x.jar")));
	}

	/** CACHE-5, FC-7: cleaning libraries deletes a link inside the folder and an odd name, never what a link leads to. */
	@Test
	void cleansLibrariesWithoutFollowingLinks(@TempDir Path game, @TempDir Path elsewhere) throws Exception {
		Path outside = Files.write(elsewhere.resolve("keep.txt"), new byte[] {1});
		Path copy = library(game, "loader.jar", 1);
		Path libs = copy.getParent().getParent();
		Path linked = Files.createDirectories(libs.resolve("linked"));
		Files.createSymbolicLink(linked.resolve("inner"), elsewhere);
		Files.createSymbolicLink(libs.resolve("link"), elsewhere);
		Files.writeString(libs.resolve("odd name ..jar"), "x");
		for (int i = 0; i < 4; i++) launch(game, 1, copy);
		assertTrue(Files.isRegularFile(copy));
		assertFalse(Files.exists(libs.resolve("link"), LinkOption.NOFOLLOW_LINKS));
		assertFalse(Files.exists(libs.resolve("linked"), LinkOption.NOFOLLOW_LINKS));
		assertFalse(Files.exists(libs.resolve("odd name ..jar"), LinkOption.NOFOLLOW_LINKS));
		assertTrue(Files.isRegularFile(outside), "what the links led to is untouched");
	}

	/** CACHE-5: a copy that can't be deleted (Windows keeps an open jar) is no failure, and is tried again next launch. */
	@Test
	void survivesALibraryItCannotDeleteAndTriesAgain(@TempDir Path game) throws Exception {
		assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"), "a POSIX file system");
		Path copy = library(game, "loader.jar", 1);
		launch(game, 0, copy);
		Path dir = copy.getParent();
		try {
			Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-xr-xr-x"));
			assumeTrue(!Files.isWritable(dir), "the file system enforces permissions (not root, not Windows)");
			TranslationCache stuck = launch(game, 0);
			assertTrue(Files.isRegularFile(copy), "still there");
			assertTrue(stuck.notes().stream().anyMatch(n -> n.contains("Could not remove") && n.contains(dir.getFileName().toString())), stuck.notes().toString());
			assertFalse(stuck.notes().stream().anyMatch(n -> n.startsWith("Removed unused cache item libs/")), "not claimed as removed");
			// The folder is free again: the very next launch deletes it.
			Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxr-xr-x"));
			launch(game, 0);
			assertFalse(Files.exists(dir));
		} finally {
			if (Files.exists(dir)) Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxr-xr-x"));
		}
	}

	/** CACHE-5: the folder an older version wrote copies to is deleted, and nothing else is. */
	@Test
	void deletesAnOlderFolderWithoutFollowingLinks(@TempDir Path game, @TempDir Path elsewhere) throws Exception {
		Path outside = Files.write(elsewhere.resolve("keep.txt"), new byte[] {1});
		Path old = Files.createDirectories(game.resolve(".fabricated").resolve("loader-api").resolve("ab".repeat(32)));
		Files.write(old.resolve("loader.jar"), new byte[] {1});
		Files.createSymbolicLink(old.resolve("link"), elsewhere);
		Files.createSymbolicLink(game.resolve(".fabricated").resolve("loader-api").resolve("link-too"), elsewhere);
		Path other = Files.write(Files.createDirectories(game.resolve(".fabricated").resolve("other")).resolve("keep.txt"), new byte[] {2});
		Path cached = library(game, "loader.jar", 1);
		TranslationCache.deleteFolder(game, ".fabricated", "loader-api");
		assertFalse(Files.exists(game.resolve(".fabricated").resolve("loader-api"), LinkOption.NOFOLLOW_LINKS));
		assertTrue(Files.isRegularFile(outside));
		assertTrue(Files.isRegularFile(other));
		assertTrue(Files.isRegularFile(cached));
		TranslationCache.deleteFolder(game, ".fabricated", "loader-api");
	}

	/** CACHE-5: a link on the way to the folder, or the folder being one, is no way to delete what it leads to. */
	@Test
	void deletesNothingThroughALink(@TempDir Path game, @TempDir Path elsewhere) throws Exception {
		Path inside = Files.write(Files.createDirectories(elsewhere.resolve("loader-api")).resolve("keep.jar"), new byte[] {1});
		Files.createSymbolicLink(game.resolve(".fabricated"), elsewhere);
		TranslationCache.deleteFolder(game, ".fabricated", "loader-api");
		assertTrue(Files.isRegularFile(inside));
		Files.delete(game.resolve(".fabricated"));
		Files.createDirectories(game.resolve(".fabricated"));
		Files.createSymbolicLink(game.resolve(".fabricated").resolve("loader-api"), elsewhere.resolve("loader-api"));
		TranslationCache.deleteFolder(game, ".fabricated", "loader-api");
		assertTrue(Files.isRegularFile(inside));
		assertTrue(Files.isSymbolicLink(game.resolve(".fabricated").resolve("loader-api")), "the link itself is left too");
	}
}
