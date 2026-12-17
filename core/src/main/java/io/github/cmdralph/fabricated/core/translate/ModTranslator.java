package io.github.cmdralph.fabricated.core.translate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Semaphore;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.stream.Collectors;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricated.core.accesswidener.AccessTransformerConverter;
import io.github.cmdralph.fabricated.core.accesswidener.AccessWidenerException;
import io.github.cmdralph.fabricated.core.accesswidener.AccessWidenerFile;
import io.github.cmdralph.fabricated.core.accesswidener.AccessWidenerFile.InjectedInterface;
import io.github.cmdralph.fabricated.core.accesswidener.AccessWidenerParser;
import io.github.cmdralph.fabricated.core.archive.ArchiveException;
import io.github.cmdralph.fabricated.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricated.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricated.core.archive.Hashing;
import io.github.cmdralph.fabricated.core.archive.SafeArchive;
import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.bytecode.EnvironmentStripper;
import io.github.cmdralph.fabricated.core.bytecode.SeamConflicts;
import io.github.cmdralph.fabricated.core.cache.TranslationCache;
import io.github.cmdralph.fabricated.core.config.FabricatedConfig.ModOverride;
import io.github.cmdralph.fabricated.core.json.Json;
import io.github.cmdralph.fabricated.core.json.JsonException;
import io.github.cmdralph.fabricated.core.metadata.ModIds;
import io.github.cmdralph.fabricated.core.metadata.FabricModMetadata;
import io.github.cmdralph.fabricated.core.metadata.FabricModMetadata.EntrypointSpec;
import io.github.cmdralph.fabricated.core.metadata.FabricModMetadata.MixinEntry;
import io.github.cmdralph.fabricated.core.mixin.MixinConfigFile;
import io.github.cmdralph.fabricated.core.mixin.InvokerBridge;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding.Severity;
import io.github.cmdralph.fabricated.core.mixin.Refmap;
import io.github.cmdralph.fabricated.core.remap.GameMethods;
import io.github.cmdralph.fabricated.core.remap.JarRemapper;
import io.github.cmdralph.fabricated.core.remap.MappingException;
import io.github.cmdralph.fabricated.core.remap.MappingTable;
import io.github.cmdralph.fabricated.core.remap.Supertypes;
import io.github.cmdralph.fabricated.core.remap.TokenRemapper;
import io.github.cmdralph.fabricated.core.resolve.Candidate;
import io.github.cmdralph.fabricated.core.translate.TranslationEnvironment.Namespace;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.metadata.CustomValue;

/**
 * Translates one Fabric mod into the files NeoForge loads. Deterministic, cached, and bytes-only: no
 * mod code is loaded or run.
 */
public final class ModTranslator {
	/** The overlay's file name in a mod's cache entry. */
	static String overlay(String neoId) {
		return neoId + "-overlay.jar";
	}

	/**
	 * The mod's own jar as translated (remapped, or with translation's rewrites of its files) in its cache entry: named
	 * after the mod, as the platform's logs name a mod file by its first jar's name.
	 */
	static String remapped(String neoId) {
		return neoId + ".jar";
	}

	public static final String AT_PATH = "META-INF/accesstransformer.cfg";
	static final String PACK_METADATA = "pack.mcmeta";
	/** The key NeoForge reads a data file's or entry's conditions from; Fabric reads none there. */
	private static final String NEOFORGE_CONDITIONS = "neoforge:conditions";
	private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
	/**
	 * A NeoForge biome or structure modifier, or a Forge biome modifier, which that loader applies from any jar and Fabric
	 * never reads (MODIFIER-1, MODIFIER-2): NeoForge's folders, and Forge's, which Forge 47 to 67 read alike (a registry
	 * outside {@code minecraft}'s namespace in a folder named for it). Each loader reads only its own. Forge's structure
	 * modifiers stay: Forge's one structure modifier that changes nothing, {@code forge:none}, decodes to one shared
	 * instance, which a registry refuses under a second name (MODIFIER-3).
	 */
	private static final Pattern PLATFORM_MODIFIER = Pattern.compile("(^|.*/)data/[^/]+/(neoforge/biome_modifier|neoforge/structure_modifier|forge/biome_modifier)/.+\\.json");
	/**
	 * Modifiers of NeoForge's that change nothing, to turn one off with: features added to no biome, spawns cleared from
	 * no structure. NeoForge's own {@code neoforge:none} is gone from 26.x's biome modifiers and 26.3's structure modifiers.
	 */
	private static final byte[] NO_BIOME_MODIFIER = "{\"type\": \"neoforge:add_features\", \"biomes\": [], \"features\": [], \"step\": \"vegetal_decoration\"}\n"
			.getBytes(StandardCharsets.UTF_8);
	private static final byte[] NO_STRUCTURE_MODIFIER = "{\"type\": \"neoforge:clear_spawns\", \"structures\": []}\n".getBytes(StandardCharsets.UTF_8);
	/**
	 * Forge's, the same: features added to no biome, a new modifier each file, which Forge 47 to 67 decode alike. Not
	 * {@code forge:none}, whose one instance a registry refuses under a second name (MODIFIER-3).
	 */
	private static final byte[] NO_FORGE_BIOME_MODIFIER = "{\"type\": \"forge:add_features\", \"biomes\": [], \"features\": [], \"step\": \"vegetal_decoration\"}\n"
			.getBytes(StandardCharsets.UTF_8);
	/** NeoForge's global loot modifiers: on 1.21.11 those its list (below) names, on 26.x every file. */
	private static final Pattern LOOT_MODIFIER = Pattern.compile("(^|.*/)data/[^/]+/loot_modifiers/.+\\.json");
	private static final String LOOT_MODIFIER_LIST = "data/neoforge/loot_modifiers/global_loot_modifiers.json";
	/**
	 * A data file NeoForge skips, on every version: its condition, {@code neoforge:never}, holds on none (read in NeoForge's
	 * {@code SimpleJsonResourceReloadListener} patch, 1.21.11 to 26.3, which logs a skipped file at debug level).
	 */
	private static final byte[] NO_LOOT_MODIFIER = "{\"neoforge:conditions\": [{\"type\": \"neoforge:never\"}]}\n".getBytes(StandardCharsets.UTF_8);
	/**
	 * The list 1.21.11 reads every modifier it names from (its {@code LootModifierManager}, not through the conditions,
	 * and taking a name the scan skipped as a file without data): naming none, layered over the other packs' lists. 26.x
	 * reads it as a modifier of its own, which the condition skips.
	 */
	private static final byte[] NO_LOOT_MODIFIER_LIST = "{\"neoforge:conditions\": [{\"type\": \"neoforge:never\"}], \"replace\": false, \"entries\": []}\n"
			.getBytes(StandardCharsets.UTF_8);
	private static final Pattern INTERMEDIARY_CLASS = Pattern.compile("net/minecraft/class_\\d+(\\$.*)?");

