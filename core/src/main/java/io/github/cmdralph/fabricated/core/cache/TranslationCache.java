package io.github.cmdralph.fabricated.core.cache;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricated.core.archive.AtomicFiles;
import io.github.cmdralph.fabricated.core.archive.Hashing;
import io.github.cmdralph.fabricated.core.json.Json;
import io.github.cmdralph.fabricated.core.json.JsonException;

/**
 * On-disk cache of translation outputs under {@code <gameDir>/.fabricated/cache/v1}.
 *
 * <ul>
 *   <li><b>Sandboxed:</b> the root must resolve inside the game directory and no path component may be
 *       a link (a symbolic link, or a Windows junction, which the real path shows); cleanup deletes no link's
 *       target (FC-7).</li>
 *   <li><b>Integrity-checked:</b> every entry records the SHA-256 of each file it contains; entries are
 *       verified before use and rebuilt if anything differs. A file's hash is memoised by its metadata, which
 *       is trusted as the mods folder's files are (FC-5).</li>
 *   <li><b>Atomic:</b> entries are written to a temporary directory and moved into place. Launches sharing one
 *       game directory keep each other's entries: one already there that is the same stays, and the index is
 *       merged under a lock (FC-6).</li>
 *   <li><b>Self-cleaning:</b> entries, nested jars, blobs and libraries unused for a configurable number of launches are
 *       deleted; an item that can't be deleted (a jar in use on Windows) is tried again the next launch.</li>
 * </ul>
 */
public final class TranslationCache {
	public static final String LAYOUT_VERSION = "v1";
	private static final Pattern SAFE_NAME = Pattern.compile("[a-z0-9_.-]{1,160}");
	private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
	private static final String ENTRY_FILE = "entry.json";
	private static final String INDEX_FILE = "index.json";
	/** Held while a launch merges its use into the index and cleans up, so launches sharing the directory take turns. */
	private static final String INDEX_LOCK = "index.lock";
	/** How long a launch waits for another to finish with the index before going ahead without the lock. */
	private static final long INDEX_LOCK_WAIT_MS = 5_000;
	/** How many times a store tries again when another launch is storing the same entry. */
	private static final int STORE_ATTEMPTS = 3;
	private static final int BLOB_HASH_LENGTH = 32;
	/** Where libraries FML loads under their own file names are kept ({@link #storeLibrary}). */
	private static final String LIBRARIES = "libs";

	private final Path root;
	private final boolean reuse;
	private final boolean verify;
	private final Map<String, Long> lastUsed = new ConcurrentSkipListMap<>();
	private final Map<String, Memo> hashMemo = new ConcurrentSkipListMap<>();
	/** {@code <parent jar sha>!/<entry>} → the nested jar extracted from it, so unchanged parents aren't re-read. */
	private final Map<String, NestedRef> nestedIndex = new ConcurrentSkipListMap<>();
	/** The items cleanup could not delete this launch (in use on Windows): kept in the index, tried again next launch. */
	private final Set<String> stuck = ConcurrentHashMap.newKeySet();
	private final List<String> notes = Collections.synchronizedList(new ArrayList<>());
	private final long launch;

	/**
	 * @param reuse  whether existing entries may be reused (config {@code cache.enabled})
	 * @param verify whether entries are re-hashed before reuse (config {@code cache.verifyIntegrity})
	 */
	public TranslationCache(Path gameDir, boolean reuse, boolean verify) throws IOException {
		Path game = gameDir.toAbsolutePath().normalize();
		Files.createDirectories(game);
		Path realGame = game.toRealPath();
		Path candidate = realGame.resolve(".fabricated").resolve("cache").resolve(LAYOUT_VERSION).normalize();
		if (!candidate.startsWith(realGame)) {
			throw new IOException("Cache directory escapes the game directory: " + candidate);
		}
		createRealDirectories(realGame, candidate);
		this.root = candidate;
		this.reuse = reuse;
		this.verify = verify;
		// Cleanup deletes inside these, so they must not lead out of the game directory either.
		for (String dir : new String[] {"entries", "nested", "tmp", "blobs", LIBRARIES}) createRealDirectory(root.resolve(dir));
		this.launch = readIndex(false) + 1;
		cleanTmp();
	}