	/** Heap a translation may count on, in MiB: a quarter of the maximum, shared by all translations at once. */
	private static final int MEMORY_MIB = (int) Math.max(64, Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 4 / (1 << 20)));
	private static final Semaphore MEMORY = new Semaphore(MEMORY_MIB);

	private final TranslationEnvironment env;
	private final TranslationCache cache;
	private final io.github.cmdralph.fabricated.core.archive.ArchiveLimits limits;
	private final PlatformRenames renames;
	private final PlatformStatics statics;
	private final ShadedLibraries shaded;
	private final RetypedFields retyped;
	private final PrivateFieldReads privateReads;
	/** Whether the mod's own additions of mixin configs need Mixin's default environment given (LOADER-6). */
	private final boolean addedConfigsNeedEnvironment;

	public ModTranslator(TranslationEnvironment env, TranslationCache cache, io.github.cmdralph.fabricated.core.archive.ArchiveLimits limits) {
		this.env = env;
		this.cache = cache;
		this.limits = limits;
		this.renames = PlatformRenames.of(env.untransformable(), env.game(), env.descriptor().replacedMods(env.minecraftVersion()).containsKey("forgeconfigapiport"));
		this.statics = new PlatformStatics(env.untransformable());
		this.shaded = new ShadedLibraries(env.untransformable());
		this.retyped = RetypedFields.of(env.game());
		this.privateReads = PrivateFieldReads.of(env.game(), env.descriptor().privateFields(), env.bridgedFields());
		this.addedConfigsNeedEnvironment = MixinCompat.addedConfigsWithoutEnvironment(env.runtimeMixinVersion());
	}

	/** The intermediary table: the first translation of a launch loads it (PERF-2). */
	private MappingTable mappings() throws TranslationException {
		try {
			return env.mappings().table();
		} catch (MappingException e) {
			throw new TranslationException("The mappings to Minecraft's names could not be loaded: " + e.getMessage(), "Reinstall "
					+ env.descriptor().loaderName() + " with its installer (it leaves the mapping files among the libraries), or set \"mojangMappingsPath\" in config/fabricated.json.");
		}
	}

	/**
	 * @param plannedSkips the entries of {@code override}'s {@code skipMixins} that come from Fabricated's Fabric API plan:
	 *                     made for one Fabric API version, so one naming no mixin of another version isn't reported
	 * @param loadAfter    NeoForge ids this mod should load after (its dependencies that are present)
	 */
	public TranslatedMod translate(Candidate candidate, ModOverride override, Set<String> plannedSkips, List<String> loadAfter) throws TranslationException {
		String neoId = ModIds.toNeoForgeId(candidate.id());
		if (ModIds.RESERVED.contains(neoId)) {
			throw new TranslationException("Mod id '" + candidate.id() + "' cannot be used on " + env.descriptor().loaderName(), "Report this to the mod author.");
		}
		List<String> after = loadAfter.stream().sorted().distinct().toList();
		String key = Hashing.sha256(String.join("|", candidate.sha256(), env.minecraftVersion(), env.neoForgeVersion(),
				env.side(), env.fabricatedBuild(), Integer.toString(TranslationEnvironment.TRANSLATION_SCHEMA),
				// A mod built for a newer Java is refused on an older one (JAVA-1).
				"java " + Runtime.version().feature(),
				env.mappingsHash(), env.runtimeMixinVersion(), String.valueOf(env.mixinExtrasVersion()), override.fingerprint(), String.join(",", after),
				// Not only the jar's: a config a containing mod declares may come with it.
				candidate.metadata().mixins().toString(), env.unsupportedPackages().toString(),
				// Pre-flight reads vanilla's code where it was found (VANILLA-1).
				env.vanilla() == ClassBytesSource.EMPTY ? "no vanilla" : "vanilla",
				// The classes whose seams native mods' mixins keep from being put back (SEAM-1).
				SeamConflicts.key(env.seamsKept())));
		String entryName = TranslationCache.entryName(neoId, key);

		Optional<TranslationCache.Entry> hit = env.namespace() == Namespace.INTERMEDIARY
				? cache.lookup(entryName, overlay(neoId), remapped(neoId)) : cache.lookup(entryName, overlay(neoId));
		TranslatedMod cached = hit.isPresent() && installedUnchanged(hit.get()) ? fromCache(candidate, neoId, hit.get()) : null;
		if (cached != null) return cached;

		// Translating holds a mod's files several times over (entries, remapped jar, cache copy); mods are translated in
		// parallel, so large ones take turns instead of exhausting the heap together.
		int permits = memoryPermits(candidate.path());
		MEMORY.acquireUninterruptibly(permits);
		try {
			long start = System.nanoTime();
			try (SafeArchive archive = SafeArchive.open(candidate.path(), limits)) {
				Map<String, byte[]> remapped = null;
				List<String> notes = new ArrayList<>();
				TokenRemapper tokens = null;
				MappingTable table = null;
				if (env.namespace() == Namespace.INTERMEDIARY) {
					table = mappings();
					tokens = new TokenRemapper(table);
					Set<String> refmaps = collectRefmapPaths(candidate.metadata(), archive);
					// The game's classes, which the mod's may inherit from (CORPUS-86).
					Supertypes game = env.game() == null ? Supertypes.NONE : Supertypes.ofRuntime(env.game()::supertypes, table);
					// And their methods' order, which a mixin's selector by a name alone picks from (PLAIN-2).
					GameMethods methods = env.game() == null ? GameMethods.NONE : GameMethods.ofClasses(env.game()::readNode);
					JarRemapper.Result result = new JarRemapper(table, game, methods).remap(archive, refmaps);
					remapped = result.files();
					if (!result.strippedSignatureFiles().isEmpty()) {
						notes.add("Removed jar signature files (signatures cannot survive remapping): " + result.strippedSignatureFiles());
					}
					notes.addAll(result.leftOutMembers());
				}
				Map<String, byte[]> view = remapped;
				// Mixin classes and configs are read several times; reading an entry again would count against the
				// archive's decompression limit again.
				Map<String, byte[]> read = new HashMap<>();
				FileView files = view != null ? view::get : name -> {
					byte[] data = read.get(name);
					if (data == null && !read.containsKey(name)) read.put(name, data = archive.read(name));
					return data;
				};

				Map<String, byte[]> overlay = new TreeMap<>();
				List<PreflightFinding> findings = new ArrayList<>();
				Map<String, String> installedClasses = new TreeMap<>();
				List<EnumExtensions.Entry> enumEntries = new ArrayList<>();
				Set<String> enumTargets = new HashSet<>();
				Set<DefaultBridge> bridges = new LinkedHashSet<>();
				ClassLookup lookup = new ClassLookup(name -> overlay.containsKey(name) ? overlay.get(name) : files.read(name));
				Function<String, ClassNode> classes = lookup::node;
				Set<String> widened = new TreeSet<>();
				// The game classes its mixins target that have vanilla methods put back as they load (SEAM-1).
				Set<String> seams = new TreeSet<>();
				// The bridges game classes declare as they load for its invokers (LEAVE-6), and every invoker pointed at a bridge.
				Map<InvokerBridge, List<String>> invokers = new LinkedHashMap<>();
				Map<String, String> pointed = new LinkedHashMap<>();
				// Fields the platform retyped, as the mod's classes and mixins reach them (CORPUS-33); before pre-flight,
				// which then sees the mod's accessors of them as they will load.
				if (!retyped.isEmpty()) {
					notes.addAll(retyped.apply(remapped != null ? remapped : overlay, remapped != null ? remapped.keySet() : archive.classEntryNames(),
							collectRefmapPaths(candidate.metadata(), archive), files));
				}
				// Reads of the fields the platform keeps private, through its getters (CORPUS-64), and of those it retyped,
				// through Fabricated's bridges (CORPUS-107).
				if (!privateReads.isEmpty()) {
					notes.addAll(privateReads.apply(remapped != null ? remapped : overlay, remapped != null ? remapped.keySet() : archive.classEntryNames(), files));
				}
				Collection<String> classEntries = remapped != null ? remapped.keySet() : archive.classEntryNames();
				// Fabric ASM's enum additions, as enum mixins of a config of their own (CORPUS-80).
				List<MixinEntry> generatedConfigs = earlyRisers(candidate, files, classEntries, overlay, classes, findings,
						table != null ? table::mapClass : UnaryOperator.identity());
				String newerEntrypoint = newerJavaEntrypoint(candidate.metadata(), files);
				if (newerEntrypoint != null) throw newerJava("its entrypoint " + newerEntrypoint);
				List<ModsTomlWriter.MixinConfigSpec> mixinSpecs = processMixins(candidate, override, plannedSkips, files, classEntries, overlay, findings,
						installedClasses, enumEntries, enumTargets, lookup, bridges, notes, widened, seams, invokers, pointed, generatedConfigs);
				if (!enumEntries.isEmpty()) overlay.put(EnumExtensions.PATH, EnumExtensions.json(enumEntries).getBytes(StandardCharsets.UTF_8));

				// The mod's own files translation rewrites (not the ones it adds).
				Set<String> rewritten = new TreeSet<>();
				int conditioned = 0;
				int modifiers = 0;
				int lootModifiers = 0;
				// Porting Lib reads global loot modifiers on Fabric, from the same folder: its mods keep theirs. Only where the
				// platform reads them as NeoForge does (CORPUS-98).
				boolean lootModifiersOff = env.descriptor().readsNeoForgeLootModifiers() && candidate.metadata().getDependencies().stream()
						.noneMatch(d -> d.getKind().isPositive() && d.getModId().startsWith("porting_lib"));
				for (String name : view != null ? view.keySet() : archive.entryNames()) {
					// The mod's own pack.mcmeta, and its built-in packs' (resourcepacks/<name>/pack.mcmeta, Tectonic's, PACK-4).
					if (name.equals(PACK_METADATA) || name.endsWith("/" + PACK_METADATA)) {
						byte[] packMetadata = files.read(name);
						byte[] fabricPackMetadata = packMetadata == null ? null : withoutNeoForgeSections(packMetadata);
						if (fabricPackMetadata == null) continue;
						overlay.put(name, fabricPackMetadata);
						rewritten.add(name);
						notes.add("Its " + name + " has sections for NeoForge (its NeoForge build's), which Fabric ignores; left out");
						continue;
					}
					if (!name.endsWith(".json") || !name.startsWith("data/") && !name.contains("/data/")) continue;
					// Its NeoForge or Forge build's biome and structure modifiers would add, on that loader, what its Fabric
					// code adds too (YUNG's Extras' desert decorations, twice in a Biomes O' Plenty desert: a feature order
					// cycle). A jar Forge loads as its own mod, a multi-loader jar among them, isn't translated.
					Matcher modifier = PLATFORM_MODIFIER.matcher(name);
					if (modifier.matches()) {
						overlay.put(name, switch (modifier.group(2)) {
							case "forge/biome_modifier" -> NO_FORGE_BIOME_MODIFIER;
							case "neoforge/biome_modifier" -> NO_BIOME_MODIFIER;
							default -> NO_STRUCTURE_MODIFIER;
						});
						rewritten.add(name);
						modifiers++;
						continue;
					}
					// CORPUS-23: so are its NeoForge build's global loot modifiers, which NeoForge reads from any jar. Fabric reads
					// none (Artifacts' types, which only its NeoForge build registers, failed to decode on every NeoForge version).
					if (lootModifiersOff && LOOT_MODIFIER.matcher(name).matches()) {
						overlay.put(name, name.endsWith(LOOT_MODIFIER_LIST) ? NO_LOOT_MODIFIER_LIST : NO_LOOT_MODIFIER);
						rewritten.add(name);
						lootModifiers++;
						continue;
					}
					byte[] data = view != null ? view.get(name) : archive.read(name);
					byte[] fabricData = data == null ? null : withoutNeoForgeConditions(data);
					if (fabricData == null) continue;
					overlay.put(name, fabricData);
					rewritten.add(name);
					conditioned++;
				}
				if (conditioned > 0) {
					notes.add(conditioned + " data file(s) have conditions for NeoForge (its NeoForge build's), which Fabric ignores; left out");
				}
				if (modifiers > 0) {
					notes.add(modifiers + " NeoForge or Forge biome or structure modifier(s) (its build's for that loader), which Fabric ignores; turned off");
				}
				if (lootModifiers > 0) {
					notes.add(lootModifiers + " NeoForge global loot modifier file(s) (its NeoForge build's), which Fabric ignores; turned off");
				}

				List<InjectedInterface> injections = List.of();
				int atLines = 0;
				String tweakerPath = candidate.metadata().classTweaker();
				if (tweakerPath != null) {
					byte[] data = files.read(tweakerPath);
					if (data == null) {
						notes.add("Access widener " + tweakerPath + " declared in fabric.mod.json is missing; ignored");
					} else {
						String text = new String(data, StandardCharsets.UTF_8);
						AccessWidenerFile parsed = AccessWidenerParser.parse(tokens != null ? tokens.remap(text) : text);
						// The members its text's remapping can't name without their owner (CORPUS-130, REMAP-7).
						if (table != null) {
							parsed = withOwnersMembers(parsed, AccessWidenerParser.parse(text), table,
									env.game() == null ? Supertypes.NONE : Supertypes.ofRuntime(env.game()::supertypes, table));
						}
						checkNamespace(parsed.namespace(), candidate);
						checkEnumExtensions(parsed, candidate, enumEntries, enumTargets);
						AccessTransformerConverter.Result at = AccessTransformerConverter.convert(parsed, env.game(),
								env.descriptor().privateFields(), env.descriptor().loaderName());
						notes.addAll(at.warnings());
						injections = at.injectedInterfaces();
						atLines = at.lineCount();
						if (!at.isEmpty()) overlay.put(AT_PATH, at.accessTransformer().getBytes(StandardCharsets.UTF_8));
					}
				}
				// The game methods pre-flight's repairs made the mod's accessors use, made public (ACC-1).
				if (!widened.isEmpty()) {
					byte[] existing = overlay.get(AT_PATH);
					String text = (existing == null ? "# Generated by Fabricated. Do not edit.\n" : new String(existing, StandardCharsets.UTF_8))
							+ String.join("\n", widened) + "\n";
					overlay.put(AT_PATH, text.getBytes(StandardCharsets.UTF_8));
					atLines += widened.size();
				}

				// The game methods the mod's classes override that the platform made final, made overridable at class load (FINAL-2).
				Set<String> overridable = platformFinals(remapped != null ? remapped.keySet() : archive.classEntryNames(), files, env.game(),
						env.vanilla(), env.descriptor().loaderName(), notes);

				for (InjectedInterface ii : injections) {
					addBridges(DefaultBridge.of(ii.target(), List.of(ii.interfaceName()), lookup::outline), List.of(ii.interfaceName()), bridges, notes);
				}

				int renamed = remapped != null ? applyRenames(overlay, remapped, remapped.keySet(), files, notes)
						: applyRenames(overlay, overlay, archive.classEntryNames(), archive::read, notes);
				if (renamed > 0) notes.add(renamed + " class(es) use NeoForge members as Forge Config API Port's copy of NeoForge declares them; the references are adapted to NeoForge's own");
				// Last, on the classes as they will load: the members Fabric's @Environment reserves for the other side (ENV-1).
				stripEnvironment(overlay, remapped, remapped != null ? remapped.keySet() : archive.classEntryNames(), files,
						env.clientSide() ? EnvType.CLIENT : EnvType.SERVER);
				Set<String> environmentClasses = Set.of();

				FabricModMetadata md = candidate.metadata();
				ModsTomlWriter.Spec spec = new ModsTomlWriter.Spec(neoId, md.getVersion().getFriendlyString(), md.getName(),
						md.getDescription(), List.copyOf(md.getAuthors()), List.copyOf(md.getContributors()),
						List.copyOf(md.getLicense()), url(md.getContact().get("homepage").orElse(null), "homepage", notes),
						url(md.getContact().get("issues").orElse(null), "issues", notes), md.getIconPath(256).filter(archive::contains).orElse(null), mixinSpecs,
						overlay.containsKey(AT_PATH), overlay.containsKey(EnumExtensions.PATH), after, modProperties(md, notes), options(md));
				overlay.put(env.descriptor().path(), env.descriptor().write(spec).getBytes(StandardCharsets.UTF_8));
				overlay.put("META-INF/MANIFEST.MF", overlayManifest(neoId, env.descriptor().manifestAttributes(spec)));
				byte[] packMetadata = env.descriptor().packMetadata(spec);
				if (packMetadata != null && !overlay.containsKey(PACK_METADATA) && !archive.contains(PACK_METADATA)) overlay.put(PACK_METADATA, packMetadata);

				// The mod's jar holds those rewrites too: other mods read its files through its container's root paths
				// (Forgified Fabric API's resource loader, PROVIDER-3) and must see what NeoForge does. Unremapped, that's a
				// copy, made only for the mods whose files translation rewrites.
				Map<String, byte[]> ownJar = remapped;
				if (!rewritten.isEmpty()) {
					if (ownJar == null) ownJar = JarRemapper.unsignedCopy(archive);
					for (String name : rewritten) ownJar.put(name, overlay.get(name));
				}
				Map<String, byte[]> outputs = new LinkedHashMap<>();
				outputs.put(overlay(neoId), jarBytes(overlay));
				if (ownJar != null) outputs.put(remapped(neoId), jarBytes(ownJar));

				long millis = (System.nanoTime() - start) / 1_000_000;
				Map<String, Object> meta = new LinkedHashMap<>();
				meta.put("modId", candidate.id());
				meta.put("version", md.getVersion().getFriendlyString());
				meta.put("source", candidate.origin());
				meta.put("sourceSha256", candidate.sha256());
				meta.put("minecraft", env.minecraftVersion());
				meta.put("neoforge", env.neoForgeVersion());
				meta.put("side", env.side());
				meta.put("millis", millis);
				meta.put("accessTransformers", atLines);
				meta.put("notes", notes);
				meta.put("findings", findings.stream().map(ModTranslator::findingToJson).toList());
				meta.put("injectedInterfaces", injections.stream().map(ModTranslator::injectionToJson).toList());
				meta.put("defaultBridges", bridges.stream().map(ModTranslator::bridgeToJson).toList());
				meta.put("environmentClasses", List.copyOf(environmentClasses));
				meta.put("overridableMethods", List.copyOf(overridable));
				meta.put("restoredSeams", List.copyOf(seams));
				meta.put("invokerBridges", invokers.entrySet().stream().map(e -> invokerBridgeToJson(e.getKey(), e.getValue())).toList());
				meta.put("pointedInvokers", pointedToJson(pointed, invokers));
				meta.put("installedClasses", installedClasses);
				TranslationCache.Entry entry = cache.store(entryName, outputs, meta);
				Path jar = ownJar != null ? entry.file(remapped(neoId)) : candidate.path();
				return new TranslatedMod(candidate, neoId, jar, entry.file(overlay(neoId)), List.copyOf(findings), atLines,
						List.copyOf(notes), injections, List.copyOf(bridges), environmentClasses, overridable, Set.copyOf(seams),
						Collections.unmodifiableMap(invokers), false, millis);
			} catch (ArchiveException e) {
				throw new TranslationException("The jar is unsafe or corrupt: " + e.getMessage(), "Re-download the mod from its official page.");
			} catch (MappingException e) {
				throw new TranslationException("Remapping failed: " + e.getMessage(), "The mod may use bytecode Fabricated cannot process; report it.", List.of(), e);
			} catch (AccessWidenerException e) {
				throw new TranslationException("Invalid access widener: " + e.getMessage(), "Report this to the mod author.");
			} catch (IOException e) {
				throw new TranslationException("I/O error while translating: " + e.getMessage(), "Check disk space and permissions of the game directory.", List.of(), e);
			}
		} finally {
			MEMORY.release(permits);
		}
	}

	/**
	 * A translation's share of {@link #MEMORY}, never more than all of it. Remapping (1.21.11) holds a jar's entries
	 * uncompressed about four times over (the entries, the output buffer as it grows, and its copy), so it is sized
	 * from the uncompressed total: a jar of data that compresses well (data packs' JSON, 10 to 20 times) would get a
	 * fraction of what it uses from the compressed size. Otherwise about ten times the compressed jar.
	 */
	private int memoryPermits(Path jar) {
		long bytes;
		try {
			if (env.namespace() == Namespace.INTERMEDIARY) {
				try (SafeArchive archive = SafeArchive.open(jar, limits)) {
					bytes = 4 * Math.max(archive.declaredUncompressedSize(), Files.size(jar));
				}
			} else {
				bytes = 10 * Files.size(jar);
			}
		} catch (IOException e) {
			bytes = 0; // the translation reports it
		}
		return (int) Math.max(1, Math.min(MEMORY_MIB, bytes / (1 << 20)));
	}

	/**
	 * Leaves out the members and interfaces of the mod's classes that Fabric's {@code @Environment} annotations reserve for
	 * the other side, as Fabric Loader does as it loads them (ENV-1): from each class as it will load, the overlay's copy
	 * where translation rewrote it, else the remapped jar's or, unremapped, the jar's (into the overlay). A translation is
	 * for one side. Done at class load, the stripping cost Cobblemon's client its initializer on NeoForge 21.1 (CORPUS-59):
	 * ModLauncher computes anew the frames of every class a transformer takes, which loads the classes the frames name, and
	 * Cobblemon's cooking pot screen names JEI's runtime, which isn't installed. Only members and interfaces go, so the
	 * class's own frames stay valid and are kept as they are.
	 *
	 * @param remapped the remapped jar's entries, or {@code null} when the jar is used as it is
	 */
	private static void stripEnvironment(Map<String, byte[]> overlay, Map<String, byte[]> remapped, Collection<String> entries,
			FileView files, EnvType side) throws ArchiveException {
		for (String name : List.copyOf(entries)) {
			if (!name.endsWith(".class") || name.startsWith("META-INF/")) continue;
			if (overlay.containsKey(name)) {
				byte[] stripped = stripped(overlay.get(name), side);
				if (stripped != null) overlay.put(name, stripped);
			}
			if (remapped != null) {
				byte[] stripped = stripped(remapped.get(name), side);
				if (stripped != null) remapped.put(name, stripped);
			} else if (!overlay.containsKey(name)) {
				byte[] stripped = stripped(files.read(name), side);
				if (stripped != null) overlay.put(name, stripped);
			}
		}
	}

	/** The class without the other side's members and interfaces, its frames as they were; {@code null} if it keeps them all. */
	private static byte[] stripped(byte[] data, EnvType side) {
		if (data == null || !EnvironmentStripper.mayNeedStripping(data)) return null;
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, 0);
		if (!EnvironmentStripper.strip(node, side)) return null;
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}

	/**
	 * The game methods the mod's classes override where the platform's class declares them final and vanilla's doesn't
	 * (the class's internal name, a space, the method's name and descriptor), with a note for each (FINAL-1). On Fabric
	 * the game is vanilla's: Forge 47 makes {@code Ingredient.toNetwork} final, which Fabric API's recipe API overrides in
	 * its {@code CustomIngredientImpl}, and loading that class failed (IncompatibleClassChangeError), with every custom
	 * ingredient. Class loading removes the {@code final} (FINAL-2): an access transformer line can't, as Forge 47's own
	 * access transformer adds it, and the engine refuses one file's {@code -f} next to another's {@code +f}. A method
	 * final in vanilla too is left as it is, as is every method where vanilla's code isn't at hand.
	 */
	static Set<String> platformFinals(Collection<String> entries, FileView files, ClassIndex game, ClassBytesSource vanilla, String loader,
			List<String> notes) throws ArchiveException {
		if (game == null || vanilla == ClassBytesSource.EMPTY) return Set.of();
		Map<String, String> supers = new HashMap<>();
		Map<String, List<String>> overridable = new LinkedHashMap<>();
		for (String name : entries) {
			if (!name.endsWith(".class") || name.startsWith("META-INF/")) continue;
			byte[] data = files.read(name);
			if (data == null) continue;
			ClassReader reader = new ClassReader(data);
			String internal = reader.getClassName();
			supers.put(internal, reader.getSuperName());
			List<String> methods = new ArrayList<>();
			reader.accept(new ClassVisitor(Opcodes.ASM9) {
				@Override
				public MethodVisitor visitMethod(int access, String methodName, String descriptor, String signature, String[] exceptions) {
					if ((access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && !methodName.startsWith("<")) methods.add(methodName + descriptor);
					return null;
				}
			}, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			if (!methods.isEmpty()) overridable.put(internal, methods);
		}
		Set<String> lines = new TreeSet<>();
		for (Map.Entry<String, List<String>> e : overridable.entrySet()) {
			for (String method : e.getValue()) {
				String owner = supers.get(e.getKey());
				// Up through the mod's own classes to the game's, then through the game's to the first declaring the method.
				while (owner != null && supers.containsKey(owner)) owner = supers.get(owner);
				while (owner != null) {
					ClassIndex.ClassInfo info = game.get(owner);
					if (info == null) break;
					Integer access = info.methodAccess(method);
					if (access != null) {
						if ((access & Opcodes.ACC_FINAL) != 0 && (access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && !finalInVanilla(vanilla, owner, method)) {
							if (lines.add(owner + " " + method)) {
								notes.add(e.getKey().replace('/', '.') + " overrides " + owner.replace('/', '.') + "." + method.substring(0, method.indexOf('('))
										+ ", which " + loader + " declares final and vanilla doesn't; made overridable at class load");
							}
						}
						break;
					}
					owner = info.superName();
				}
			}
		}
		return lines;
	}

	/** Whether vanilla's class declares the method final, or doesn't declare it (nothing tells it isn't final there). */
	private static boolean finalInVanilla(ClassBytesSource vanilla, String owner, String method) {
		ClassNode node = vanilla.readNode(owner, ClassReader.SKIP_CODE);
		if (node == null) return true;
		for (MethodNode m : node.methods) {
			if ((m.name + m.desc).equals(method)) return (m.access & Opcodes.ACC_FINAL) != 0;
		}
		return true;
	}

	/**
	 * Puts into {@code classes}, or into the overlay where it holds the class (its copy is the one that loads), the mod's
	 * classes that use members NeoForge renamed (see {@link PlatformRenames}), with the references renamed, or call a
	 * constructor the platform replaced with one taking a name too, with the platform's called (noted), those calling a
	 * loader's methods the platform made static through its accessor, with the calls made static ({@link PlatformStatics},
	 * noted), those reading resources through a class, with the reads made to look beyond the mod's module as on Fabric
	 * ({@link ResourceLookups}), those naming the libraries Fabric's Mixin carries where the running Mixin doesn't, with the
	 * game's own named ({@link ShadedLibraries}, noted), and those adding mixin configs to a Mixin that gives them no
	 * environment, with the default one given ({@link AddedMixinConfigs}, noted); returns how many used renamed members.
	 */
	private int applyRenames(Map<String, byte[]> overlay, Map<String, byte[]> classes, Collection<String> entries, FileView files, List<String> notes)
			throws ArchiveException {
		int count = 0;
		for (String name : List.copyOf(entries)) {
			if (!name.endsWith(".class") || name.startsWith("META-INF/")) continue;
			Map<String, byte[]> target = overlay.containsKey(name) ? overlay : classes;
			byte[] data = target.containsKey(name) ? target.get(name) : files.read(name);
			if (data == null) continue;
			Set<String> constructors = new TreeSet<>();
			byte[] renamed = renames.apply(data, constructors);
			if (!constructors.isEmpty()) {
				notes.add(binaryName(name) + " calls vanilla's constructor of "
						+ String.join(", ", constructors) + ", which " + env.descriptor().loaderName() + " replaced with one taking a name too; the calls"
						+ " give it none, as " + env.descriptor().loaderName() + "'s builder does (LOOT-3)");
			} else if (renamed != null) {
				count++;
			}
			byte[] made = statics.apply(renamed != null ? renamed : data);
			if (made != null) {
				notes.add(binaryName(name) + " calls methods of " + env.descriptor().loaderName()
						+ "'s loader through an accessor that is private here, where they are static; the calls are made static");
				renamed = made;
			}
			byte[] adapted = ResourceLookups.apply(renamed != null ? renamed : data);
			if (adapted != null) renamed = adapted;
			byte[] unshaded = shaded.apply(renamed != null ? renamed : data);
			if (unshaded != null) {
				notes.add(binaryName(name) + " names the libraries Fabric's Mixin carries in its"
						+ " own package (" + ShadedLibraries.SHADED.replace('/', '.') + "), which " + env.descriptor().loaderName() + "'s Mixin doesn't;"
						+ " the references name the game's own (LIB-3)");
				renamed = unshaded;
			}
			byte[] configured = addedConfigsNeedEnvironment ? AddedMixinConfigs.withEnvironment(renamed != null ? renamed : data) : null;
			if (configured != null) {
				notes.add(binaryName(name) + " adds mixin configs to Mixin by their names"
						+ " alone, which " + env.descriptor().loaderName() + "'s Mixin gives no environment; the calls give the default one, as"
						+ " Fabric's Mixin does (LOADER-6)");
				renamed = configured;
			}
			if (renamed != null) target.put(name, renamed);
		}
		return count;
	}

	/** A class file's entry name ({@code a/b/C.class}) as the class's binary name ({@code a.b.C}). */
	private static String binaryName(String classFile) {
		return classFile.substring(0, classFile.length() - ".class".length()).replace('/', '.');
	}

	/** Reads an entry of the mod being translated (remapped when applicable). */
	@FunctionalInterface
	interface FileView {
		byte[] read(String name) throws ArchiveException;
	}

	/**
	 * @param installedClasses receives the installed classes pre-flight read, with their fingerprints
	 * @param enumTargets      receives the enums the mod's enum mixins that apply on this side add constants to
	 * @param widened          receives the access transformer lines pre-flight's repairs need
	 */
	private List<ModsTomlWriter.MixinConfigSpec> processMixins(Candidate candidate, ModOverride override, Set<String> plannedSkips, FileView files,
			Collection<String> entries, Map<String, byte[]> overlay, List<PreflightFinding> findings, Map<String, String> installedClasses,
			List<EnumExtensions.Entry> enumEntries, Set<String> enumTargets, ClassLookup lookup, Set<DefaultBridge> bridges,
			List<String> notes, Set<String> widened, Set<String> seams, Map<InvokerBridge, List<String>> invokers, Map<String, String> pointed,
			List<MixinEntry> generatedConfigs) throws ArchiveException, TranslationException {
		Function<String, ClassNode> classes = lookup::node;
		FabricModMetadata md = candidate.metadata();
		String behavior = MixinCompat.clampForNeoForge(MixinCompat.fabricBehaviorVersion(md.getDependencies()), env.runtimeMixinVersion(),
				env.lowestMixinBehavior());
		EnvType side = env.clientSide() ? EnvType.CLIENT : EnvType.SERVER;
		List<ModsTomlWriter.MixinConfigSpec> specs = new ArrayList<>();
		// Pre-flight sees the mod as it will load: with the handler methods left out below.
		FileView translated = name -> overlay.containsKey(name) ? overlay.get(name) : files.read(name);
		// Pre-flight reads mixins using a MixinExtras their mod relocated with MixinExtras' own names (MIXEXT-4).
		RelocatedMixinExtras relocated = new RelocatedMixinExtras();
		MixinPreflight preflight = new MixinPreflight(env.installedIndex(), env.installed(), relocated.view(classSource(translated)), env.untransformable(),
				env.clientSide(), MixinCompat.missingTargetsFatal(behavior), env.vanilla(), env.descriptor().loaderName(),
				MixinCompat.interfaceInjectors(env.runtimeMixinVersion()), MixinCompat.constructorInjects(env.runtimeMixinVersion()),
				MixinCompat.argumentNames(env.runtimeMixinVersion()), MixinCompat.exactStaticInjects(env.runtimeMixinVersion()),
				MixinCompat.supportsEnumExtensions(env.runtimeMixinVersion()), MixinCompat.readsLocalTypes(env.runtimeMixinVersion()),
				MixinCompat.seesMixinFields(env.runtimeMixinVersion()), env.descriptor().handsOffConstructorArguments(),
				MixinCompat.overlapsWideArguments(env.runtimeMixinVersion()), MixinCompat.keepsLocalsPastScope(env.runtimeMixinVersion()),
				MixinCompat.restrictsInitialisers(env.runtimeMixinVersion())).keptSeams(env.seamsKept())
				.ownClasses(entries.stream().filter(e -> e.endsWith(".class") && !e.startsWith("META-INF/"))
						.map(e -> e.substring(0, e.length() - ".class".length())).toList());
		Map<String, MixinConfigFile> configs = new HashMap<>();
		Set<String> matchedSkips = new HashSet<>();
		Map<String, Refmap> refmaps = new HashMap<>();
		// The mod's interfaces its mixins into library classes gave them, now served by generated classes (LIB-1).
		Map<String, LibraryBridges.Duck> ducks = new HashMap<>();
		// Another library's interfaces they gave them, served by adapters the mod's casts wrap the objects in (LIB-2).
		Map<String, LibraryAdapters.Adapted> adapted = new HashMap<>();
		Map<String, Integer> implementors = new HashMap<>();
		// The accessor mixins into library classes that generated classes serve, kept in their configs (LIB-1b).
		Set<String> servedAccessors = new HashSet<>();
		// The configs' plugins that tell what they answer Mixin, by class file, with the mixins they turn down (LEAVE-4).
		Map<String, Set<String>> observedPlugins = new TreeMap<>();

		List<MixinEntry> allConfigs = new ArrayList<>(md.compatHints().mixinsOr(md.mixins()));
		allConfigs.addAll(generatedConfigs);
		List<MixinEntry> added = addedConfigs(allConfigs, entries, files, findings, notes);
		allConfigs.addAll(added);
		for (MixinEntry entry : allConfigs) {
			if (!entry.environment().matches(side)) continue;
			byte[] data = generatedConfigs.contains(entry) ? overlay.get(entry.config()) : files.read(entry.config());
			if (data == null) {
				throw new TranslationException("Mixin config " + entry.config() + " declared in fabric.mod.json is missing from the jar",
						"The jar is incomplete; re-download it.");
			}
			MixinConfigFile config;
			Refmap refmap = Refmap.EMPTY;
			boolean rewritten;
			try {
				config = MixinConfigFile.parse(new String(data, StandardCharsets.UTF_8));
				byte[] parentData = config.parent() != null ? files.read(config.parent()) : null;
				MixinConfigFile parent = parentData != null ? MixinConfigFile.parse(new String(parentData, StandardCharsets.UTF_8)) : null;
				MixinConfigFile asked = config;
				config = checkMixinExtras(candidate, entry.config(), config, parent, entries, classes, notes);
				config = checkCompatibilityLevel(entry.config(), config, notes);
				rewritten = config != asked;
				if (parent != null) config = config.inheriting(parent);
				if (config.refmap() != null) {
					byte[] refmapData = files.read(config.refmap());
					if (refmapData != null) refmap = Refmap.parse(new String(refmapData, StandardCharsets.UTF_8));
				}
			} catch (JsonException e) {
				throw new TranslationException("Mixin config " + entry.config() + " is invalid: " + e.getMessage(), "Report this to the mod author.");
			}
			if (EarlyRisers.PLUGIN.equals(config.plugin())) {
				// Fabric ASM's own: its plugin serves the mixins it makes from Fabric's class loader, which this platform's
				// doesn't take, so Mixin would drop the config with an error; Fabricated adds the enum constants the early
				// risers declare instead (CORPUS-80), and nothing would add them twice.
				findings.add(new PreflightFinding(Severity.INFO, entry.config(), null, "Fabric ASM's Mixin plugin can't run on "
						+ env.descriptor().loaderName() + " (it adds classes to Fabric's class loader), so its config is left out; Fabricated adds the"
						+ " enum constants mods' early risers declare (" + EarlyRisers.ENTRYPOINT + "), and Fabric ASM's other tools don't run", ""));
				continue;
			}
			configs.put(entry.config(), config);
			refmaps.put(entry.config(), refmap);
			String newer = newerJavaMixin(config, translated);
			if (newer != null) throw newerJava("its mixin " + newer + ", and Mixin makes the game class it changes a class of that Java too");
			if (env.namespace() == Namespace.OFFICIAL) {
				String intermediary = intermediaryTarget(config, classes);
				if (intermediary != null) {
					throw new TranslationException("Built for a Minecraft version with obfuscated names (1.21.11 or older): its mixins target "
							+ intermediary.replace('/', '.') + ", a name Minecraft " + env.minecraftVersion() + " doesn't have",
							"Install the mod's build for Minecraft " + env.minecraftVersion() + ".");
				}
			}

			Skips skips = skipsFor(entry.config(), config, override.skipMixins());
			matchedSkips.addAll(skips.matched());
			Set<String> wholeSkips = skips.mixins();
			for (Map.Entry<String, Set<String>> handlers : skips.members().entrySet()) {
				String path = config.internalName(handlers.getKey()) + ".class";
				byte[] mixin = files.read(path);
				if (mixin == null) continue;
				Set<String> missing = new TreeSet<>(handlers.getValue());
				overlay.put(path, withoutMembers(mixin, handlers.getValue(), missing));
				for (String method : missing) {
					findings.add(new PreflightFinding(Severity.WARN, entry.config(), config.internalName(handlers.getKey()).replace('/', '.'),
							"has no method or field " + method + " to leave out", ""));
				}
			}
			Set<String> skip = withDependents(entry.config(), config, wholeSkips, translated, findings, served(ducks, adapted));
			skip = withEnumExtensions(entry.config(), config, skip, ModIds.toNeoForgeId(candidate.id()), translated, entries, overlay, findings, enumEntries,
					enumTargets);
			skip = withLibraryBridges(entry.config(), config, skip, translated, entries, overlay, findings, ducks, adapted, implementors, servedAccessors);
			overlay.putAll(repairs(preflight, relocated, entry.config(), config, refmap, skip, translated, findings));
			// The mixins pre-flight leaves out whole that stay listed, for Mixin to ask the config's plugin about (LEAVE-4).
			Set<String> askPlugin = new TreeSet<>();
			if (!override.ignorePreflight()) {
				Set<String> chosen = skip;
				// Mixins using an unsupported module's classes go before the check, which then takes them as skipped.
				List<PreflightFinding> unsupported = unsupportedModuleUses(entry.config(), config, skip, translated);
				Set<String> checking = new TreeSet<>(skip);
				for (PreflightFinding f : unsupported) checking.add(relativeMixin(config, f.mixin()));
				List<PreflightFinding> checked = new ArrayList<>(relocated.relocated(preflight.check(entry.config(), config, refmap, checking)));
				// Their targets are library classes, which Mixin never applies them to: the generated classes stand in.
				checked.removeIf(f -> servedAccessors.contains(f.mixin()));
				checked.addAll(unsupported);
				findings.addAll(checked);
				// As Mixin does with an injector that may fail: only the failing handler goes, the rest of the mixin
				// (its interfaces, accessors and other injectors) still applies.
				Set<String> leftOut = new TreeSet<>(skip);
				Map<String, Set<String>> handlers = new TreeMap<>();
				for (PreflightFinding f : checked) {
					if (f.severity() != Severity.LEFT_OUT) continue;
					if (f.handler() == null) leftOut.add(relativeMixin(config, f.mixin()));
					else handlers.computeIfAbsent(f.mixin().replace('.', '/') + ".class", k -> new TreeSet<>()).add(f.handler());
				}
				for (String whole : leaveOutHandlers(entry.config(), handlers, true, translated, overlay, findings)) leftOut.add(relativeMixin(config, whole));
				if (leftOut.size() > skip.size()) skip = withDependents(entry.config(), config, leftOut, translated, findings, served(ducks, adapted));
				// What goes whole after the check, pre-flight takes as gone too: nothing rewritten for its hooks, and the
				// injectors reading what it shares leave with it (SHARE-2), which may leave more out in turn.
				for (List<PreflightFinding> more = leftOutAfterCheck(preflight, relocated, config, skip); !more.isEmpty();
						more = leftOutAfterCheck(preflight, relocated, config, skip)) {
					findings.addAll(more);
					checked.addAll(more);
					Map<String, Set<String>> going = new TreeMap<>();
					for (PreflightFinding f : more) going.computeIfAbsent(f.mixin().replace('.', '/') + ".class", k -> new TreeSet<>()).add(f.handler());
					Set<String> grown = new TreeSet<>(skip);
					for (String whole : leaveOutHandlers(entry.config(), going, true, translated, overlay, findings)) {
						if (config.allMixins().contains(relativeMixin(config, whole))) grown.add(relativeMixin(config, whole));
					}
					if (grown.size() > skip.size()) skip = withDependents(entry.config(), config, grown, translated, findings, served(ducks, adapted));
				}
				String plugin = observedPlugin(config, translated);
				if (plugin != null && checked.stream().anyMatch(f -> f.severity() == Severity.LEFT_OUT)) {
					Set<String> asked = new TreeSet<>(observedPlugins.getOrDefault(plugin, Set.of()));
					for (String mixin : skip) {
						if (!chosen.contains(mixin) && isMixin(translated.read(config.internalName(mixin) + ".class"))) {
							asked.add(config.internalName(mixin).replace('/', '.'));
							askPlugin.add(mixin);
						}
					}
					if (ObservedPlugins.canName(asked)) {
						observedPlugins.put(plugin, asked);
						// Mixin may apply them all the same: a plugin it can't load answers yes for each.
						for (String mixin : askPlugin) {
							String path = config.internalName(mixin) + ".class";
							overlay.put(path, ObservedPlugins.inert(translated.read(path)));
						}
					} else {
						askPlugin.clear();
					}
				}
			}
			Set<String> unlisted = new TreeSet<>(skip);
			unlisted.removeAll(askPlugin);
			if (!unlisted.isEmpty() || rewritten) {
				overlay.put(entry.config(), config.withoutMixins(unlisted).getBytes(StandardCharsets.UTF_8));
			}
			for (String mixin : config.mixinsFor(env.clientSide())) {
				ClassNode node = skip.contains(mixin) ? null : classes.apply(config.internalName(mixin));
				if (node == null) continue;
				List<String> targets = mixinTargets(node);
				renameHidingMethods(node, targets, lookup::outline, entries, translated, overlay, notes);
				if (MixinCompat.looksUpArrayOwners(env.runtimeMixinVersion())) objectOwnedArrayCalls(node, translated, overlay, notes);
				if (MixinCompat.rebindsInterfaceSuperCalls(env.runtimeMixinVersion())) alignDetachedSuper(node, targets, lookup::outline, translated, overlay, notes);
				// The interfaces the kept mixins add to their targets.
				if (node.interfaces.isEmpty()) continue;
				for (String target : targets) addBridges(DefaultBridge.of(target, node.interfaces, lookup::outline), node.interfaces, bridges, notes);
			}
			if (!added.contains(entry)) specs.add(new ModsTomlWriter.MixinConfigSpec(entry.config(), behavior));
		}
		pluginMixins(entries, configs, refmaps, preflight, relocated, !override.ignorePreflight(), translated, overlay, findings);
		for (Map.Entry<String, MixinConfigFile> e : configs.entrySet()) {
			String plugin = observedPlugin(e.getValue(), translated);
			if (plugin != null && findings.stream().anyMatch(f -> f.severity() == Severity.LEFT_OUT && e.getKey().equals(f.config()))) {
				observedPlugins.putIfAbsent(plugin, Set.of());
			}
		}
		for (Map.Entry<String, Set<String>> e : observedPlugins.entrySet()) overlay.put(e.getKey(), ObservedPlugins.observe(translated.read(e.getKey()), e.getValue()));
		if (!ducks.isEmpty()) {
			// The mod's uses of the interfaces, and the bridges' own (one may use another's), call the bridges.
			Set<String> classesToRewrite = new LinkedHashSet<>(entries);
			ducks.values().forEach(d -> classesToRewrite.add(d.bridge() + ".class"));
			for (String name : classesToRewrite) {
				if (!name.endsWith(".class") || name.startsWith("META-INF/")) continue;
				byte[] data = translated.read(name);
				byte[] rewritten = data == null ? null : LibraryBridges.rewrite(data, ducks);
				if (rewritten != null) overlay.put(name, rewritten);
			}
		}
		if (!adapted.isEmpty()) {
			// The mod's casts to the adapted interfaces and checks against them (the adapters' own code stays as it is).
			Set<String> adapters = new HashSet<>();
			adapted.values().forEach(a -> adapters.add(a.adapter() + ".class"));
			for (String name : entries) {
				if (!name.endsWith(".class") || name.startsWith("META-INF/") || adapters.contains(name)) continue;
				byte[] data = translated.read(name);
				byte[] rewritten = data == null ? null : LibraryAdapters.rewrite(data, adapted);
				if (rewritten != null) overlay.put(name, rewritten);
			}
			for (Map.Entry<String, byte[]> e : List.copyOf(overlay.entrySet())) {
				// The LIB-1 bridges, which aren't among the mod's entries.
				if (e.getKey().endsWith("$FabricatedBridge.class") && !entries.contains(e.getKey())) {
					byte[] rewritten = LibraryAdapters.rewrite(e.getValue(), adapted);
					if (rewritten != null) overlay.put(e.getKey(), rewritten);
				}
			}
		}
		installedClasses.putAll(preflight.installedClasses());
		widened.addAll(preflight.accessTransformers());
		// A hook left out after its config's check (SHARE-2, a mixin translation left out whole) applies to nothing put back.
		preflight.withoutSeamNotesOfLeftOut(findings);
		seams.addAll(preflight.restoredSeams());
		invokers.putAll(preflight.invokerBridges());
		pointed.putAll(preflight.pointedInvokers());
		Set<String> written = new TreeSet<>(override.skipMixins());
		written.removeAll(plannedSkips);
		unmatchedSkips(written, matchedSkips, md.compatHints().mixinsOr(md.mixins()), configs.keySet(), findings);

		List<PreflightFinding> failures = findings.stream().filter(f -> f.severity() == Severity.FAIL).toList();
		if (!failures.isEmpty()) {
			String summary = failures.stream().limit(3).map(f -> (f.mixin() != null ? f.mixin() + ": " : "") + f.message())
					.collect(Collectors.joining("; "));
			if (failures.size() > 3) summary += "; and " + (failures.size() - 3) + " more";
			String skipHint = failures.stream().filter(f -> f.mixin() != null)
					.map(f -> f.config() + ":" + relativeMixin(configs.get(f.config()), f.mixin())).distinct()
					.collect(Collectors.joining("\", \""));
			throw new TranslationException("Mixin pre-flight failed: " + summary,
					"Update the mod or ask its author for a " + env.descriptor().loaderName() + " build. If the affected mixins are cosmetic, add \"skipMixins\": [\""
							+ skipHint + "\"] for " + candidate.id() + " in config/fabricated.json.",
					failures, null);
		}
		// The classes computing enum constants' arguments (ENUM-3).
		Map<String, List<EnumExtensions.Entry>> computed = new TreeMap<>();
		for (EnumExtensions.Entry e : enumEntries) {
			if (e.computed() != null) computed.computeIfAbsent(e.computed().owner(), k -> new ArrayList<>()).add(e);
		}
		computed.forEach((owner, owned) -> EnumExtensions.argumentsClasses(owner, owned).forEach((name, bytes) -> overlay.put(name + ".class", bytes)));
		return specs;
	}

	/**
	 * The mixin configs the mod's code adds to Mixin itself by constant names ({@link AddedMixinConfigs}), which its jar
	 * holds and {@code listed} doesn't list (ReplayMod adds eight of its ten from its mixin plugin): pre-flight checks them
	 * as listed ones, and the mod's call reads them, as rewritten in the overlay, by name (MIXCFG-1). They stay unlisted
	 * in the descriptor: the mod's code decides whether and when it adds them, and the platform would add a listed one in
	 * any case. A config the jar doesn't hold, and those added by names the mod's code computes, are reported: their
	 * mixins reach Mixin unchecked.
	 */
	private static List<MixinEntry> addedConfigs(List<MixinEntry> listed, Collection<String> entries, FileView files, List<PreflightFinding> findings,
			List<String> notes) throws ArchiveException {
		Map<String, String> adders = new TreeMap<>();
		for (String name : entries) {
			if (!name.endsWith(".class") || name.startsWith("META-INF/")) continue;
			byte[] data = files.read(name);
			AddedMixinConfigs.Added added = data == null ? null : AddedMixinConfigs.added(data);
			if (added == null) continue;
			String dotted = binaryName(name);
			for (String config : added.names()) adders.putIfAbsent(config, dotted);
			if (added.computed()) {
				findings.add(new PreflightFinding(Severity.WARN, "Mixins.addConfiguration", dotted, "Adds mixin configs to Mixin by names its code"
						+ " computes, which pre-flight can't read: their mixins aren't checked", ""));
			}
		}
		for (MixinEntry entry : listed) adders.remove(entry.config());
		List<MixinEntry> checked = new ArrayList<>();
		for (Map.Entry<String, String> e : adders.entrySet()) {
			if (files.read(e.getKey()) == null) {
				findings.add(new PreflightFinding(Severity.WARN, e.getKey(), null, "Added to Mixin by " + e.getValue() + ", but not in the mod's jar:"
						+ " its mixins aren't checked", ""));
			} else {
				checked.add(new MixinEntry(e.getKey(), net.fabricmc.loader.api.metadata.ModEnvironment.UNIVERSAL));
			}
		}
		if (!checked.isEmpty()) {
			notes.add("Its code adds mixin configs to Mixin itself, which its metadata doesn't list; checked as listed ones: "
					+ checked.stream().map(MixinEntry::config).collect(Collectors.joining(", ")) + " (MIXCFG-1)");
		}
		return checked;
	}

	/**
	 * Renames a kept mixin's private methods that would hide a default method its targets inherit (HIDE-1, see
	 * {@link HiddenDefaults}), in the mixin and the classes nested in it.
	 */
	private static void renameHidingMethods(ClassNode mixin, List<String> targets, Function<String, ClassNode> classes, Collection<String> entries,
			FileView files, Map<String, byte[]> overlay, List<String> notes) throws ArchiveException {
		Map<String, String> renames = HiddenDefaults.renames(mixin, targets, classes);
		if (renames.isEmpty()) return;
		String nested = mixin.name + "$";
		for (String name : entries) {
			if (!name.endsWith(".class")) continue;
			String className = name.substring(0, name.length() - ".class".length());
			if (!className.equals(mixin.name) && !className.startsWith(nested)) continue;
			byte[] data = files.read(name);
			byte[] rewritten = data == null ? null : HiddenDefaults.rewrite(data, mixin.name, renames);
			if (rewritten != null) overlay.put(name, rewritten);
		}
		renames.forEach((key, renamed) -> notes.add("Mixin " + mixin.name.replace('/', '.') + "'s private method " + key
				+ " renamed " + renamed + ": under its own name it would hide the default method of that name its target inherits (HIDE-1)"));
	}

	/**
	 * Has a kept mixin's calls of an array's methods name {@code Object}, where Mixin would stop on them (SUPER-2, see
	 * {@link DetachedSupers#callsArrayMethods}).
	 */
	private static void objectOwnedArrayCalls(ClassNode mixin, FileView files, Map<String, byte[]> overlay, List<String> notes)
			throws ArchiveException {
		if (!DetachedSupers.callsArrayMethods(mixin)) return;
		String name = mixin.name + ".class";
		byte[] data = files.read(name);
		if (data == null) return;
		overlay.put(name, DetachedSupers.objectOwnedArrayCalls(data));
		notes.add("Mixin " + mixin.name.replace('/', '.') + "'s calls of an array's methods name Object, which declares them: the"
				+ " running Mixin looks up an array's class as it binds a mixin's calls, and would fail the target (SUPER-2)");
	}

	/**
	 * Gives a kept mixin its target's superclass where Mixin would rebind its calls to an interface's super method to the
	 * target (SUPER-1, see {@link DetachedSupers}).
	 */
	private static void alignDetachedSuper(ClassNode mixin, List<String> targets, Function<String, ClassNode> classes, FileView files,
			Map<String, byte[]> overlay, List<String> notes) throws ArchiveException {
		String superName = DetachedSupers.alignedSuperclass(mixin, targets, classes);
		if (superName == null) return;
		String name = mixin.name + ".class";
		byte[] data = files.read(name);
		if (data == null) return;
		overlay.put(name, DetachedSupers.rewrite(data, superName));
		notes.add("Mixin " + mixin.name.replace('/', '.') + " extends " + superName.replace('/', '.') + ", as its target does, instead of "
				+ mixin.superName.replace('/', '.') + ": the running Mixin would otherwise call its target where it calls an interface's"
				+ " default as its super (SUPER-1)");
	}

	/**
	 * Pre-flight's repairs of a config's mixins, and its notes on them, with the mod's relocated MixinExtras names (MIXEXT-4).
	 * An interface mixin the repairs make an accessor mixin to Mixin no longer extends its targets ({@link AccessorShapedMixins},
	 * CORPUS-96). {@code files}: the mixins before the repairs.
	 */
	private static Map<String, byte[]> repairs(MixinPreflight preflight, RelocatedMixinExtras relocated, String configName, MixinConfigFile config,
			Refmap refmap, Set<String> skip, FileView files, List<PreflightFinding> findings) throws ArchiveException {
		int from = findings.size();
		Map<String, byte[]> repaired = preflight.repairs(configName, config, refmap, skip, findings);
		relocated.relocateFindings(findings, from);
		Map<String, byte[]> out = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> e : relocated.relocated(repaired).entrySet()) {
			byte[] before = files.read(e.getKey());
			AccessorShapedMixins.Result shaped = before == null ? null : AccessorShapedMixins.ofRepaired(before, e.getValue());
			out.put(e.getKey(), shaped == null ? e.getValue() : shaped.bytes());
			if (shaped != null && shaped.note() != null) {
				String dotted = binaryName(e.getKey());
				findings.add(new PreflightFinding(Severity.INFO, configName, dotted, shaped.note(), ""));
			}
		}
		return out;
	}

	/** {@link MixinPreflight#leftOutAfterCheck} of the config's mixins left out whole, {@code skip}, as the mod names them. */
	private static List<PreflightFinding> leftOutAfterCheck(MixinPreflight preflight, RelocatedMixinExtras relocated, MixinConfigFile config, Set<String> skip) {
		return relocated.relocated(preflight.leftOutAfterCheck(skip.stream().map(m -> config.internalName(m).replace('/', '.')).toList()));
	}

	/**
	 * Puts each mixin without its left-out handlers in {@code overlay}. An interface mixin that this leaves with accessors
	 * alone becomes an accessor mixin to Mixin ({@link AccessorShapedMixins}, CORPUS-76): one a config lists that then adds
	 * nothing to its targets is returned (dotted), for its config to leave it out whole, and one that extends its target
	 * no longer does. {@code listed}: whether a config lists the mixins (a plugin's aren't).
	 */
	private static Set<String> leaveOutHandlers(String configName, Map<String, Set<String>> handlers, boolean listed, FileView files,
			Map<String, byte[]> overlay, List<PreflightFinding> findings) throws ArchiveException {
		Set<String> whole = new TreeSet<>();
		for (Map.Entry<String, Set<String>> h : handlers.entrySet()) {
			byte[] mixin = files.read(h.getKey());
			if (mixin == null) continue;
			byte[] without = withoutMembers(mixin, h.getValue(), new HashSet<>());
			AccessorShapedMixins.Result shaped = AccessorShapedMixins.of(mixin, without, listed);
			overlay.put(h.getKey(), shaped.bytes());
			String dotted = binaryName(h.getKey());
			if (shaped.outcome() == AccessorShapedMixins.Outcome.LEAVE_OUT) whole.add(dotted);
			if (shaped.note() != null) findings.add(new PreflightFinding(Severity.INFO, configName, dotted, shaped.note(), ""));
		}
		return whole;
	}

	/**
	 * The class file of a config's plugin where the mod's jar has it and Fabricated can observe its answers
	 * ({@link ObservedPlugins}); null otherwise. Its package must be the config's mixin package, or one inside the other: a
	 * plugin a library ships for its users' configs (MixinConstraints') may be in another jar too, whose copy the package
	 * guard could serve instead, which would turn down nothing. A plugin in a package around the mixin package's may be
	 * served from another jar too: the mixins its config keeps listed are {@link ObservedPlugins#inert} for that.
	 */
	private static String observedPlugin(MixinConfigFile config, FileView files) throws ArchiveException {
		String plugin = config.plugin() == null ? "" : config.plugin().strip();
		String own = plugin.contains(".") ? plugin.substring(0, plugin.lastIndexOf('.')) : "";
		String mixins = config.mixinPackage() == null ? "" : config.mixinPackage();
		if (own.isEmpty() || mixins.isEmpty() || !(own.equals(mixins) || mixins.startsWith(own + ".") || own.startsWith(mixins + "."))) return null;
		String path = plugin.replace('.', '/') + ".class";
		byte[] data = files.read(path);
		return data != null && ObservedPlugins.observable(data) ? path : null;
	}

	/** Whether a class file is there and has a {@code @Mixin} annotation, which Mixin reads before it asks the plugin. */
	private static boolean isMixin(byte[] data) {
		if (data == null) return false;
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE);
		return Annotations.find(node.invisibleAnnotations, node.visibleAnnotations, Annotations.MIXIN) != null;
	}

	/**
	 * Mixins a config's plugin adds at runtime ({@code IMixinConfigPlugin.getMixins}) are listed in no config, so they
	 * are found as the other classes in the config's package (Mixin requires them there). They get the listed mixins'
	 * repairs (Friends and Foes' plugin adds a {@code @Redirect} when it finds mc-runtime-test, CI's client driver, whose
	 * injection point array crashed NeoForge 1.21.11's MixinExtras, MIX-1). With {@code check}, pre-flight checks them
	 * as listed; an injector that would crash is left out, while problems of the whole mixin (a target missing on this
	 * side, say) are not reported: the plugin may well never add it.
	 */
	private static void pluginMixins(Collection<String> entries, Map<String, MixinConfigFile> configs, Map<String, Refmap> refmaps,
			MixinPreflight preflight, RelocatedMixinExtras relocated, boolean check, FileView files, Map<String, byte[]> overlay,
			List<PreflightFinding> findings) throws ArchiveException {
		Set<String> listed = new HashSet<>();
		for (MixinConfigFile config : configs.values()) {
			for (String mixin : config.allMixins()) listed.add(config.internalName(mixin) + ".class");
		}
		for (Map.Entry<String, MixinConfigFile> e : new TreeMap<>(configs).entrySet()) {
			MixinConfigFile config = e.getValue();
			if (config.plugin() == null || config.plugin().isBlank() || config.mixinPackage() == null || config.mixinPackage().isEmpty()) continue;
			String prefix = config.internalName("");
			List<String> unlisted = new ArrayList<>();
			for (String entry : entries) {
				if (entry.startsWith(prefix) && entry.endsWith(".class") && !entry.contains("$") && listed.add(entry)) {
					unlisted.add(entry.substring(prefix.length(), entry.length() - ".class".length()).replace('/', '.'));
				}
			}
			if (unlisted.isEmpty()) continue;
			MixinConfigFile added = config.listing(unlisted);
			overlay.putAll(repairs(preflight, relocated, e.getKey(), added, refmaps.get(e.getKey()), Set.of(), files, findings));
			if (!check) continue;
			Map<String, Set<String>> handlers = new TreeMap<>();
			for (PreflightFinding f : relocated.relocated(preflight.check(e.getKey(), added, refmaps.get(e.getKey()), Set.of()))) {
				if (f.severity() != Severity.LEFT_OUT || f.handler() == null) continue;
				findings.add(f);
				handlers.computeIfAbsent(f.mixin().replace('.', '/') + ".class", k -> new TreeSet<>()).add(f.handler());
			}
			leaveOutHandlers(e.getKey(), handlers, false, files, overlay, findings);
		}
	}

	/**
	 * The enum constants the mod's Fabric ASM early risers declare ({@link EarlyRisers}), as enum mixins Fabricated
	 * generates, one per enum, in a config of their own (put in {@code overlay}, with the classes giving supplied
	 * arguments and the mod's supplier methods those call made reachable): the platform's way with enum mixins then adds
	 * them, as it would the mod's own (CORPUS-80: Farmer's Delight's recipe book types on Forge 47, whose Fabric ASM plugin
	 * can't run there). An early riser it can't read is reported, and adds nothing, as is Fabric ASM's access transformer
	 * ({@code silky.at}), which nothing applies. Returns the config's entry, if any; {@code mapClass} maps a class name the
	 * mod's metadata gives to the game's.
	 */
	private List<MixinEntry> earlyRisers(Candidate candidate, FileView files, Collection<String> entries, Map<String, byte[]> overlay,
			Function<String, ClassNode> classes, List<PreflightFinding> findings, UnaryOperator<String> mapClass) throws ArchiveException {
		if (files.read(EarlyRisers.ACCESS_TRANSFORMER) != null) {
			findings.add(new PreflightFinding(Severity.WARN, EarlyRisers.ACCESS_TRANSFORMER, null, "Fabric ASM's access transformer isn't applied:"
					+ " Fabric ASM's plugin, which applies it on Fabric, can't run on " + env.descriptor().loaderName() + ", so the classes and methods"
					+ " it opens stay as they are, and the mod may fail where it uses them", "Report this to Fabricated, naming the mod."));
		}
		List<EntrypointSpec> specs = candidate.metadata().entrypoints().getOrDefault(EarlyRisers.ENTRYPOINT, List.of());
		if (specs.isEmpty()) return List.of();
		String loader = env.descriptor().loaderName();
		List<EarlyRisers.Addition> additions = new ArrayList<>();
		List<String> risers = new ArrayList<>();
		String home = null;
		for (EntrypointSpec spec : specs) {
			EarlyRisers.Read read = spec.adapter().equals("default") ? EarlyRisers.read(spec.value(), classes, env.clientSide(), mapClass)
					: new EarlyRisers.Read(spec.value(), List.of(), "it is given through the " + spec.adapter() + " language adapter");
			if (read.unread() != null) {
				findings.add(unreadRiser(read.riser(), read.unread()));
				continue;
			}
			if (read.additions().isEmpty()) continue;
			String owner = read.riser().split("::")[0].replace('.', '/');
			int slash = owner.lastIndexOf('/');
			if (slash <= 0) {
				findings.add(unreadRiser(read.riser(), "it is in the default package, where Fabricated can't put the mixins adding its constants"));
				continue;
			}
			if (home == null) home = owner.substring(0, slash);
			risers.add(read.riser());
			additions.addAll(read.additions());
		}
		if (additions.isEmpty()) return List.of();

		// The mixins' package, which Mixin then keeps to itself: one no class of the mod is in.
		String mixinPackage = null;
		for (int n = 0; n < 100 && mixinPackage == null; n++) {
			String candidatePackage = home + "/fabricatedearlyrisers" + (n == 0 ? "" : n);
			if (entries.stream().noneMatch(e -> e.startsWith(candidatePackage + "/"))) mixinPackage = candidatePackage;
		}
		String configName = "fabricated-" + ModIds.toNeoForgeId(candidate.id()) + "-early-risers.mixins.json";
		if (mixinPackage == null || files.read(configName) != null) {
			for (String riser : risers) findings.add(unreadRiser(riser, "the names Fabricated would give its mixins are taken"));
			return List.of();
		}
		// The supplied arguments come from a class next to each supplier's own (so that it may call one the mod made
		// private), outside any of the mod's mixin packages, where Mixin would refuse to load it.
		List<String> mixinPackages = new ArrayList<>();
		for (MixinEntry entry : candidate.metadata().mixins()) {
			byte[] data = files.read(entry.config());
			try {
				String pkg = data == null ? null : MixinConfigFile.parse(new String(data, StandardCharsets.UTF_8)).mixinPackage();
				if (pkg != null) mixinPackages.add(pkg.replace('.', '/') + "/");
			} catch (JsonException e) {
				// processMixins reports an invalid config
			}
		}
		Map<EarlyRisers.Addition, String> helpers = new LinkedHashMap<>();
		Map<String, List<EarlyRisers.Addition>> supplied = new LinkedHashMap<>();
		Map<String, Set<String>> suppliers = new LinkedHashMap<>();
		for (EarlyRisers.Addition a : additions) {
			if (!(a.arguments() instanceof EarlyRisers.Supplied s)) continue;
			String helper = supplied.keySet().stream().filter(h -> h.startsWith(s.owner() + "$FabricatedArguments")).findFirst().orElse(null);
			if (helper == null) helper = freeClassName(s.owner() + "$FabricatedArguments", files, overlay);
			if (helper == null || mixinPackages.stream().anyMatch(helper::startsWith)) {
				for (String riser : risers) findings.add(unreadRiser(riser, "the supplier of " + a.name() + "'s arguments is in a mixin package"));
				return List.of();
			}
			helpers.put(a, helper);
			supplied.computeIfAbsent(helper, k -> new ArrayList<>()).add(a);
			suppliers.computeIfAbsent(s.owner(), k -> new TreeSet<>()).add(s.name() + s.desc());
		}

		Map<String, List<EarlyRisers.Addition>> byTarget = EarlyRisers.byTarget(additions);
		List<String> mixins = new ArrayList<>();
		for (Map.Entry<String, List<EarlyRisers.Addition>> e : byTarget.entrySet()) {
			String simple = e.getKey().substring(e.getKey().lastIndexOf('/') + 1).replace('$', '_') + "Additions";
			String mixin = simple;
			for (int n = 1; mixins.contains(mixin); n++) mixin = simple + n;
			mixins.add(mixin);
			overlay.put(mixinPackage + "/" + mixin + ".class", EarlyRisers.mixinClass(mixinPackage + "/" + mixin, e.getKey(), e.getValue(), helpers));
		}
		for (Map.Entry<String, List<EarlyRisers.Addition>> e : supplied.entrySet()) {
			overlay.put(e.getKey() + ".class", EarlyRisers.helperClass(e.getKey(), e.getValue()));
		}
		for (Map.Entry<String, Set<String>> e : suppliers.entrySet()) {
			String path = e.getKey() + ".class";
			byte[] data = overlay.containsKey(path) ? overlay.get(path) : files.read(path);
			byte[] reachable = data == null ? null : EarlyRisers.withReachableSuppliers(data, e.getValue());
			if (reachable != null) overlay.put(path, reachable);
		}
		Map<String, Object> config = new LinkedHashMap<>();
		config.put("required", true);
		config.put("minVersion", "0.8");
		config.put("package", mixinPackage.replace('/', '.'));
		config.put("compatibilityLevel", "JAVA_17");
		config.put("mixins", mixins);
		overlay.put(configName, Json.write(config, true).getBytes(StandardCharsets.UTF_8));
		String constants = byTarget.entrySet().stream().map(e -> e.getKey().replace('/', '.') + " ("
				+ e.getValue().stream().map(EarlyRisers.Addition::name).collect(Collectors.joining(", ")) + ")").collect(Collectors.joining("; "));
		findings.add(new PreflightFinding(Severity.INFO, configName, null, "Fabric ASM's early riser(s) " + String.join(", ", risers)
				+ " add constants to " + constants + "; Fabric ASM's own plugin can't run on " + loader + ", so Fabricated read them from the early"
				+ " risers' code and adds them with enum mixins of its own", ""));
		return List.of(new MixinEntry(configName, net.fabricmc.loader.api.metadata.ModEnvironment.UNIVERSAL));
	}

	private PreflightFinding unreadRiser(String riser, String why) {
		return new PreflightFinding(Severity.WARN, EarlyRisers.ENTRYPOINT, riser, "Fabric ASM's early riser can't be read: " + why
				+ ". Fabric ASM's own plugin can't run on " + env.descriptor().loaderName() + " either, so the enum constants it adds are missing,"
				+ " and the mod may fail where it uses them", "Report this to Fabricated, naming the mod.");
	}

	/**
	 * The class that computes the arguments of a config's enum constants: in the package around the config's mixin
	 * package (Mixin refuses to load any other class from that), under a name the jar doesn't use; or null when the mixin
	 * package has none around it.
	 */
	private static String argumentsClass(MixinConfigFile config, FileView files) throws ArchiveException {
		return generatedClass(config, files, "FabricatedEnumArguments");
	}

	/**
	 * Replaces an enum mixin with an ordinary mixin adding its constants, when it can be: one into one of NeoForge's
	 * extensible enums that NeoForge's enum extension file can't carry (ENUM-5), as FML would refuse the enum mixin, or one
	 * into any enum where the running Mixin is older than 0.17.1, whose enum extensions apply enum mixins (ENUM-7: Forge's,
	 * and NeoForge's before 26.1). The mod's reads of the constants as fields of the enum, which a mixin can't add, read
	 * them from a holder class generated next to the mixins (CORPUS-80: Farmer's Delight's {@code FDRecipeBookTypes} and
	 * recipe book screen). Pre-flight disables the mod otherwise. Returns whether it replaced it.
	 */
	private boolean valuesMixin(String configName, MixinConfigFile config, String mixin, ClassNode node, ClassNode target, FileView files,
			Collection<String> modEntries, Map<String, byte[]> overlay, List<PreflightFinding> findings) throws ArchiveException {
		String bodies = generatedBase(config, files, "FabricatedEnumBodies");
		if (bodies == null) return false;
		EnumValuesMixins.Result result = EnumValuesMixins.of(node, target, name -> readNode(files, name + ".class"), env.installedIndex()::readNode, bodies);
		if (result == null) return false;
		String holder = generatedClass(config, files, "FabricatedEnumConstants");
		if (holder == null) return false;
		String mixinPath = config.internalName(mixin) + ".class";
		Map<String, byte[]> readers = new LinkedHashMap<>();
		for (String entry : modEntries) {
			if (!entry.endsWith(".class") || entry.startsWith("META-INF/") || entry.equals(mixinPath)) continue;
			byte[] data = files.read(entry);
			byte[] rewritten = data == null ? null : EnumValuesMixins.withHeldConstants(data, target.name, result.constants(), holder);
			if (rewritten != null) readers.put(entry, rewritten);
		}
		// What moves into the enum (the rest of the mixin's class initializer, the bodies) may read them so too.
		Map<String, byte[]> generated = new LinkedHashMap<>();
		generated.put(mixinPath, result.mixin());
		result.classes().forEach((name, bytes) -> generated.put(name + ".class", bytes));
		boolean heldInGenerated = false;
		for (Map.Entry<String, byte[]> e : generated.entrySet()) {
			byte[] rewritten = EnumValuesMixins.withHeldConstants(e.getValue(), target.name, result.constants(), holder);
			if (rewritten == null) continue;
			e.setValue(rewritten);
			heldInGenerated = true;
		}
		String dotted = node.name.replace('/', '.');
		overlay.putAll(readers);
		overlay.putAll(generated);
		if (!readers.isEmpty() || heldInGenerated) overlay.put(holder + ".class", EnumValuesMixins.holderClass(holder, target.name, result.constants(), dotted));
		String why = env.descriptor().enumExtensions() && target.interfaces.contains(EnumExtensions.EXTENSIBLE_ENUM)
				? "go to one of NeoForge's extensible enums, " + target.name.replace('/', '.') + ", whose enum extension file can't carry them"
				: "go to " + target.name.replace('/', '.') + ", and this " + env.descriptor().loaderName() + "'s Mixin " + env.runtimeMixinVersion()
						+ " can't apply an enum mixin (enum extensions came with Mixin 0.17.1)";
		// Forge's extensible enums make them with their own factories, which Forge's enum extender writes (ENUM-7).
		String with = target.interfaces.contains(EnumValuesMixins.FORGE_EXTENSIBLE_ENUM) ? " with the enum's create factories" : "";
		if (!with.isEmpty() && !EnumValuesMixins.initReturns(target, env.installedIndex()::readNode)) {
			with += ", skipping Forge's init for them, which never returns here";
		} else if (!with.isEmpty() && !EnumValuesMixins.initKeepsToEnum(target)) {
			with += ", skipping Forge's init for them, which reaches beyond the enum while it is still initializing (Fabric runs none)";
		}
		String read = readers.isEmpty() ? "" : "; the mod's " + readers.size() + " class(es) reading them as fields of the enum, which a mixin can't add,"
				+ " read them from " + holder.replace('/', '.');
		String others = result.otherMethods() ? "; its other methods stay a mixin into it" : "";
		findings.add(new PreflightFinding(Severity.INFO, configName, dotted, "Its constants (" + String.join(", ", result.constants())
				+ ") " + why + ": a mixin into its class initializer adds them" + with + ", as mods' own " + env.descriptor().loaderName() + " builds do"
				+ read + others, ""));
		return true;
	}

	/** A file's class with its code, or null when it isn't there or can't be read. */
	private static ClassNode readNode(FileView files, String path) {
		try {
			byte[] data = files.read(path);
			if (data == null) return null;
			ClassNode node = new ClassNode();
			new ClassReader(data).accept(node, ClassReader.SKIP_FRAMES);
			return node;
		} catch (ArchiveException | RuntimeException e) {
			return null; // translation reports an unreadable class
		}
	}

	/** A free name for a class generated next to the config's mixins (in the package above theirs). */
	private static String generatedClass(MixinConfigFile config, FileView files, String simpleName) throws ArchiveException {
		return freeClassName(aroundMixinPackage(config, simpleName), files, Map.of());
	}

	/**
	 * A free name to number classes generated next to the config's mixins from ({@code name$0} and on): neither it nor its
	 * first such class is taken, so two enum mixins of a config give their bodies' delegates different names.
	 */
	private static String generatedBase(MixinConfigFile config, FileView files, String simpleName) throws ArchiveException {
		String base = aroundMixinPackage(config, simpleName);
		if (base == null) return null;
		for (int n = 0; n < 100; n++) {
			String name = n == 0 ? base : base + n;
			if (files.read(name + ".class") == null && files.read(name + "$0.class") == null) return name;
		}
		return null;
	}

	/** The class {@code simpleName} in the package around the config's mixin package; null when it has none around it. */
	private static String aroundMixinPackage(MixinConfigFile config, String simpleName) {
		String pkg = config.mixinPackage();
		int dot = pkg == null ? -1 : pkg.lastIndexOf('.');
		return dot <= 0 ? null : pkg.substring(0, dot).replace('.', '/') + "/" + simpleName;
	}

	/** The mixin's name as its config lists it. */
	private static String relativeMixin(MixinConfigFile config, String mixinDotted) {
		String pkg = config != null ? config.mixinPackage() : null;
		return pkg != null && mixinDotted.startsWith(pkg + ".") ? mixinDotted.substring(pkg.length() + 1) : mixinDotted;
	}

	/**
	 * {@code skip} plus the enum mixins whose constants NeoForge's loader adds instead, from the mod's enum extension
	 * file ({@link EnumExtensions}), but those with other methods, which stay a mixin without the constants (put in
	 * {@code overlay}); their entries go to {@code enumEntries}, and the enums of every enum mixin that stays one or
	 * that the file carries to {@code enumTargets}. An enum mixin into one of NeoForge's extensible enums that the file
	 * can't carry, or into any enum where the running Mixin can't apply enum mixins (ENUM-7), becomes, where it can, an
	 * ordinary mixin adding its constants ({@link EnumValuesMixins}), put in {@code overlay} with the delegate classes its
	 * constants' bodies become.
	 */
	private Set<String> withEnumExtensions(String configName, MixinConfigFile config, Set<String> skip, String modId, FileView files,
			Collection<String> modEntries, Map<String, byte[]> overlay, List<PreflightFinding> findings, List<EnumExtensions.Entry> enumEntries,
			Set<String> enumTargets) throws ArchiveException {
		Set<String> all = skip;
		for (String mixin : config.mixinsFor(env.clientSide())) {
			if (skip.contains(mixin)) continue;
			byte[] data = files.read(config.internalName(mixin) + ".class");
			if (data == null || (new ClassReader(data).getAccess() & Opcodes.ACC_ENUM) == 0) continue;
			ClassNode node = new ClassNode();
			new ClassReader(data).accept(node, ClassReader.SKIP_FRAMES);
			String target = EnumExtensions.target(node);
			ClassNode targetNode = target == null ? null : env.installedIndex().readNode(target);
			boolean fileExtends = env.descriptor().enumExtensions();
			List<EnumExtensions.Entry> entries = target == null || !fileExtends ? null : EnumExtensions.of(node, targetNode, modId);
			if (entries == null) {
				// Neither NeoForge's enum extension file nor, where it is older than 0.17.1, Mixin adds the constants
				// (ENUM-5, ENUM-7: Friends and Foes' mob categories on Forge 61 to 66 stopped the corpus clients' bootstrap).
				boolean converted = targetNode != null
						&& (fileExtends && targetNode.interfaces.contains(EnumExtensions.EXTENSIBLE_ENUM) || !MixinCompat.supportsEnumExtensions(env.runtimeMixinVersion()))
						&& valuesMixin(configName, config, mixin, node, targetNode, files, modEntries, overlay, findings);
				if (target != null && !converted) enumTargets.add(target);
				continue;
			}
			enumTargets.add(target);
			if (entries.stream().anyMatch(e -> e.computed() != null)) {
				// Computed arguments come from a class generated next to the mixins (ENUM-3).
				String owner = argumentsClass(config, files);
				if (owner == null) continue;
				int first = (int) enumEntries.stream().filter(e -> e.computed() != null && e.computed().owner().equals(owner)).count();
				entries = EnumExtensions.named(entries, owner, first);
			}
			// Its other methods (an injector into the enum) stay a mixin, without the constants (CORPUS-65).
			byte[] rest = EnumExtensions.rest(data);
			if (rest != null) {
				overlay.put(config.internalName(mixin) + ".class", rest);
			} else {
				if (all == skip) all = new TreeSet<>(skip);
				all.add(mixin);
			}
			enumEntries.addAll(entries);
			findings.add(new PreflightFinding(Severity.INFO, configName, node.name.replace('/', '.'), "Its constants ("
					+ entries.stream().map(EnumExtensions.Entry::name).collect(Collectors.joining(", ")) + ") go to one of NeoForge's"
					+ " extensible enums, " + target.replace('/', '.') + ": NeoForge's loader adds them, from the mod's enum extension file"
					+ (rest != null ? "; its other methods stay a mixin into it" : ""), ""));
		}
		return all;
	}

	/**
	 * {@code skip} plus the mixins into library classes NeoForge loads without mixin support that only give the class
	 * interfaces of the mod (LIB-1): a generated class serves each, put in {@code overlay}, and its interfaces go to
	 * {@code ducks}. An accessor mixin into one is served the same way (LIB-1b) but stays in the config, as Mixin loads it
	 * as the mod's interface, and goes to {@code servedAccessors}. Any other mixin into a library class is left to
	 * pre-flight, which fails it.
	 *
	 * @param implementors how many of the mod's classes implement or extend each interface, filled the first time it is needed
	 */
	private Set<String> withLibraryBridges(String configName, MixinConfigFile config, Set<String> skip, FileView files, Collection<String> modEntries,
			Map<String, byte[]> overlay, List<PreflightFinding> findings, Map<String, LibraryBridges.Duck> ducks, Map<String, LibraryAdapters.Adapted> adapted,
			Map<String, Integer> implementors, Set<String> servedAccessors) throws ArchiveException {
		Set<String> all = skip;
		ClassIndex libraries = null;
		for (String mixin : config.mixinsFor(env.clientSide())) {
			if (skip.contains(mixin)) continue;
			byte[] data = files.read(config.internalName(mixin) + ".class");
			if (data == null) continue;
			ClassNode header = new ClassNode();
			new ClassReader(data).accept(header, ClassReader.SKIP_CODE);
			List<String> targets = mixinTargets(header);
			if (targets.size() != 1 || !isLibraryClass(targets.get(0))) continue;
			if (implementors.isEmpty()) countImplementors(modEntries, files, implementors);
			if (libraries == null) libraries = new ClassIndex(env.untransformable());
			ClassIndex library = libraries;
			boolean accessor = (header.access & Opcodes.ACC_INTERFACE) != 0;
			// An accessor's bridge goes outside the mixin package, whose classes Mixin loads only when they are mixins.
			String name = freeClassName(accessor ? aroundMixinPackage(config, header.name.substring(header.name.lastIndexOf('/') + 1) + "$FabricatedBridge")
					: header.interfaces.isEmpty() ? null : header.interfaces.get(0) + "$FabricatedBridge", files, overlay);
			LibraryBridges.Bridge bridge = name == null ? null : LibraryBridges.of(data, targets.get(0), library::readNode,
					itf -> readNode(files, itf + ".class"), itf -> implementors.getOrDefault(itf, 0), name);
			if (bridge == null) {
				// Interfaces of another library's (Adventure's, given to authlib's GameProfile): an adapter wraps the object (LIB-2).
				String adapterName = accessor ? null : freeClassName(aroundMixinPackage(config,
						header.name.substring(header.name.lastIndexOf('/') + 1) + "$FabricatedAdapter"), files, overlay);
				Set<String> taken = new HashSet<>(ducks.keySet());
				taken.addAll(adapted.keySet());
				LibraryAdapters.Adapter adapter = adapterName == null ? null : LibraryAdapters.of(data, targets.get(0), library::readNode, taken, adapterName);
				if (adapter == null) continue;
				overlay.put(adapterName + ".class", adapter.bytes());
				adapter.served().forEach(a -> adapted.put(a.itf(), a));
				if (all == skip) all = new TreeSet<>(skip);
				all.add(mixin);
				findings.add(new PreflightFinding(Severity.INFO, configName, header.name.replace('/', '.'), "Its target, " + targets.get(0).replace('/', '.')
						+ ", is a library class " + env.descriptor().loaderName() + " loads without mixin support: the interfaces the mixin gives it ("
						+ adapter.served().stream().map(a -> a.itf().replace('/', '.')).collect(Collectors.joining(", "))
						+ ") are served by a generated adapter, which the mod's casts of the class's objects to them wrap them in. The objects themselves"
						+ " don't implement them, so another mod checking one against them sees it doesn't", ""));
				continue;
			}
			overlay.put(name + ".class", bridge.bytes());
			bridge.ducks().forEach(d -> ducks.put(d.itf(), d));
			if (accessor) {
				servedAccessors.add(header.name.replace('/', '.'));
			} else {
				if (all == skip) all = new TreeSet<>(skip);
				all.add(mixin);
			}
			findings.add(new PreflightFinding(Severity.INFO, configName, header.name.replace('/', '.'), "Its target, " + targets.get(0).replace('/', '.')
					+ ", is a library class " + env.descriptor().loaderName() + " loads without mixin support: the interfaces the mixin gives it ("
					+ bridge.ducks().stream().map(d -> d.itf().replace('/', '.')).collect(Collectors.joining(", "))
					+ ") are served by a generated class, which uses the class's fields through reflection, and the mod's uses of them call that class", ""));
		}
		return all;
	}

	/** The interfaces LIB-1's bridges and LIB-2's adapters serve. */
	private static Set<String> served(Map<String, LibraryBridges.Duck> ducks, Map<String, LibraryAdapters.Adapted> adapted) {
		Set<String> served = new HashSet<>(ducks.keySet());
		served.addAll(adapted.keySet());
		return served;
	}

	/** Whether NeoForge loads the class outside its transforming class loader (a library's, not the game's). */
	private boolean isLibraryClass(String internalName) {
		try {
			return env.game().get(internalName) == null && env.untransformable().read(internalName) != null;
		} catch (IOException e) {
			return false;
		}
	}

	/** How many of the mod's classes implement or extend each interface, directly. */
	private static void countImplementors(Collection<String> modEntries, FileView files, Map<String, Integer> implementors) throws ArchiveException {
		for (String entry : modEntries) {
			if (!entry.endsWith(".class") || entry.startsWith("META-INF/")) continue;
			byte[] data = files.read(entry);
			if (data == null) continue;
			try {
				for (String itf : new ClassReader(data).getInterfaces()) implementors.merge(itf, 1, Integer::sum);
			} catch (RuntimeException e) {
				// Unreadable: translation reports it elsewhere.
			}
		}
		// Never empty once counted, so it is counted once.
		implementors.putIfAbsent("", 0);
	}

	/** {@code base}, or it with a number, when neither the mod nor the overlay has that class; null without a base. */
	private static String freeClassName(String base, FileView files, Map<String, byte[]> overlay) throws ArchiveException {
		if (base == null) return null;
		for (int n = 0; n < 100; n++) {
			String name = n == 0 ? base : base + n;
			if (!overlay.containsKey(name + ".class") && files.read(name + ".class") == null) return name;
		}
		return null;
	}

	/**
	 * {@code skip} plus the kept mixins that use an interface only a skipped mixin adds to its target (one of the mod's
	 * own interfaces): with the adding mixin gone, their casts to it would fail at runtime. Repeated until stable. An
	 * interface in {@code served} stays usable: a bridge serves it.
	 */
	private static Set<String> withDependents(String configName, MixinConfigFile config, Set<String> skip, FileView files,
			List<PreflightFinding> findings, Set<String> served) throws ArchiveException {
		if (skip.isEmpty()) return skip;
		Set<String> all = new TreeSet<>(skip);
		Map<String, String> addedBy = new HashMap<>();
		for (boolean grew = true; grew; ) {
			grew = false;
			for (String mixin : all) {
				byte[] data = files.read(config.internalName(mixin) + ".class");
				if (data == null) continue;
				for (String itf : new ClassReader(data).getInterfaces()) {
					if (files.read(itf + ".class") != null) addedBy.putIfAbsent(itf, mixin);
				}
			}
			// Still added when a kept mixin implements it too, or served by a bridge (LIB-1).
			addedBy.keySet().removeAll(served);
			for (String mixin : config.allMixins()) {
				byte[] data = all.contains(mixin) ? null : files.read(config.internalName(mixin) + ".class");
				if (data != null) addedBy.keySet().removeAll(List.of(new ClassReader(data).getInterfaces()));
			}
			for (String mixin : config.allMixins()) {
				if (all.contains(mixin)) continue;
				byte[] data = files.read(config.internalName(mixin) + ".class");
				if (data == null) continue;
				Set<String> uses = referencedClasses(data);
				for (Map.Entry<String, String> e : addedBy.entrySet()) {
					if (!uses.contains(e.getKey())) continue;
					all.add(mixin);
					findings.add(new PreflightFinding(Severity.WARN, configName, config.internalName(mixin).replace('/', '.'),
							"also left out: it uses " + e.getKey().replace('/', '.') + ", which only the skipped mixin " + e.getValue() + " adds", ""));
					grew = true;
					break;
				}
				if (grew) break;
			}
		}
		return all;
	}

	/**
	 * The mixins that use a class only an unsupported Fabric API module has (Continuity's on 1.21.11 use the renderer
	 * API): Mixin fails on such a class as it applies the mixin, so the mixin fails the mod, or is left out when its
	 * config's plugin may skip it at runtime or the config isn't required (Mixin goes on without it then).
	 */
	private List<PreflightFinding> unsupportedModuleUses(String configName, MixinConfigFile config, Set<String> skip, FileView files)
			throws ArchiveException {
		if (env.unsupportedPackages().isEmpty()) return List.of();
		List<PreflightFinding> found = new ArrayList<>();
		for (String mixin : config.mixinsFor(env.clientSide())) {
			if (skip.contains(mixin)) continue;
			byte[] data = files.read(config.internalName(mixin) + ".class");
			if (data == null) continue;
			for (String used : referencedClasses(data)) {
				int slash = used.lastIndexOf('/');
				String module = slash < 0 ? null : env.unsupportedPackages().get(used.substring(0, slash));
				if (module == null) continue;
				found.add(new PreflightFinding(config.plugin() == null && config.required() ? Severity.FAIL : Severity.LEFT_OUT, configName,
						config.internalName(mixin).replace('/', '.'),
						"uses " + used.replace('/', '.') + " from " + module + ", a Fabric API module that can't run on " + env.descriptor().loaderName() + " here",
						"Use the mod's " + env.descriptor().loaderName() + " build if it has one."));
				break;
			}
		}
		return found;
	}

	/** Every class a class file refers to: in its signature, members, instructions and annotations. */
	private static Set<String> referencedClasses(byte[] data) {
		Set<String> refs = new HashSet<>();
		// Into a ClassNode: a visitor that drops members would keep the remapper from visiting their code and annotations.
		new ClassReader(data).accept(new ClassRemapper(new ClassNode(), new Remapper() {
			@Override
			public String map(String internalName) {
				refs.add(internalName);
				return internalName;
			}
		}), ClassReader.SKIP_FRAMES);
		return refs;
	}

	/**
	 * The skip entries that apply to {@code configName}, for mixins it declares: {@code "config.json:Name"} (one config)
	 * or {@code "Name"} (every config) leaves out the whole mixin; {@code "Name#member"} only the methods and fields of
	 * that name in a mixin kept otherwise (when its other injections still work on NeoForge).
	 *
	 * @param matched the configured entries that name a mixin of the config
	 */
	record Skips(Set<String> mixins, Map<String, Set<String>> members, Set<String> matched) {
	}

	static Skips skipsFor(String configName, MixinConfigFile config, Set<String> configured) {
		Set<String> declared = new HashSet<>(config.allMixins());
		Set<String> mixins = new TreeSet<>();
		Map<String, Set<String>> members = new TreeMap<>();
		Set<String> matched = new HashSet<>();
		for (String s : configured) {
			String name = skipTarget(configName, s);
			if (name == null) continue;
			int hash = name.indexOf('#');
			String mixin = hash < 0 ? name : name.substring(0, hash);
			if (!declared.contains(mixin)) continue;
			matched.add(s);
			if (hash < 0) mixins.add(mixin);
			else members.computeIfAbsent(mixin, k -> new TreeSet<>()).add(name.substring(hash + 1));
		}
		members.keySet().removeAll(mixins);
		return new Skips(mixins, members, matched);
	}

	/**
	 * Notes each {@code skipMixins} entry that names no mixin of the mod, a likely typo. Only where every config the
	 * entry could apply to was read on this side: a client config's mixins aren't read on a dedicated server.
	 *
	 * @param checked the configs read on this side
	 */
	static void unmatchedSkips(Set<String> configured, Set<String> matched, List<MixinEntry> declared, Set<String> checked,
			List<PreflightFinding> findings) {
		Set<String> declaredConfigs = new HashSet<>();
		for (MixinEntry entry : declared) declaredConfigs.add(entry.config());
		for (String skip : new TreeSet<>(configured)) {
			if (matched.contains(skip)) continue;
			int colon = skip.indexOf(':');
			String configName = colon >= 0 ? skip.substring(0, colon) : null;
			boolean everywhere = configName != null ? checked.contains(configName) || !declaredConfigs.contains(configName)
					: checked.containsAll(declaredConfigs);
			if (!everywhere) continue;
			findings.add(new PreflightFinding(Severity.INFO, configName != null ? configName : "", null,
					"The skipMixins entry \"" + skip + "\" names no mixin of this mod; check its spelling", ""));
		}
	}

	/** The mixin part of a skip entry when it applies to {@code configName}, else null. */
	private static String skipTarget(String configName, String skip) {
		int colon = skip.indexOf(':');
		if (colon >= 0 && !skip.substring(0, colon).equals(configName)) return null;
		return colon >= 0 ? skip.substring(colon + 1) : skip;
	}

	/**
	 * {@code data} without the methods and fields named in {@code names} (a method name with its descriptor removes only
	 * that method); the names found are removed from {@code missing}. The class's stores to a field it leaves out go
	 * with the field, its initialiser among them (see {@link #withoutStores}): Mixin would point them at the target's
	 * field of that name, and write there, a constructor's initialiser after the target's own assignment
	 * (fabric-tag-api-v1's {@code remove}, whose empty list then replaced the platform's own list of a tag file's removals).
	 */
	static byte[] withoutMembers(byte[] data, Set<String> names, Set<String> missing) {
		ClassReader reader = new ClassReader(data);
		// A fresh constant pool, so nothing the removed members referred to is left behind (see withDependents).
		ClassWriter writer = new ClassWriter(0);
		Set<String> removedFields = new HashSet<>();
		reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
			private String className;
			private String superName;

			@Override
			public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
				className = name;
				this.superName = superName;
				super.visit(version, access, name, signature, superName, interfaces);
			}

			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				String exact = name + descriptor;
				if (names.contains(name) || names.contains(exact)) {
					missing.remove(name);
					missing.remove(exact);
					return null;
				}
				MethodVisitor kept = super.visitMethod(access, name, descriptor, signature, exceptions);
				// The class reader visits the fields first: the set is complete.
				if (kept == null || removedFields.isEmpty()) return kept;
				return new MethodNode(Opcodes.ASM9, access, name, descriptor, signature, exceptions) {
					@Override
					public void visitEnd() {
						withoutStores(this, className, superName, removedFields);
						accept(kept);
					}
				};
			}

			@Override
			public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
				if (!names.contains(name)) return super.visitField(access, name, descriptor, signature, value);
				missing.remove(name);
				removedFields.add(name + ":" + descriptor);
				return null;
			}
		}, 0);
		return writer.toByteArray();
	}

	/**
	 * {@code method} of class {@code owner} without its stores to {@code fields} ({@code name:descriptor}). In a
	 * constructor, a field initialiser's whole statement goes, from the {@code this} it loads after the call to the
	 * superclass's constructor or the previous field store, to its store: Mixin reads a mixin's initialisers as such
	 * statements, and refuses one ending other than in a field store. Anywhere else, and where the statement isn't plain
	 * (it reads a local or a parameter, jumps out, or a jump or handler leads into it), the store becomes pops of its
	 * operands, which leave the stack as the store would have.
	 */
	static void withoutStores(MethodNode method, String owner, String superName, Set<String> fields) {
		boolean constructor = method.name.equals("<init>");
		// Where the statement that the next field store ends begins: set once the superclass's constructor has run.
		AbstractInsnNode statement = null;
		for (AbstractInsnNode insn : method.instructions.toArray()) {
			if (constructor && insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESPECIAL && call.name.equals("<init>")
					&& statement == null && (call.owner.equals(superName) || call.owner.equals(owner))) {
				statement = insn.getNext();
				continue;
			}
			if (!(insn instanceof FieldInsnNode store) || (store.getOpcode() != Opcodes.PUTFIELD && store.getOpcode() != Opcodes.PUTSTATIC)) continue;
			AbstractInsnNode next = insn.getNext();
			if (store.owner.equals(owner) && fields.contains(store.name + ":" + store.desc)
					&& !(constructor && statement != null && store.getOpcode() == Opcodes.PUTFIELD && removeStatement(method, statement, store))) {
				InsnList pops = new InsnList();
				pops.add(new InsnNode(store.desc.equals("J") || store.desc.equals("D") ? Opcodes.POP2 : Opcodes.POP));
				if (store.getOpcode() == Opcodes.PUTFIELD) pops.add(new InsnNode(Opcodes.POP));
				method.instructions.insert(store, pops);
				method.instructions.remove(store);
			}
			if (statement != null && store.getOpcode() == Opcodes.PUTFIELD) statement = next;
		}
	}

	/** Removes the statement from {@code start} to {@code store} if it is a plain field initialiser; whether it did. */
	private static boolean removeStatement(MethodNode method, AbstractInsnNode start, FieldInsnNode store) {
		List<AbstractInsnNode> statement = new ArrayList<>();
		Set<LabelNode> labels = new HashSet<>();
		for (AbstractInsnNode insn = start; insn != store; insn = insn.getNext()) {
			if (insn == null) return false;
			statement.add(insn);
			if (insn instanceof LabelNode label) labels.add(label);
		}
		AbstractInsnNode first = statement.stream().filter(insn -> insn.getOpcode() >= 0).findFirst().orElse(null);
		if (!(first instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD || load.var != 0) return false;
		for (AbstractInsnNode insn : statement) {
			int opcode = insn.getOpcode();
			if (insn instanceof VarInsnNode local && (opcode != Opcodes.ALOAD || local.var != 0)) return false;
			if (insn instanceof IincInsnNode || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode) return false;
			if (insn instanceof JumpInsnNode jump && !labels.contains(jump.label)) return false;
			// A chained assignment, or a statement that ends before its store.
			if (opcode == Opcodes.DUP_X1 || opcode == Opcodes.DUP_X2 || opcode == Opcodes.DUP2_X1 || opcode == Opcodes.DUP2_X2
					|| (opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN) || opcode == Opcodes.ATHROW || opcode == Opcodes.RET) {
				return false;
			}
		}
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			if (labels.contains(block.start) || labels.contains(block.end) || labels.contains(block.handler)) return false;
		}
		// Nothing outside may jump into it; the labels something outside names (a line number, a local's range) stay.
		Set<LabelNode> named = new HashSet<>();
		for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
			if (insn == start) {
				insn = store;
				continue;
			}
			List<LabelNode> targets = new ArrayList<>();
			if (insn instanceof JumpInsnNode jump) targets.add(jump.label);
			if (insn instanceof TableSwitchInsnNode table) {
				targets.add(table.dflt);
				targets.addAll(table.labels);
			}
			if (insn instanceof LookupSwitchInsnNode lookup) {
				targets.add(lookup.dflt);
				targets.addAll(lookup.labels);
			}
			for (LabelNode target : targets) {
				if (labels.contains(target)) return false;
			}
			if (insn instanceof LineNumberNode line) named.add(line.start);
		}
		if (method.localVariables != null) {
			for (LocalVariableNode local : method.localVariables) {
				named.add(local.start);
				named.add(local.end);
			}
		}
		for (AbstractInsnNode insn : statement) {
			if (!(insn instanceof LabelNode label && named.contains(label))) method.instructions.remove(insn);
		}
		method.instructions.remove(store);
		return true;
	}

	private static ClassBytesSource classSource(FileView files) {
		return internalName -> files.read(internalName + ".class");
	}

	/**
	 * An access widener's or class tweaker's entries, each member under the name its line's owner gives it at runtime, by
	 * the owner and descriptor the file gives it in Intermediary's names. Remapping the file's text maps a member by its
	 * name alone, or by its owner only in a reference naming it ({@code Lowner;name:desc}), and a line names owner, member
	 * and descriptor apart. So two kinds of member kept the file's name, and the converter, finding no such member, left
	 * the line out: one Intermediary leaves under its official name and the runtime renames (Forge 43 has
	 * {@code GlStateManager.BLEND} as {@code f_84066_}, whose line in ImmediatelyFast 1.4 let its read of the field throw
	 * IllegalAccessError, CORPUS-130), and an intermediary name the runtime gives apart per owner (REMAP-5's record
	 * component, whose field and accessor SRG names apart; REMAP-7). Fabric's widener changes only the named class's own
	 * members, so a member is the owner's: a field its own, a method its own or, for an override, the one the supertype
	 * Intermediary lists it at gives it. A line naming a member its owner hasn't got keeps the file's name, and the converter
	 * leaves it out, though the owner have a member of the name another class gives it (NeoForge 1.21.1's
	 * {@code ClientInformation} has a field named as {@code ServerPlayer}'s {@code field_28860}).
	 *
	 * @param remapped     the file, its text remapped
	 * @param intermediary the same file in the mod's own names
	 * @param game         the game's classes' supertypes, by intermediary name
	 */
	static AccessWidenerFile withOwnersMembers(AccessWidenerFile remapped, AccessWidenerFile intermediary, MappingTable table, Supertypes game) {
		Map<Integer, String> runtimeNames = new HashMap<>();
		Map<String, String> walked = new HashMap<>();
		for (AccessWidenerFile.Entry e : intermediary.entries()) {
			// A name every owner gives alike is the remapped text's already.
			if (e.kind() == AccessWidenerFile.Kind.CLASS || table.mapMemberFlat(e.name()) != null) continue;
			String runtime = e.kind() == AccessWidenerFile.Kind.METHOD ? ownersMethod(e.owner(), e.name(), e.descriptor(), table, game, walked)
					: table.mapPlainField(e.owner(), e.name());
			if (runtime == null && e.kind() == AccessWidenerFile.Kind.FIELD) runtime = table.ownQualifiedMember(e.owner(), e.name(), e.descriptor());
			if (runtime != null) runtimeNames.put(e.line(), runtime);
		}
		if (runtimeNames.isEmpty()) return remapped;
		List<AccessWidenerFile.Entry> entries = new ArrayList<>(remapped.entries().size());
		boolean renamed = false;
		for (AccessWidenerFile.Entry e : remapped.entries()) {
			String runtime = runtimeNames.get(e.line());
			if (runtime == null || runtime.equals(e.name())) {
				entries.add(e);
			} else {
				entries.add(new AccessWidenerFile.Entry(e.access(), e.kind(), e.owner(), runtime, e.descriptor(), e.line()));
				renamed = true;
			}
		}
		return !renamed ? remapped
				: new AccessWidenerFile(remapped.format(), remapped.namespace(), List.copyOf(entries), remapped.injectedInterfaces(), remapped.enumExtensions());
	}

	/**
	 * The runtime name of a method an access widener's line names (intermediary owner and descriptor), or null: its owner's
	 * own, else, for an override, the one the nearest supertype Intermediary lists it at gives it.
	 *
	 * @param walked the names the walks of the owners' supertypes found (null where none), by owner, name and descriptor:
	 *               a file naming a method of a class many times walks them once
	 */
	private static String ownersMethod(String owner, String name, String desc, MappingTable table, Supertypes game, Map<String, String> walked) {
		String plain = table.ownPlainMethod(owner, name, desc);
		if (plain != null || !table.isQualifiedMember(name, desc)) return plain;
		String key = owner + '.' + name + desc;
		if (walked.containsKey(key)) return walked.get(key);
		String found = walk(owner, name, desc, table, game);
		walked.put(key, found);
		return found;
	}

	private static String walk(String owner, String name, String desc, MappingTable table, Supertypes game) {
		ArrayDeque<String> types = new ArrayDeque<>();
		Set<String> seen = new HashSet<>();
		types.add(owner);
		seen.add(owner);
		while (!types.isEmpty()) {
			String type = types.poll();
			String runtime = table.ownQualifiedMember(type, name, desc);
			if (runtime != null) return runtime;
			List<String> supertypes = game.of(type);
			if (supertypes == null) continue;
			for (String supertype : supertypes) {
				if (seen.add(supertype)) types.add(supertype);
			}
		}
		return null;
	}

	private void checkNamespace(String namespace, Candidate candidate) throws TranslationException {
		boolean ok = switch (env.namespace()) {
			case INTERMEDIARY -> namespace.equals("intermediary") || namespace.equals("named");
			case OFFICIAL -> namespace.equals("official") || namespace.equals("named");
		};
		if (!ok) {
			throw new TranslationException("Access widener of " + candidate.id() + " uses the '" + namespace
					+ "' namespace, so the mod was built for a different Minecraft version",
					"Install the build of " + candidate.id() + " made for Minecraft " + env.minecraftVersion() + ".");
		}
	}

	/**
	 * A class tweaker's enum extensions only declare the constants the mod's enum mixins add: Mixin adds them, from
	 * 0.17.1 (pre-flight checks the mixins themselves), or NeoForge's loader, from the mod's enum extension file
	 * ({@code extended}, ENUM-1), whatever the Mixin version. A constant no enum mixin adds on this side (a client enum's,
	 * on a server) isn't added or read here either.
	 */
	private void checkEnumExtensions(AccessWidenerFile tweaker, Candidate candidate, List<EnumExtensions.Entry> extended, Set<String> enumTargets)
			throws TranslationException {
		if (MixinCompat.supportsEnumExtensions(env.runtimeMixinVersion())) return;
		Set<String> added = extended.stream().map(e -> e.enumName() + "." + e.name()).collect(Collectors.toSet());
		if (tweaker.enumExtensions().stream().anyMatch(e -> enumTargets.contains(e.target()) && !added.contains(e.target() + "." + e.constant()))) {
			throw new TranslationException(candidate.id() + " adds enum constants with Mixin's enum extensions, which need Mixin 0.17.1 or later;"
					+ " this " + env.descriptor().loaderName() + " runs Mixin " + env.runtimeMixinVersion(), "Update " + env.descriptor().loaderName() + ", or use a build of " + candidate.id() + " made for it.");
		}
	}

	/**
	 * A mixin config asking for a newer MixinExtras than NeoForge ships ({@code mixinextras.minVersion}, which a config
	 * takes from its parent when it sets none) would stop the game as MixinExtras reads it. When the releases in between
	 * only fixed bugs its mixins run the same without ({@link MixinCompat#onlyFixesUpTo}), it asks for NeoForge's instead
	 * (MIXEXT-2: Freecam, which asks for the MixinExtras it is built with); otherwise the mod is disabled (MIXEXT-1, on
	 * NeoForge 21.11, which ships 0.5.3). Returns the config as it will load.
	 */
	private MixinConfigFile checkMixinExtras(Candidate candidate, String configName, MixinConfigFile config, MixinConfigFile parent,
			Collection<String> entries, Function<String, ClassNode> classes, List<String> notes) throws TranslationException {
		Object settings = config.tree().containsKey("mixinextras") || parent == null ? config.tree().get("mixinextras") : parent.tree().get("mixinextras");
		String running = env.mixinExtrasVersion();
		if (running == null || !(settings instanceof Map<?, ?> map) || !(map.get("minVersion") instanceof String required)
				|| !MixinCompat.needsNewerMixinExtras(required, running)) return config;
		boolean fixesOnly = MixinCompat.onlyFixesUpTo(required, running);
		String severalPoints = fixesOnly ? redirectAtSeveralPoints(config, entries, classes) : null;
		if (fixesOnly && severalPoints == null) {
			notes.add("Its mixin config " + configName + " asks for MixinExtras " + required + "; it runs with " + env.descriptor().loaderName() + "'s " + running
					+ ", as the releases since only fixed bugs its mixins don't meet");
			return config.requiringMixinExtras(running);
		}
		String why = severalPoints != null ? " (" + severalPoints + " has a @Redirect at several injection points, which MixinExtras reads from 0.5.5)" : "";
		throw new TranslationException(candidate.id() + "'s mixin config " + configName + " requires MixinExtras " + required
				+ " or later; this " + env.descriptor().loaderName() + " ships MixinExtras " + running + why,
				"Update " + env.descriptor().loaderName() + " if a newer build ships it, or use a build of " + candidate.id() + " made for this one.");
	}

	/**
	 * A mixin config declaring a compatibility level the running Mixin doesn't know (LEVEL-1: Fabric API for 26.x declares
	 * JAVA_25 and Forge 64 to 67 run Mixin 0.8.7, whose levels end at JAVA_21), or one above the Java the game runs on
	 * (LEVEL-2: a JAVA_21 config on Forge 47's Java 17), would stop the game as Mixin reads it. It declares the level it can
	 * load at instead ({@link MixinCompat#loadableLevel}). Returns the config as it will load.
	 */
	private MixinConfigFile checkCompatibilityLevel(String configName, MixinConfigFile config, List<String> notes) {
		int declared = MixinCompat.compatibilityLevel(config.tree().get("compatibilityLevel"));
		int level = MixinCompat.loadableLevel(declared, env.runtimeMixinVersion(), env.minecraftVersion());
		if (level == declared) return config;
		notes.add("Its mixin config " + configName + " declares compatibility level JAVA_" + declared + ", which " + env.descriptor().loaderName()
				+ "'s Mixin " + env.runtimeMixinVersion() + " on Minecraft " + env.minecraftVersion() + " can't set; it loads at JAVA_" + level);
		return config.withCompatibilityLevel("JAVA_" + level);
	}

	/**
	 * A class in the config's package (its listed mixins and those its plugin may add) with a {@code @Redirect} whose
	 * {@code at} is an array of several points, which MixinExtras reads only from 0.5.5 (an array of one becomes a single
	 * point, MIX-1), dotted; or null.
	 */
	private static String redirectAtSeveralPoints(MixinConfigFile config, Collection<String> entries, Function<String, ClassNode> classes) {
		String prefix = config.internalName("");
		for (String entry : entries) {
			if (!entry.startsWith(prefix) || !entry.endsWith(".class")) continue;
			ClassNode node = classes.apply(entry.substring(0, entry.length() - ".class".length()));
			if (node == null) continue;
			for (MethodNode method : node.methods) {
				AnnotationNode redirect = Annotations.find(method, REDIRECT);
				if (redirect != null && Annotations.value(redirect, "at") instanceof List<?> points && points.size() > 1) return node.name.replace('/', '.');
			}
		}
		return null;
	}

	/**
	 * The refmaps of the mod's mixin configs: those its metadata lists, and those at the jar's root it doesn't, which a mod
	 * can add to Mixin itself (ReplayMod does: its refmaps, left in intermediary names, stopped the 1.21.11 client, REMAP-2).
	 */
	private static Set<String> collectRefmapPaths(FabricModMetadata md, SafeArchive archive) throws ArchiveException {
		Set<String> configs = new LinkedHashSet<>();
		for (MixinEntry entry : md.compatHints().mixinsOr(md.mixins())) configs.add(entry.config());
		for (String name : archive.entryNames()) {
			if (name.endsWith(".json") && name.indexOf('/') < 0 && !name.equals("fabric.mod.json")) configs.add(name);
		}
		Set<String> refmaps = new TreeSet<>();
		for (String config : configs) {
			String json = archive.readText(config);
			if (json == null) continue;
			try {
				MixinConfigFile cfg = MixinConfigFile.parse(json);
				if (cfg.refmap() != null && cfg.mixinPackage() != null) refmaps.add(cfg.refmap());
			} catch (JsonException ignored) {
				// a listed config's problem is reported when the config is processed; another JSON file isn't a config
			}
		}
		return refmaps;
	}

	/** The overlay's manifest: Fabricated's own attribute, then those the platform's descriptor needs. */
	private static byte[] overlayManifest(String neoId, Map<String, String> platform) {
		Manifest manifest = new Manifest();
		manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
		manifest.getMainAttributes().putValue("Fabricated-Translated-Mod", neoId);
		platform.forEach(manifest.getMainAttributes()::putValue);
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			manifest.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static byte[] jarBytes(Map<String, byte[]> files) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		DeterministicJarWriter.write(out, files);
		return out.toByteArray();
	}

	/** Whether the installed classes a cached translation's pre-flight read are as they were (an installed mod may have changed). */
	private boolean installedUnchanged(TranslationCache.Entry entry) {
		if (!(entry.metadata().get("installedClasses") instanceof Map<?, ?> classes)) return true;
		try {
			for (Map.Entry<?, ?> c : classes.entrySet()) {
				if (!env.installed().fingerprint(String.valueOf(c.getKey())).equals(c.getValue())) return false;
			}
			return true;
		} catch (IOException e) {
			return false;
		}
	}

	/** The translation a cache entry holds; null where it holds what no translation makes, for the mod to be translated again. */
	private TranslatedMod fromCache(Candidate candidate, String neoId, TranslationCache.Entry entry) {
		Map<String, Object> meta = entry.metadata();
		List<String> notes = new ArrayList<>();
		if (meta.get("notes") instanceof List<?> list) list.forEach(o -> notes.add(String.valueOf(o)));
		List<PreflightFinding> findings = new ArrayList<>();
		if (meta.get("findings") instanceof List<?> list) {
			for (Object o : list) {
				if (o instanceof Map<?, ?> m) findings.add(findingFromJson(m));
			}
		}
		List<InjectedInterface> injections = new ArrayList<>();
		if (meta.get("injectedInterfaces") instanceof List<?> list) {
			for (Object o : list) {
				if (o instanceof Map<?, ?> m) injections.add(injectionFromJson(m));
			}
		}
		List<DefaultBridge> bridges = new ArrayList<>();
		if (meta.get("defaultBridges") instanceof List<?> list) {
			for (Object o : list) {
				if (o instanceof Map<?, ?> m) bridges.add(bridgeFromJson(m));
			}
		}
		Set<String> environmentClasses = new TreeSet<>();
		if (meta.get("environmentClasses") instanceof List<?> list) list.forEach(o -> environmentClasses.add(String.valueOf(o)));
		Set<String> overridable = new TreeSet<>();
		if (meta.get("overridableMethods") instanceof List<?> list) list.forEach(o -> overridable.add(String.valueOf(o)));
		Set<String> seams = new TreeSet<>();
		if (meta.get("restoredSeams") instanceof List<?> list) list.forEach(o -> seams.add(String.valueOf(o)));
		// An entry no translation made (another build's, an edited file) is dropped, and the mod translated again: a bridge the
		// class then declared could call any of its methods, and an invoker pointed at a bridge no class declares stops the
		// game as Mixin applies it (LEAVE-6).
		Map<InvokerBridge, List<String>> invokers = invokerBridgesFromJson(meta, entry.file(overlay(neoId)));
		if (invokers == null) return null;
		int at = meta.get("accessTransformers") instanceof Number n ? n.intValue() : 0;
		Path jar = entry.has(remapped(neoId)) ? entry.file(remapped(neoId)) : candidate.path();
		return new TranslatedMod(candidate, neoId, jar, entry.file(overlay(neoId)), List.copyOf(findings), at, List.copyOf(notes),
				List.copyOf(injections), List.copyOf(bridges), Set.copyOf(environmentClasses), Set.copyOf(overridable), Set.copyOf(seams),
				Collections.unmodifiableMap(invokers), true, 0);
	}

	private static Map<String, Object> findingToJson(PreflightFinding f) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("severity", f.severity().name());
		m.put("config", f.config());
		m.put("mixin", f.mixin());
		m.put("message", f.message());
		m.put("suggestion", f.suggestion());
		return m;
	}

	private static PreflightFinding findingFromJson(Map<?, ?> m) {
		Severity severity;
		try {
			severity = Severity.valueOf(String.valueOf(m.get("severity")));
		} catch (IllegalArgumentException e) {
			severity = Severity.INFO;
		}
		return new PreflightFinding(severity, String.valueOf(m.get("config")), m.get("mixin") instanceof String s ? s : null,
				String.valueOf(m.get("message")), String.valueOf(m.get("suggestion")));
	}

	/**
	 * A config's first mixin of this side whose class file is of a newer Java than the game runs, named with that Java;
	 * null for none (JAVA-1). Mixin raises the class version of a class it changes to its mixin's, and the JVM then can't
	 * load that class: Ledger 1.3.18 for 1.20.1, built for Java 21 without saying so in its {@code depends}, stopped a
	 * Forge 47 server on Java 17 as {@code LivingEntity} loaded. A config with a plugin is passed over, as the plugin may
	 * leave such mixins out: lattice 1.3, which Axiom nests, is a Java 17 mod whose plugin applies its Java 21 mixins on
	 * Minecraft 1.20.5 and later only.
	 */
	private String newerJavaMixin(MixinConfigFile config, FileView mod) throws ArchiveException {
		if (config.plugin() != null) return null;
		for (String mixin : config.mixinsFor(env.clientSide())) {
			String newer = newerJavaClass(config.internalName(mixin), mod);
			if (newer != null) return newer;
		}
		return null;
	}

	/** The mod's first entrypoint class of a newer Java than the game runs, named with that Java; null for none (JAVA-1). */
	private static String newerJavaEntrypoint(FabricModMetadata md, FileView mod) throws ArchiveException {
		for (List<EntrypointSpec> specs : md.entrypoints().values()) {
			for (EntrypointSpec spec : specs) {
				int member = spec.value().indexOf("::");
				String newer = newerJavaClass((member < 0 ? spec.value() : spec.value().substring(0, member)).replace('.', '/'), mod);
				if (newer != null) return newer;
			}
		}
		return null;
	}

	/**
	 * A class of the mod whose class file is of a newer Java than the game runs, as "name is a class of Java N"; null
	 * otherwise. Read from the class file's header, which every Java's class files have, ASM's or not.
	 */
	private static String newerJavaClass(String internalName, FileView mod) throws ArchiveException {
		byte[] data = mod.read(internalName + ".class");
		if (data == null || data.length < 8) return null;
		int java = ((data[6] & 0xFF) << 8 | data[7] & 0xFF) - 44;
		return java > Runtime.version().feature() ? internalName.replace('/', '.') + " is a class of Java " + java : null;
	}

	/** Why a mod built for a newer Java than the game runs is disabled (JAVA-1). */
	private static TranslationException newerJava(String what) {
		int running = Runtime.version().feature();
		return new TranslationException("Built for a newer Java: " + what + ", which this game's Java " + running + " can't load",
				"Install the mod's build for Java " + running + ", or run the game on the Java the mod needs.");
	}

	/**
	 * Reads classes as the mod will load: the game's and installed jars' first, then the mod's; memoised, null when absent.
	 * {@link #outline} serves what reads only a class's access, supertypes and members' names and access (default
	 * bridges, hidden defaults, detached supers): the class without its code, a fraction of a large game class's tree.
	 */
	private final class ClassLookup {
		private final FileView mod;
		private final Map<String, Optional<ClassNode>> whole = new HashMap<>();
		private final Map<String, Optional<ClassNode>> outlines = new HashMap<>();

		ClassLookup(FileView mod) {
			this.mod = mod;
		}

		ClassNode node(String name) {
			return whole.computeIfAbsent(name, n -> read(n, ClassReader.SKIP_FRAMES)).orElse(null);
		}

		/** The class as {@link #node} read it, where it did; else read without its code. */
		ClassNode outline(String name) {
			Optional<ClassNode> read = whole.get(name);
			return (read != null ? read : outlines.computeIfAbsent(name, n -> read(n, ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES))).orElse(null);
		}

		private Optional<ClassNode> read(String name, int installedOptions) {
			ClassNode node = env.installedIndex().readNode(name, installedOptions);
			if (node != null) return Optional.of(node);
			try {
				byte[] data = mod.read(name + ".class");
				if (data == null) return Optional.empty();
				node = new ClassNode();
				new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);
				return Optional.of(node);
			} catch (ArchiveException | RuntimeException e) {
				// An unreadable class only goes unchecked here; reading the jar reports it.
				return Optional.empty();
			}
		}
	}

	/**
	 * The first intermediary class name ({@code net/minecraft/class_1234}) a config's mixins target, or null. Those are
	 * the names obfuscated Minecraft versions run Fabric mods with; unobfuscated ones (26.x) have none of them, and Mixin
	 * fails on such a mixin as it applies it (OBF-1: a 1.21.11 build Modrinth lists for 26.2).
	 */
	private String intermediaryTarget(MixinConfigFile config, Function<String, ClassNode> classes) {
		for (String mixin : config.mixinsFor(env.clientSide())) {
			ClassNode node = classes.apply(config.internalName(mixin));
			if (node == null) continue;
			for (String target : mixinTargets(node)) if (INTERMEDIARY_CLASS.matcher(target).matches()) return target;
		}
		return null;
	}

	/** The classes a mixin's {@code @Mixin} names, as internal names. */
	static List<String> mixinTargets(ClassNode mixin) {
		AnnotationNode ann = Annotations.find(mixin.invisibleAnnotations, mixin.visibleAnnotations, Annotations.MIXIN);
		return ann == null ? new ArrayList<>() : mixinTargets(ann);
	}

	/** The classes a {@code @Mixin} annotation names, as internal names. */
	static List<String> mixinTargets(AnnotationNode ann) {
		List<String> targets = new ArrayList<>();
		if (Annotations.value(ann, "value") instanceof List<?> types) {
			for (Object t : types) if (t instanceof Type type) targets.add(type.getInternalName());
		}
		if (Annotations.value(ann, "targets") instanceof List<?> names) {
			for (Object n : names) if (n instanceof String name) targets.add(name.replace('.', '/'));
		}
		return targets;
	}

	private static void addBridges(List<DefaultBridge> found, List<String> added, Set<DefaultBridge> bridges, List<String> notes) {
		for (DefaultBridge bridge : found) {
			if (!bridges.add(bridge)) continue;
			notes.add(bridge.target().replace('/', '.') + " gets " + bridge.name() + bridge.descriptor() + ", calling "
					+ bridge.owner().replace('/', '.') + "'s default, unless a mixin declares it: an interface the mod adds to it ("
					+ String.join(", ", added).replace('/', '.') + ") brings another default of that method, and the JVM can't choose between two");
		}
	}

	private static Map<String, Object> bridgeToJson(DefaultBridge b) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("target", b.target());
		m.put("owner", b.owner());
		m.put("name", b.name());
		m.put("descriptor", b.descriptor());
		return m;
	}

	private static DefaultBridge bridgeFromJson(Map<?, ?> m) {
		return new DefaultBridge(String.valueOf(m.get("target")), String.valueOf(m.get("owner")), String.valueOf(m.get("name")),
				String.valueOf(m.get("descriptor")));
	}

	private static Map<String, Object> invokerBridgeToJson(InvokerBridge b, List<String> invokers) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("target", b.target());
		m.put("vanillaName", b.vanillaName());
		m.put("descriptor", b.descriptor());
		m.put("method", b.method());
		m.put("methodDescriptor", b.methodDescriptor());
		m.put("parameter", b.parameter());
		m.put("constant", b.constant());
		m.put("invokers", invokers);
		return m;
	}

	private static InvokerBridge invokerBridgeFromJson(Map<?, ?> m) {
		return new InvokerBridge(text(m, "target"), text(m, "vanillaName"), text(m, "descriptor"), text(m, "method"), text(m, "methodDescriptor"),
				m.get("parameter") instanceof Number n ? n.intValue() : -1, text(m, "constant"));
	}

	/** A text value of a cache record, or null where it has none. */
	private static String text(Map<?, ?> m, String key) {
		return m.get(key) instanceof String s ? s : null;
	}

	/**
	 * Every invoker pointed at a bridge, with the bridge's name, and whether a game class declares it for that invoker
	 * (LEAVE-6) rather than the in-game mod adding it or the invoker being left out.
	 */
	private static List<Map<String, Object>> pointedToJson(Map<String, String> pointed, Map<InvokerBridge, List<String>> invokers) {
		Set<String> declared = new HashSet<>();
		invokers.forEach((bridge, users) -> users.forEach(u -> declared.add(u + " -> " + bridge.name())));
		List<Map<String, Object>> out = new ArrayList<>();
		pointed.forEach((invoker, bridge) -> {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("invoker", invoker);
			m.put("bridge", bridge);
			m.put("declared", declared.contains(invoker + " -> " + bridge));
			out.add(m);
		});
		return out;
	}

	/**
	 * The bridges a cache entry's record holds, each with its invokers; null where the record is none a translation makes:
	 * a bridge malformed ({@link InvokerBridge#malformed}), either list missing, an invoker a game class declares a bridge
	 * for without that bridge in the record, or an invoker of the overlay's mixins pointed at a bridge the record doesn't
	 * list (by its method and the bridge's name: the mixin's own name may have been moved).
	 */
	private static Map<InvokerBridge, List<String>> invokerBridgesFromJson(Map<String, Object> meta, Path overlay) {
		if (!(meta.get("invokerBridges") instanceof List<?> listed) || !(meta.get("pointedInvokers") instanceof List<?> pointed)) return null;
		Map<InvokerBridge, List<String>> invokers = new LinkedHashMap<>();
		Set<String> served = new HashSet<>();
		for (Object o : listed) {
			InvokerBridge bridge = o instanceof Map<?, ?> m ? invokerBridgeFromJson(m) : null;
			if (bridge == null || bridge.malformed() != null || !(((Map<?, ?>) o).get("invokers") instanceof List<?> names)) return null;
			List<String> users = new ArrayList<>();
			for (Object n : names) {
				if (!(n instanceof String user)) return null;
				users.add(user);
				served.add(user + " -> " + bridge.name());
			}
			invokers.put(bridge, List.copyOf(users));
		}
		Set<String> keys = new HashSet<>();
		for (Object o : pointed) {
			if (!(o instanceof Map<?, ?> m) || text(m, "invoker") == null || text(m, "bridge") == null || !(m.get("declared") instanceof Boolean declared)) return null;
			String invoker = text(m, "invoker");
			if (declared && !served.contains(invoker + " -> " + text(m, "bridge"))) return null;
			int at = invoker.indexOf("@Invoker ");
			if (at < 0) return null;
			keys.add(InvokerBridge.pointedKey(invoker.substring(at + "@Invoker ".length()), text(m, "bridge")));
		}
		byte[] marker = InvokerBridge.NAME_PREFIX.getBytes(StandardCharsets.ISO_8859_1);
		try (SafeArchive archive = SafeArchive.open(overlay, ArchiveLimits.DEFAULTS)) {
			for (String name : archive.classEntryNames()) {
				byte[] data = archive.read(name);
				if (data == null || !contains(data, marker)) continue;
				if (!keys.containsAll(InvokerBridge.pointedAtBridges(data))) return null;
			}
		} catch (IOException | RuntimeException e) {
			return null;
		}
		return invokers;
	}

	/** Whether {@code data} holds {@code wanted}. */
	private static boolean contains(byte[] data, byte[] wanted) {
		return new String(data, StandardCharsets.ISO_8859_1).contains(new String(wanted, StandardCharsets.ISO_8859_1));
	}

	private static Map<String, Object> injectionToJson(InjectedInterface i) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("target", i.target());
		m.put("interface", i.interfaceName());
		m.put("signature", i.genericSignature());
		m.put("line", i.line());
		return m;
	}

	private static InjectedInterface injectionFromJson(Map<?, ?> m) {
		return new InjectedInterface(String.valueOf(m.get("target")), String.valueOf(m.get("interface")),
				String.valueOf(m.get("signature")), m.get("line") instanceof Number n ? n.intValue() : 0);
	}


	/**
	 * A contact URL NeoForge can take. FML parses {@code displayURL} and {@code issueTrackerURL} with
	 * {@code new URL(...)} when it reads the mod file, and a malformed one makes the whole file invalid (an error that
	 * stops the game). Fabric doesn't validate contact URLs, so "github.com/x/y" without a scheme is common; it is left
	 * out instead.
	 */
	static String url(String value, String what, List<String> notes) {
		if (value == null || value.isBlank()) return null;
		try {
			java.net.URI uri = new java.net.URI(value.strip());
			if (uri.getScheme() == null) throw new java.net.URISyntaxException(value, "no scheme");
			uri.toURL();
			return uri.toString();
		} catch (java.net.URISyntaxException | java.net.MalformedURLException | IllegalArgumentException e) {
			notes.add("Left out the contact " + what + " URL \"" + value + "\": NeoForge only accepts complete URLs");
			return null;
		}
	}

	/**
	 * A {@code pack.mcmeta} as Fabric reads it: without the top-level sections only NeoForge reads ({@code neoforge:...}).
	 * Jars built for both loaders carry their NeoForge build's there, such as overlays gated by that build's own
	 * condition types, which NeoForge then fails to read for the Fabric build. Null when there is none to leave out, or
	 * the file isn't a JSON object (the game reports it as before).
	 */
	static byte[] withoutNeoForgeSections(byte[] packMetadata) {
		Map<String, Object> root;
		try {
			root = Json.parseObject(new String(packMetadata, StandardCharsets.UTF_8));
		} catch (JsonException e) {
			return null;
		}
		if (!root.keySet().removeIf(key -> key.startsWith("neoforge:"))) return null;
		return Json.write(root, true).getBytes(StandardCharsets.UTF_8);
	}

	/**
	 * A data file as Fabric reads it: without the conditions only NeoForge reads ({@code neoforge:conditions}, wherever
	 * they are). Jars built for both loaders carry their NeoForge build's, naming that build's own condition types, which
	 * NeoForge then fails to read for the Fabric build (Tectonic's worldgen modifiers, DATA-1); the Fabric build's own
	 * conditions ({@code fabric:load_conditions}) still apply. Null when there are none, or the file isn't JSON.
	 */
	static byte[] withoutNeoForgeConditions(byte[] data) {
		String text = new String(data, StandardCharsets.UTF_8);
		if (!text.contains(NEOFORGE_CONDITIONS)) return null;
		Object root;
		try {
			root = Json.parse(text, text.length(), Json.DEFAULT_MAX_DEPTH);
		} catch (JsonException e) {
			return null;
		}
		return withoutKey(root, NEOFORGE_CONDITIONS) ? Json.write(root, true).getBytes(StandardCharsets.UTF_8) : null;
	}

	/** Removes {@code key} from every object in a parsed JSON value; whether there was one. */
	private static boolean withoutKey(Object value, String key) {
		boolean removed = false;
		if (value instanceof Map<?, ?> map) {
			removed = map.containsKey(key);
			map.remove(key);
			for (Object v : map.values()) removed |= withoutKey(v, key);
		} else if (value instanceof List<?> list) {
			for (Object v : list) removed |= withoutKey(v, key);
		}
		return removed;
	}

	/**
	 * What NeoForge mods read from a mod's {@code [modproperties]} where Fabric mods read a custom value or an
	 * entrypoint: every custom value under its own name (Jade's settings), and the classes {@link Interop} has a
	 * property for (Sodium's options page).
	 */
	static Map<String, Object> modProperties(FabricModMetadata md, List<String> notes) {
		Map<String, Object> properties = customValues(md);
		properties.putAll(Interop.properties(md.entrypoints(), notes));
		return properties;
	}

	/**
	 * The custom values NeoForge mods read as keys of a mod's {@code mods.toml}: the namespaced ones, the form libraries
	 * give per-mod settings in on both loaders. Sodium for NeoForge reads {@code sodium:options} from the mod's entry and
	 * Lithium for NeoForge {@code lithium:options} from the file's top level, so they go in both; none of NeoForge's own
	 * keys has a colon.
	 */
	static Map<String, Object> options(FabricModMetadata md) {
		Map<String, Object> options = customValues(md);
		options.keySet().removeIf(key -> key.indexOf(':') <= 0);
		return options;
	}

	/**
	 * A mod's custom values as values a {@code mods.toml} can hold: strings, numbers, booleans, arrays and tables. TOML has
	 * no null, so a null is left out, in a table or an array too.
	 */
	static Map<String, Object> customValues(FabricModMetadata md) {
		Map<String, Object> values = new LinkedHashMap<>();
		md.customValues().forEach((key, value) -> {
			Object plain = plain(value);
			if (plain != null) values.put(key, plain);
		});
		return values;
	}

	private static Object plain(CustomValue value) {
		return switch (value.getType()) {
			case STRING -> value.getAsString();
			case NUMBER -> value.getAsNumber();
			case BOOLEAN -> value.getAsBoolean();
			case NULL -> null;
			case ARRAY -> {
				List<Object> list = new ArrayList<>();
				for (CustomValue element : value.getAsArray()) {
					Object plain = plain(element);
					if (plain != null) list.add(plain);
				}
				yield list;
			}
			case OBJECT -> {
				Map<String, Object> table = new LinkedHashMap<>();
				for (Map.Entry<String, CustomValue> entry : value.getAsObject()) {
					Object plain = plain(entry.getValue());
					if (plain != null) table.put(entry.getKey(), plain);
				}
				yield table;
			}
		};
	}
}