	/** Creates each directory from {@code realBase} (a real path) down to {@code dir}, refusing a link of any kind among them. */
	private static void createRealDirectories(Path realBase, Path dir) throws IOException {
		Path p = realBase;
		for (Path part : realBase.relativize(dir)) {
			p = p.resolve(part);
			createRealDirectory(p);
		}
	}

	/** Creates {@code p}, whose parent is a real directory, refusing it where it is a link of any kind. */
	private static void createRealDirectory(Path p) throws IOException {
		if (Files.isSymbolicLink(p)) throw new IOException("Refusing to use a cache path containing a symbolic link: " + p);
		if (Files.exists(p, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
			throw new IOException("Cache path component is not a directory: " + p);
		}
		Files.createDirectories(p);
		// A Windows junction is no symbolic link to Java, but its real path is elsewhere.
		if (leavesItsParent(p)) throw new IOException("Refusing to use a cache path containing a link: " + p);
	}

	/** Whether {@code path}'s real path isn't its real parent's with its own name: it is a link (or junction). */
	private static boolean leavesItsParent(Path path) throws IOException {
		Path parent = path.toAbsolutePath().getParent();
		return parent != null && !path.toRealPath().equals(parent.toRealPath().resolve(path.getFileName().toString()));
	}

	public Path root() {
		return root;
	}

	/** Notes about cache maintenance (rebuilt entries, deletions) for the report. */
	public List<String> notes() {
		synchronized (notes) {
			return List.copyOf(notes);
		}
	}

	/** A complete cache entry. */
	public record Entry(Path dir, Map<String, Object> metadata) {
		public Path file(String fileName) {
			return dir.resolve(fileName);
		}

		/** Whether the entry holds the file (lookup verified every file it lists). */
		public boolean has(String fileName) {
			return metadata.get("files") instanceof Map<?, ?> files && files.containsKey(fileName);
		}
	}

	/** Directory-safe entry name: {@code <modid>-<first 40 hex of key>}. */
	public static String entryName(String modId, String keyHash) {
		String name = (modId + "-" + keyHash.substring(0, Math.min(40, keyHash.length()))).toLowerCase(java.util.Locale.ROOT);
		requireSafe(name, "cache entry");
		return name;
	}

	/** Refuses a name that could be no file of the cache's own (a path, a link's name), saying what it names. */
	private static void requireSafe(String name, String what) {
		if (!SAFE_NAME.matcher(name).matches()) throw new IllegalArgumentException("Unsafe " + what + " name " + name);
	}

	/** A file's SHA-256, valid while its {@code stamp} (size, times, file key) is unchanged. */
	private record Memo(String stamp, String sha256, long launch) {
	}

	private record NestedRef(String sha256, long launch) {
	}

	/**
	 * Returns a verified entry, or empty when absent, disabled, or failing verification (then deleted).
	 *
	 * @param requiredFiles files the entry must hold (and list in its {@code entry.json})
	 */
	public Optional<Entry> lookup(String name, String... requiredFiles) {
		lastUsed.put(name, launch);
		if (!reuse) return Optional.empty();
		Path dir = root.resolve("entries").resolve(name);
		Path entryJson = dir.resolve(ENTRY_FILE);
		if (Files.isSymbolicLink(dir) || !Files.isRegularFile(entryJson, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
		String text = null;
		try {
			text = Files.readString(entryJson, StandardCharsets.UTF_8);
			Map<String, Object> meta = Json.parseObject(text);
			if (!(meta.get("files") instanceof Map<?, ?> files)) throw new JsonException("missing files");
			for (String required : requiredFiles) {
				if (!files.containsKey(required)) throw new JsonException("missing " + required);
			}
			for (Map.Entry<?, ?> f : files.entrySet()) {
				String fileName = String.valueOf(f.getKey());
				if (!SAFE_NAME.matcher(fileName).matches()) throw new JsonException("unsafe file name " + fileName);
				Path file = dir.resolve(fileName);
				if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new JsonException("missing " + fileName);
				if (verify && !sha256(file).equals(f.getValue())) throw new JsonException("hash mismatch for " + fileName);
			}
			return Optional.of(new Entry(dir, meta));
		} catch (IOException | JsonException | RuntimeException e) {
			notes.add("Cache entry " + name + " failed verification (" + e.getMessage() + ") and will be rebuilt");
			// Unless another launch sharing the game directory replaced it meanwhile, which a game may be using (FC-6).
			if (text != null && text.equals(readQuietly(entryJson))) setAsideQuietly(dir);
			return Optional.empty();
		}
	}

	private static String readQuietly(Path file) {
		try {
			return Files.readString(file, StandardCharsets.UTF_8);
		} catch (IOException e) {
			return null;
		}
	}

	/**
	 * Atomically stores an entry.
	 *
	 * @param files    file name → content (names must be simple, e.g. {@code overlay.jar})
	 * @param metadata extra JSON-serialisable metadata recorded in {@code entry.json}
	 */
	public Entry store(String name, Map<String, byte[]> files, Map<String, Object> metadata) throws IOException {
		Path tmp = Files.createTempDirectory(root.resolve("tmp"), "entry");
		try {
			Map<String, Object> hashes = new TreeMap<>();
			for (Map.Entry<String, byte[]> f : files.entrySet()) {
				if (!SAFE_NAME.matcher(f.getKey()).matches() || f.getKey().equals(ENTRY_FILE)) {
					throw new IllegalArgumentException("Unsafe cache file name " + f.getKey());
				}
				Files.write(tmp.resolve(f.getKey()), f.getValue());
				hashes.put(f.getKey(), Hashing.sha256(f.getValue()));
			}
			Map<String, Object> meta = new LinkedHashMap<>(metadata);
			meta.put("files", hashes);
			Files.writeString(tmp.resolve(ENTRY_FILE), Json.write(meta, true), StandardCharsets.UTF_8);
			Path target = root.resolve("entries").resolve(name);
			for (int attempt = 1; ; attempt++) {
				if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
					try {
						AtomicFiles.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
						lastUsed.put(name, launch);
						for (Map.Entry<String, Object> h : hashes.entrySet()) remember(target.resolve(h.getKey()), (String) h.getValue());
						return new Entry(target, meta);
					} catch (IOException e) {
						// Another launch sharing the game directory moved its copy in first: look at it below.
						if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS) || attempt == STORE_ATTEMPTS) throw e;
						continue;
					}
				}
				// Already there: stored by another launch sharing the game directory, whose game may be using it (FC-6),
				// or left by a launch that didn't reuse it. The same files stay as they are; others are replaced. A record
				// of them other than this translation's is written over (an edited entry.json, which reading it rejected:
				// kept, the mod would be translated again each launch), the files staying.
				Optional<Entry> same = sameEntry(target, hashes);
				if (same.isPresent()) {
					lastUsed.put(name, launch);
					if (record(same.get().metadata()).equals(record(meta))) return same.get();
					AtomicFiles.writeAtomically(target.resolve(ENTRY_FILE), Json.write(meta, true).getBytes(StandardCharsets.UTF_8), root.resolve("tmp"));
					notes.add("Cache entry " + name + " held another record of its files than this translation's (an edited entry.json?): rewritten");
					return new Entry(target, meta);
				}
				if (attempt == STORE_ATTEMPTS) throw new IOException("Could not replace the cache entry " + name + ": another launch keeps storing it");
				setAside(target);
			}
		} finally {
			deleteQuietly(tmp);
		}
	}

	/** The entry at {@code dir} when it holds exactly the files {@code hashes} lists, each intact. */
	private Optional<Entry> sameEntry(Path dir, Map<String, Object> hashes) {
		try {
			Map<String, Object> meta = Json.parseObject(Files.readString(dir.resolve(ENTRY_FILE), StandardCharsets.UTF_8));
			if (!hashes.equals(meta.get("files"))) return Optional.empty();
			for (Map.Entry<String, Object> h : hashes.entrySet()) {
				Path file = dir.resolve(h.getKey());
				if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !sha256(file).equals(h.getValue())) return Optional.empty();
			}
			return Optional.of(new Entry(dir, meta));
		} catch (IOException | JsonException | RuntimeException e) {
			return Optional.empty();
		}
	}

	/** An entry's record as JSON reads it back, without how long its translation took, which every translation changes. */
	private static Map<String, Object> record(Map<String, Object> meta) {
		Map<String, Object> copy = new LinkedHashMap<>(meta);
		copy.remove("millis");
		try {
			return Json.parseObject(Json.write(copy, false));
		} catch (JsonException e) {
			return Map.of();
		}
	}

	/**
	 * Moves {@code path} out of the way in one step, then deletes it: a launch looking it up meanwhile finds nothing there
	 * rather than part of it.
	 */
	private void setAside(Path path) throws IOException {
		Path aside = root.resolve("tmp").resolve(path.getFileName() + ".old-" + System.nanoTime());
		AtomicFiles.move(path, aside, StandardCopyOption.ATOMIC_MOVE);
		deleteQuietly(aside);
	}

	private void setAsideQuietly(Path path) {
		try {
			setAside(path);
		} catch (IOException e) {
			// In use (Windows) or gone already: the next store replaces it, or finds it replaced.
		}
	}

	/** Stores a nested jar content-addressed by SHA-256 and returns its path. */
	public Path storeNested(byte[] data) throws IOException {
		String sha = Hashing.sha256(data);
		Path target = nestedJar(sha);
		if (!intactNested(target, sha)) {
			AtomicFiles.writeAtomically(target, data, root.resolve("tmp"));
			remember(target, sha);
		}
		lastUsed.put(nestedUse(sha), launch);
		return target;
	}

	/** {@link #storeNested(byte[])}, remembering that {@code entry} of the jar hashed {@code parentSha} holds it. */
	public Path storeNested(byte[] data, String parentSha, String entry) throws IOException {
		Path target = storeNested(data);
		nestedIndex.put(nestedRef(parentSha, entry), new NestedRef(nestedSha(target), launch));
		return target;
	}

	/** A nested jar's bytes, written to the stream it is given ({@link #storeNested(Content, String, String)}). */
	@FunctionalInterface
	public interface Content {
		void writeTo(OutputStream out) throws IOException;
	}

	/**
	 * {@link #storeNested(byte[], String, String)} for a jar written to the cache as it is read, never held in memory whole
	 * (a server bundler's game jar): hashed as it is written to a temporary file, which then becomes the stored jar unless
	 * that is there already.
	 */
	public Path storeNested(Content content, String parentSha, String entry) throws IOException {
		Path tmp = Files.createTempFile(root.resolve("tmp"), ".nested", ".tmp");
		try {
			MessageDigest digest = Hashing.sha256Digest();
			try (OutputStream out = new DigestOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)), digest)) {
				content.writeTo(out);
			}
			String sha = HexFormat.of().formatHex(digest.digest());
			Path target = nestedJar(sha);
			if (!intactNested(target, sha)) {
				AtomicFiles.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				remember(target, sha);
			}
			lastUsed.put(nestedUse(sha), launch);
			nestedIndex.put(nestedRef(parentSha, entry), new NestedRef(sha, launch));
			return target;
		} finally {
			deleteQuietly(tmp);
		}
	}

	/**
	 * The nested jar a previous launch extracted from {@code entry} of the jar hashed {@code parentSha}, if it is still
	 * in the cache (and intact, when verifying): the parent's content decides the nested jar's, so it needn't be read.
	 */
	public Optional<Path> nested(String parentSha, String entry) throws IOException {
		NestedRef ref = nestedIndex.get(nestedRef(parentSha, entry));
		if (ref == null) return Optional.empty();
		Optional<Path> target = storedNested(ref.sha256());
		if (target.isPresent()) nestedIndex.put(nestedRef(parentSha, entry), new NestedRef(ref.sha256(), launch));
		return target;
	}

	/**
	 * The jar {@link #storeNested} stored with the SHA-256 {@code sha}, if it is still in the cache (and intact, when
	 * verifying): a caller that knows a jar's hash without reading it (the build recorded it) needn't read it.
	 */
	public Optional<Path> storedNested(String sha) throws IOException {
		if (!reuse || !SHA256.matcher(sha).matches()) return Optional.empty();
		Path target = nestedJar(sha);
		if (!intactNested(target, sha)) return Optional.empty();
		lastUsed.put(nestedUse(sha), launch);
		return Optional.of(target);
	}

	/** Where the nested jar with the SHA-256 {@code sha} is stored. */
	private Path nestedJar(String sha) {
		return root.resolve("nested").resolve(sha + ".jar");
	}

	/** The nested jar's name in {@link #lastUsed}, as cleanup finds it. */
	private static String nestedUse(String sha) {
		return "nested/" + sha + ".jar";
	}

	/** {@link #nestedIndex}'s key for {@code entry} of the jar hashed {@code parentSha}. */
	private static String nestedRef(String parentSha, String entry) {
		return parentSha + "!/" + entry;
	}

	/** Whether the nested jar stored at {@code target} is there and, when verifying, holds what its hash says. */
	private boolean intactNested(Path target, String sha) throws IOException {
		return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && (!verify || sha256(target).equals(sha));
	}

	/** The SHA-256 of a jar stored by {@link #storeNested}, which is its file name. */
	public static String nestedSha(Path nestedJar) {
		String name = nestedJar.getFileName().toString();
		return name.substring(0, name.length() - ".jar".length());
	}

	/**
	 * Stores a library under its own file name, which FML takes its module's name from (CACHE-5): at
	 * {@code libs/<sha-256 of its content>/<fileName>} of the cache under {@code gameDir}, unless an intact copy is there
	 * already. For a jar FML must read before the pipeline has a cache, so it is static: it makes the cache's directories
	 * as the constructor does, refusing a link of any kind in the path, and the launch that uses the copy tells its cache
	 * ({@link #keepLibrary}) so that cleanup deletes only the copies no launch uses anymore.
	 *
	 * @param fileName a plain file name, no path
	 * @return the copy's path
	 */
	public static Path storeLibrary(Path gameDir, String fileName, byte[] data) throws IOException {
		if (fileName.isEmpty() || fileName.equals(".") || fileName.equals("..") || fileName.indexOf('/') >= 0
				|| fileName.indexOf('\\') >= 0 || fileName.indexOf('\0') >= 0) {
			throw new IllegalArgumentException("Unsafe library file name " + fileName);
		}
		Path game = gameDir.toAbsolutePath().normalize();
		Files.createDirectories(game);
		Path realGame = game.toRealPath();
		String sha = Hashing.sha256(data);
		Path dir = realGame.resolve(".fabricated").resolve("cache").resolve(LAYOUT_VERSION).resolve(LIBRARIES).resolve(sha);
		createRealDirectories(realGame, dir);
		Path target = dir.resolve(fileName);
		if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || !Hashing.sha256(target).equals(sha)) {
			AtomicFiles.writeAtomically(target, data, dir);
		}
		return target;
	}

	/**
	 * Keeps a library {@link #storeLibrary} stored through this launch's cleanup, as using it does for the cache's other
	 * items: the launch that has FML load it calls this once discovery is done, before {@link #finish}.
	 */
	public void keepLibrary(Path library) {
		Path dir = library.toAbsolutePath().normalize().getParent();
		Path libraries = dir == null ? null : dir.getParent();
		if (libraries == null || !libraries.equals(root.resolve(LIBRARIES)) || !SHA256.matcher(dir.getFileName().toString()).matches()) {
			throw new IllegalArgumentException("Not a library of this cache: " + library);
		}
		lastUsed.put(LIBRARIES + "/" + dir.getFileName(), launch);
	}

	/**
	 * Deletes a folder of {@code gameDir} an older layout left, best effort (CACHE-5). Nothing is deleted when a link is
	 * on the way to it or is the folder itself, and a link inside it is deleted, never what it leads to (FC-7).
	 *
	 * @param parts the folder's path below the game directory, one name each
	 */
	public static void deleteFolder(Path gameDir, String... parts) {
		try {
			Path p = gameDir.toAbsolutePath().normalize().toRealPath();
			for (String part : parts) {
				p = p.resolve(part);
				if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) return;
				if (Files.isSymbolicLink(p) || !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) || leavesItsParent(p)) return;
			}
			deleteQuietly(p);
		} catch (IOException e) {
			// Best effort: tried again next launch.
		}
	}

	/**
	 * Stores a blob derived from known inputs (e.g. a mapping table) under {@code blobs/}. Its name says which inputs
	 * it came from, not what it holds, so the file starts with the SHA-256 of its content for {@link #readBlob}.
	 */
	public Path storeBlob(String fileName, byte[] data) throws IOException {
		requireSafe(fileName, "blob");
		Path target = root.resolve("blobs").resolve(fileName);
		byte[] file = new byte[BLOB_HASH_LENGTH + data.length];
		System.arraycopy(Hashing.sha256Digest().digest(data), 0, file, 0, BLOB_HASH_LENGTH);
		System.arraycopy(data, 0, file, BLOB_HASH_LENGTH, data.length);
		AtomicFiles.writeAtomically(target, file, root.resolve("tmp"));
		lastUsed.put("blobs/" + fileName, launch);
		return target;
	}

	/**
	 * Keeps a blob through this launch's cleanup, as reading it would: for one read only when needed (the mapping table,
	 * PERF-2), which cleanup would otherwise take for unused.
	 */
	public void keepBlob(String fileName) {
		requireSafe(fileName, "blob");
		lastUsed.put("blobs/" + fileName, launch);
	}

	/** Reads a blob stored with {@link #storeBlob}, or empty if absent, damaged (then deleted) or reuse is disabled. */
	public Optional<byte[]> readBlob(String fileName) throws IOException {
		requireSafe(fileName, "blob");
		lastUsed.put("blobs/" + fileName, launch);
		if (!reuse) return Optional.empty();
		Path file = root.resolve("blobs").resolve(fileName);
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
		byte[] bytes = Files.readAllBytes(file);
		if (bytes.length < BLOB_HASH_LENGTH || !blobIntact(bytes)) {
			notes.add("Cache item blobs/" + fileName + " failed verification and will be rebuilt");
			deleteQuietly(file);
			return Optional.empty();
		}
		return Optional.of(Arrays.copyOfRange(bytes, BLOB_HASH_LENGTH, bytes.length));
	}

	/** Whether a blob file's content matches the hash it starts with. */
	private static boolean blobIntact(byte[] file) {
		MessageDigest digest = Hashing.sha256Digest();
		digest.update(file, BLOB_HASH_LENGTH, file.length - BLOB_HASH_LENGTH);
		return MessageDigest.isEqual(digest.digest(), Arrays.copyOf(file, BLOB_HASH_LENGTH));
	}

	/**
	 * SHA-256 of a file, memoised across launches so unchanged mods are not re-hashed. The memo is keyed by path,
	 * size, modification time, creation time and, where the file system has them, change time and file key (inode):
	 * copying a jar over another with its old timestamp kept ({@code cp -p}, a restored backup) still changes the change
	 * time. Windows has neither, so there the creation time tells, which a jar copied in as a new file gets; one
	 * written over the old file in place may keep that file's (FC-5). A file changed with all of them kept, its size
	 * included, isn't seen: the cache trusts its files' metadata as the game trusts the mods folder, rather than read
	 * every translated jar again on each launch.
	 */
	public String sha256(Path file) throws IOException {
		String key = memoKey(file);
		String stamp = stamp(file);
		Memo memo = hashMemo.get(key);
		String sha = memo != null && memo.stamp().equals(stamp) ? memo.sha256() : Hashing.sha256(file);
		hashMemo.put(key, new Memo(stamp, sha, launch));
		return sha;
	}

	/** Records the hash of a file this cache just wrote, so the next launch doesn't hash it again. */
	private void remember(Path file, String sha) throws IOException {
		hashMemo.put(memoKey(file), new Memo(stamp(file), sha, launch));
	}

	private static String memoKey(Path file) {
		return file.toAbsolutePath().normalize().toString();
	}

	/**
	 * What changes when a file does, as {@link #sha256} tells (its size, modification, creation and change times, and file
	 * key): for what is kept from a file across launches without reading it again.
	 */
	public static String stamp(Path file) throws IOException {
		BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
		return attrs.size() + "|" + attrs.lastModifiedTime().toMillis() + "|" + attrs.creationTime().toMillis() + "|" + changeTime(file) + "|" + attrs.fileKey();
	}

	private static Object changeTime(Path file) {
		try {
			return Files.getAttribute(file, "unix:ctime");
		} catch (UnsupportedOperationException | IllegalArgumentException | IOException e) {
			return "";
		}
	}

	/**
	 * Deletes entries, nested jars and blobs that have not been used for {@code maxUnusedLaunches}
	 * launches, then persists the index. Call once per launch after all lookups.
	 */
	public void finish(int maxUnusedLaunches) {
		IndexLock lock = indexLock();
		try {
			// What other launches sharing the game directory recorded since this one read the index (FC-6).
			long saved = readIndex(true);
			cleanAndSave(Math.max(launch, saved), maxUnusedLaunches);
		} finally {
			if (lock != null) lock.close();
		}
	}

	/** The index's lock; closing its channel releases it. */
	private record IndexLock(FileChannel channel, FileLock lock) implements AutoCloseable {
		@Override
		public void close() {
			closeQuietly(channel);
		}
	}

	/**
	 * The lock on the index, or null where the file system has none or another launch held it too long (then this one
	 * goes ahead without it, as before locks).
	 */
	private IndexLock indexLock() {
		FileChannel channel = null;
		try {
			channel = FileChannel.open(root.resolve(INDEX_LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
			long deadline = System.nanoTime() + INDEX_LOCK_WAIT_MS * 1_000_000;
			while (true) {
				FileLock lock = channel.tryLock();
				if (lock != null) return new IndexLock(channel, lock);
				if (System.nanoTime() > deadline) break;
				Thread.sleep(20);
			}
			notes.add("Another launch held the cache index for over " + INDEX_LOCK_WAIT_MS / 1000 + " s; saved it without waiting");
		} catch (IOException | OverlappingFileLockException | UnsupportedOperationException e) {
			// A file system without locks, or this JVM holding it already: as before locks.
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		closeQuietly(channel);
		return null;
	}

	private static void closeQuietly(FileChannel channel) {
		if (channel == null) return;
		try {
			channel.close();
		} catch (IOException e) {
			// Nothing written through it.
		}
	}

	private void cleanAndSave(long savedLaunch, int maxUnusedLaunches) {
		gcDirectory(root.resolve("entries"), "", maxUnusedLaunches);
		gcDirectory(root.resolve("nested"), "nested/", maxUnusedLaunches);
		gcDirectory(root.resolve("blobs"), "blobs/", maxUnusedLaunches);
		gcDirectory(root.resolve(LIBRARIES), LIBRARIES + "/", maxUnusedLaunches);
		// What is left that long unused has no file to clean: a name looked up but never stored (a failed translation).
		// An item cleanup could not delete stays, to be tried again.
		lastUsed.entrySet().removeIf(e -> launch - e.getValue() > maxUnusedLaunches && !stuck.contains(e.getKey()));
		hashMemo.values().removeIf(m -> launch - m.launch() > maxUnusedLaunches);
		nestedIndex.values().removeIf(n -> launch - n.launch() > maxUnusedLaunches);
		try {
			Map<String, Object> index = new LinkedHashMap<>();
			index.put("launch", savedLaunch);
			index.put("lastUsed", new TreeMap<>(lastUsed));
			Map<String, Object> hashes = new TreeMap<>();
			hashMemo.forEach((k, m) -> hashes.put(k, List.of(m.stamp(), m.sha256(), m.launch())));
			index.put("hashes", hashes);
			Map<String, Object> nested = new TreeMap<>();
			nestedIndex.forEach((k, n) -> nested.put(k, List.of(n.sha256(), n.launch())));
			index.put("nested", nested);
			AtomicFiles.writeAtomically(root.resolve(INDEX_FILE), Json.write(index, true).getBytes(StandardCharsets.UTF_8), root.resolve("tmp"));
		} catch (IOException e) {
			notes.add("Could not save cache index: " + e.getMessage());
		}
	}

	private void gcDirectory(Path dir, String prefix, int maxUnused) {
		if (!Files.isDirectory(dir)) return;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
			for (Path p : stream) {
				String name = prefix + p.getFileName();
				Long used = lastUsed.get(name);
				if (used == null) {
					// First time seen by this index (e.g. created before an upgrade): start counting now.
					lastUsed.put(name, launch);
					continue;
				}
				if (launch - used > maxUnused) {
					deleteQuietly(p);
					if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
						// In use (a jar FML has open, on Windows): the item stays, as unused as before, for the next launch.
						stuck.add(name);
						notes.add("Could not remove unused cache item " + name + "; it is tried again next launch");
						continue;
					}
					lastUsed.remove(name);
					notes.add("Removed unused cache item " + name);
				}
			}
		} catch (IOException e) {
			notes.add("Cache cleanup of " + dir + " failed: " + e.getMessage());
		}
	}

	/**
	 * Reads the index into this launch's maps and returns the launch count it saved.
	 *
	 * @param merge whether to keep this launch's own record of an item where it is the newer (when saving)
	 */
	private long readIndex(boolean merge) {
		Path index = root.resolve(INDEX_FILE);
		if (!Files.isRegularFile(index, LinkOption.NOFOLLOW_LINKS)) return 0;
		try {
			// Fabricated's own file, which grows with the number of mods: not held to the cap for mod-supplied JSON.
			Map<String, Object> json = Json.parseObject(Files.readString(index, StandardCharsets.UTF_8), 64 << 20);
			if (json.get("lastUsed") instanceof Map<?, ?> m) {
				for (Map.Entry<?, ?> e : m.entrySet()) {
					if (e.getValue() instanceof Number n) lastUsed.merge(String.valueOf(e.getKey()), n.longValue(), Math::max);
				}
			}
			if (json.get("hashes") instanceof Map<?, ?> h) {
				h.forEach((k, v) -> {
					if (v instanceof List<?> l && l.size() == 3 && l.get(0) instanceof String stamp && l.get(1) instanceof String sha
							&& l.get(2) instanceof Number used) {
						Memo saved = new Memo(stamp, sha, used.longValue());
						hashMemo.merge(String.valueOf(k), saved, (own, other) -> merge && own.launch() >= other.launch() ? own : other);
					}
				});
			}
			if (json.get("nested") instanceof Map<?, ?> n) {
				n.forEach((k, v) -> {
					if (v instanceof List<?> l && l.size() == 2 && l.get(0) instanceof String sha && SAFE_NAME.matcher(sha + ".jar").matches()
							&& l.get(1) instanceof Number used) {
						NestedRef saved = new NestedRef(sha, used.longValue());
						nestedIndex.merge(String.valueOf(k), saved, (own, other) -> merge && own.launch() >= other.launch() ? own : other);
					}
				});
			}
			return json.get("launch") instanceof Number n ? n.longValue() : 0;
		} catch (IOException | JsonException e) {
			notes.add(merge ? "Cache index was unreadable; saved this launch's alone: " + e.getMessage()
					: "Cache index was unreadable and has been reset: " + e.getMessage());
			return 0;
		}
	}

	private void cleanTmp() {
		// Leftovers from a crashed launch. Recent files may belong to another game instance using the same game
		// directory right now (a client and a server started from one folder), so they are left alone.
		long cutoff = System.currentTimeMillis() - 60 * 60 * 1000L;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(root.resolve("tmp"))) {
			for (Path p : stream) {
				if (Files.getLastModifiedTime(p, LinkOption.NOFOLLOW_LINKS).toMillis() < cutoff) deleteQuietly(p);
			}
		} catch (IOException e) {
			notes.add("Could not clean temporary cache files: " + e.getMessage());
		}
	}

	/**
	 * Deletes a file or directory tree, best effort: a leftover is harmless and cleaned next launch. A link inside it,
	 * symbolic or a Windows junction (which Java walks as a directory), is deleted itself, never what it leads to (FC-7).
	 */
	static void deleteQuietly(Path path) {
		if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
		try {
			Files.walkFileTree(path, new SimpleFileVisitor<>() {
				@Override
				public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
					if (!attrs.isOther() && !leavesItsParent(dir)) return FileVisitResult.CONTINUE;
					Files.delete(dir);
					return FileVisitResult.SKIP_SUBTREE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
					Files.delete(file);
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFileFailed(Path file, IOException e) {
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
					Files.delete(dir);
					return FileVisitResult.CONTINUE;
				}
			});
		} catch (IOException ignored) {
			// Best effort, as above.
		}
	}
}
