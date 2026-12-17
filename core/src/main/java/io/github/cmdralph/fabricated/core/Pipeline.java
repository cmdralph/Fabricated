package io.github.cmdralph.fabricated.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricated.core.accesswidener.AccessWidenerFile.InjectedInterface;
import io.github.cmdralph.fabricated.core.archive.ArchiveException;
import io.github.cmdralph.fabricated.core.archive.Hashing;
import io.github.cmdralph.fabricated.core.archive.SafeArchive;
import io.github.cmdralph.fabricated.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.bytecode.InstalledClasses;
import io.github.cmdralph.fabricated.core.bytecode.SeamConflicts;
import io.github.cmdralph.fabricated.core.bytecode.VanillaSeams;
import io.github.cmdralph.fabricated.core.cache.TranslationCache;
import io.github.cmdralph.fabricated.core.config.FabricatedConfig;
import io.github.cmdralph.fabricated.core.json.JsonException;
import io.github.cmdralph.fabricated.core.metadata.CompatHints;
import io.github.cmdralph.fabricated.core.metadata.CustomValueImpl;
import io.github.cmdralph.fabricated.core.metadata.FabricModMetadata;
import io.github.cmdralph.fabricated.core.metadata.FabricModMetadata.EntrypointSpec;
import io.github.cmdralph.fabricated.core.mixin.InvokerBridge;
import io.github.cmdralph.fabricated.core.mixin.MixinConfigFile;
import io.github.cmdralph.fabricated.core.mixin.MixinFailures;
import io.github.cmdralph.fabricated.core.mixin.NativeModMixins;
import io.github.cmdralph.fabricated.core.mixin.PlatformCoremods;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding.Severity;
import io.github.cmdralph.fabricated.core.mixin.RestoredFields;
import io.github.cmdralph.fabricated.core.remap.GameMethods;
import io.github.cmdralph.fabricated.core.remap.JarRemapper;
import io.github.cmdralph.fabricated.core.remap.LazyMappingTable;
import io.github.cmdralph.fabricated.core.remap.MappingException;
import io.github.cmdralph.fabricated.core.remap.MappingTable;
import io.github.cmdralph.fabricated.core.remap.Supertypes;
import io.github.cmdralph.fabricated.core.report.DiagnosticsBlock;
import io.github.cmdralph.fabricated.core.report.KnownLimits;
import io.github.cmdralph.fabricated.core.report.LaunchPhases;
import io.github.cmdralph.fabricated.core.report.Report;
import io.github.cmdralph.fabricated.core.report.Report.ModRow;
import io.github.cmdralph.fabricated.core.report.Report.Status;
import io.github.cmdralph.fabricated.core.resolve.Candidate;
import io.github.cmdralph.fabricated.core.resolve.CandidateScanner;
import io.github.cmdralph.fabricated.core.resolve.CompatPlan;
import io.github.cmdralph.fabricated.core.resolve.DependencyResolver;
import io.github.cmdralph.fabricated.core.resolve.DownloadedMods;
import io.github.cmdralph.fabricated.core.resolve.FabricApiPlan;
import io.github.cmdralph.fabricated.core.resolve.LoadOrderings;
import io.github.cmdralph.fabricated.core.runtime.FabricLoaderRuntime;
import io.github.cmdralph.fabricated.core.runtime.MappingResolvers;
import io.github.cmdralph.fabricated.core.runtime.ModContainerImpl;
import io.github.cmdralph.fabricated.core.translate.DefaultBridge;
import io.github.cmdralph.fabricated.core.translate.JarClassSource;
import io.github.cmdralph.fabricated.core.translate.LinkageAnalysis;
import io.github.cmdralph.fabricated.core.translate.MixinCompat;
import io.github.cmdralph.fabricated.core.metadata.ModIds;
import io.github.cmdralph.fabricated.core.translate.ModTranslator;
import io.github.cmdralph.fabricated.core.translate.PackageGuard;
import io.github.cmdralph.fabricated.core.translate.PlatformDescriptor;
import io.github.cmdralph.fabricated.core.translate.Interop;
import io.github.cmdralph.fabricated.core.translate.TranslatedMod;
import io.github.cmdralph.fabricated.core.translate.TranslationEnvironment;
import io.github.cmdralph.fabricated.core.translate.TranslationEnvironment.Namespace;
import io.github.cmdralph.fabricated.core.translate.TranslationException;
import io.github.cmdralph.fabricated.fabricloader.version.SemanticVersionImpl;
import io.github.cmdralph.fabricated.fabricloader.version.VersionParser;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModOrigin;

/**
 * The complete discovery-time pipeline, independent of NeoForge: scan, filter, resolve, translate,
 * guard packages, analyse linkage, and build the Fabric Loader runtime. The platform glue supplies the
 * inputs, installs {@link Result#runtime()} as the global {@code FabricLoader}, and hands the outputs to
 * NeoForge.
 */
public final class Pipeline {
	/**
	 * Fabric Loader version Fabricated reports for {@code fabricloader} dependencies: the newest release whose public API
	 * {@code :fabric-loader-api} reproduces (0.20.1's is 0.19.5's, unchanged).
	 */
	public static final String FABRIC_LOADER_COMPAT_VERSION = "0.20.1";

	/**
	 * A NeoForge mod NeoForge's own discovery found, or one nested in a mod file it found.
	 *
	 * @param properties its mod properties ({@code [modproperties.<id>]} in its mods.toml) as plain values (strings,
	 *                   numbers, booleans, lists and maps): Fabric code sees them as the mod's custom values, which is how
	 *                   NeoForge mods speak to Fabric code (Sodium's {@code fabric-renderer-api-v1:contains_renderer}
	 *                   makes Fabric API's default renderer stand down)
	 * @param files      its jar (or directory), the root of its container's files to Fabric code (multi-loader mods find
	 *                   their own files through Fabric's API when it is present); for a mod nested in another file, that
	 *                   file
	 */
	public record NeoForgeMod(String id, String version, String displayName, Map<String, Object> properties, List<Path> files) {
		/** The mod property listing the Fabric mod ids a NeoForge mod provides (Sodium provides Indium). */
		public static final String PROVIDES = "fabric:provides";

		public NeoForgeMod {
			properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
			files = List.copyOf(files);
		}

		/** The Fabric mod ids it provides. */
		public List<String> provides() {
			if (!(properties.get(PROVIDES) instanceof List<?> ids)) return List.of();
			return ids.stream().filter(String.class::isInstance).map(String.class::cast).toList();
		}
	}

	/** Supplies the intermediary mapping table on demand (only for obfuscated versions). */
	@FunctionalInterface
	public interface MappingSupplier {
		/**
		 * @param mojangMappingsPath the {@code mojangMappingsPath} setting (null to find the file NeoForge's installer left)
		 * @return how to load the table, and a hash identifying it
		 */
		Mappings get(TranslationCache cache, String mojangMappingsPath) throws MappingException, IOException;
	}

	/**
	 * A mapping table and its identity hash.
	 *
	 * @param table loads the table, when a translation, pre-flight or a mod's mapping resolver first needs it: a launch
	 *              whose translations all come from the cache may need none (PERF-2)
	 * @param hash  identifies the table without loading it (cache keys hold it)
	 */
	public record Mappings(LazyMappingTable.Loader table, String hash) {
	}

	/**
	 * Inputs from the platform.
	 *
	 * @param cache               the launch's cache, created from {@code config}
	 * @param mixinExtrasVersion  the MixinExtras version NeoForge runs, provided to Fabric mods as {@code mixinextras}
	 *                            (as Fabric Loader does), or null when unknown
	 * @param fabricatedBuild     a digest of Fabricated's own code and data (empty when unknown): a cached translation
	 *                            or linkage result is reused only by the build that made it, whether or not the release
	 *                            version changed
	 * @param gameFiles           Minecraft's files as NeoForge loads them: the root of the {@code minecraft} mod
	 * @param fabricatedFiles     Fabricated's in-game mod: the root of the mods it provides (Fabric Loader, the native
	 *                            Fabric API modules)
	 * @param platformPackages    packages owned by NeoForge, Minecraft, libraries and Fabricated's own jars
	 * @param nativeApiClasses    classes of Fabricated's native Fabric API implementation
	 * @param nativeApiInterfaces interfaces Fabricated's own mixins add to game classes, read only when needed
	 * @param installedClasses    the classes of Fabricated's Fabric API and of the NeoForge mods, which Fabric mixins may target
	 */
	public record Input(
			Path gameDir,
			Path configDir,
			FabricatedConfig config,
			TranslationCache cache,
			List<Path> fabricJars,
			String minecraftVersion,
			String neoForgeVersion,
			boolean clientSide,
			Namespace namespace,
			String runtimeMixinVersion,
			String mixinExtrasVersion,
			String lowestMixinBehavior,
			String fabricatedVersion,
			String fabricatedBuild,
			boolean development,
			ClassBytesSource gameClasses,
			List<Path> gameFiles,
			VanillaGame vanillaGame,
			List<Path> fabricatedFiles,
			ClassBytesSource untransformableClasses,
			Set<String> platformPackages,
			FabricApiPlan fabricApiPlan,
			ClassBytesSource nativeApiClasses,
			Supplier<Map<String, List<String>>> nativeApiInterfaces,
			List<NeoForgeMod> neoForgeMods,
			InstalledClasses installedClasses,
			MappingSupplier mappings,
			String[] launchArguments,
			PlatformDescriptor descriptor) {
	}

	/**
	 * Vanilla's code of the game, which pre-flight reads to tell where NeoForge's patches moved an injection point
	 * (VANILLA-1).
	 *
	 * @param classes  vanilla's classes, or {@link ClassBytesSource#EMPTY} when they weren't found
	 * @param location where they were read from, or where they were looked for
	 */
	public record VanillaGame(ClassBytesSource classes, String location) {
		public static final VanillaGame NONE = new VanillaGame(ClassBytesSource.EMPTY, "not looked for");
	}

	/**
	 * A translated mod that will be handed to NeoForge.
	 *
	 * @param packages          what its module leaves out of its jar and serves from other mods' jars ({@link PackageGuard})
	 * @param pluginAnnotations what to add to its scan data for the NeoForge builds of other mods to find its plugins
	 */
	public record LoadedMod(TranslatedMod translated, PackageGuard.Decision packages, List<Interop.Annotation> pluginAnnotations) {
	}

	/**
	 * Pipeline output.
	 *
	 * @param injectedInterfaces the interface injections of {@code mods}, by target class (immutable: class loading reads
	 *                           it from any thread)
	 * @param defaultBridges     the default method bridges of {@code mods}, by target class (immutable)
	 * @param environmentClasses the classes of {@code mods} with {@code @Environment} annotations (immutable)
	 * @param overridableMethods the game methods {@code mods} override that the platform made final, by class (immutable)
	 * @param providedElsewhere  the Fabric API modules another mod provides ({@link #providedElsewhere}): Fabricated's own
	 *                           copies of these stand down
	 * @param instanceHandlers   the static handlers of other mods' mixins into {@code mods}' classes to apply as instance
	 *                           handlers, by mixin class ({@link NativeModMixins}, immutable)
	 * @param restoredSeams      the game classes in which {@code mods}' mixins hook vanilla methods put back as they load
	 *                           ({@link VanillaSeams}, SEAM-1; immutable)
	 * @param invokerBridges     the methods game classes declare as they load for {@code mods}' invokers of vanilla methods
	 *                           the platform gave a parameter vanilla's never had, by target class ({@link InvokerBridge},
	 *                           LEAVE-6), each with its invokers ({@code "<mod>: <mixin> @Invoker <method>"}; immutable)
	 */
	public record Result(
			FabricatedConfig config,
			List<LoadedMod> mods,
			Map<String, List<InjectedInterface>> injectedInterfaces,
			Map<String, List<DefaultBridge>> defaultBridges,
			Set<String> environmentClasses,
			Map<String, Set<String>> overridableMethods,
			FabricLoaderRuntime runtime,
			Map<String, ModContainerImpl> containers,
			Report report,
			Set<String> dependencyFailures,
			Set<String> providedElsewhere,
			Map<String, Set<String>> instanceHandlers,
			Set<String> restoredSeams,
			Map<String, Map<InvokerBridge, List<String>>> invokerBridges) {

		Result(FabricatedConfig config, List<LoadedMod> mods, FabricLoaderRuntime runtime, Map<String, ModContainerImpl> containers,
				Report report, Set<String> dependencyFailures, Set<String> providedElsewhere, Map<String, Set<String>> instanceHandlers) {
			this(config, List.copyOf(mods), injectedInterfacesOf(mods), defaultBridgesOf(mods), environmentClassesOf(mods),
					overridableMethodsOf(mods), runtime, containers, report, dependencyFailures, Set.copyOf(providedElsewhere), Map.copyOf(instanceHandlers),
					mods.stream().flatMap(m -> m.translated().restoredSeams().stream()).collect(Collectors.toUnmodifiableSet()), invokerBridgesOf(mods));
		}

		/**
		 * This result with {@code modules} among those another mod provides too: the modules beyond the plan's that the
		 * platform glue found provided ({@link #providedElsewhere(FabricApiPlan, Collection, List)}), whose bridges in the
		 * in-game mod stand down as well.
		 */
		public Result alsoProvidedElsewhere(Collection<String> modules) {
			if (providedElsewhere.containsAll(modules)) return this;
			Set<String> all = new LinkedHashSet<>(providedElsewhere);
			all.addAll(modules);
			return new Result(config, mods, injectedInterfaces, defaultBridges, environmentClasses, overridableMethods, runtime, containers,
					report, dependencyFailures, Set.copyOf(all), instanceHandlers, restoredSeams, invokerBridges);
		}

		/**
		 * This result without the given mods (by Fabric id), which NeoForge refused to load: their classes will never
		 * exist, so their interface injections and environment classes must not apply to anything.
		 */
		public Result without(Set<String> fabricIds) {
			List<LoadedMod> kept = mods.stream().filter(m -> !fabricIds.contains(m.translated().candidate().id())).toList();
			return new Result(config, kept, runtime, containers, report, dependencyFailures, providedElsewhere, instanceHandlers);
		}

		private static Map<String, List<InjectedInterface>> injectedInterfacesOf(List<LoadedMod> mods) {
			Map<String, List<InjectedInterface>> injections = new HashMap<>();
			for (LoadedMod mod : mods) {
				for (InjectedInterface ii : mod.translated().injectedInterfaces()) {
					injections.computeIfAbsent(ii.target(), k -> new ArrayList<>()).add(ii);
				}
			}
			injections.replaceAll((target, list) -> List.copyOf(list));
			return Map.copyOf(injections);
		}

		/**
		 * The mods' invoker bridges by target class, each once with all its invokers: two mods invoking the same method share
		 * one. Ordered as the mods are, so a class declares them in the same order each launch.
		 */
		private static Map<String, Map<InvokerBridge, List<String>>> invokerBridgesOf(List<LoadedMod> mods) {
			Map<String, Map<InvokerBridge, List<String>>> bridges = new LinkedHashMap<>();
			for (LoadedMod mod : mods) {
				mod.translated().invokerBridges().forEach((bridge, invokers) -> {
					List<String> users = bridges.computeIfAbsent(bridge.target(), k -> new LinkedHashMap<>()).computeIfAbsent(bridge, k -> new ArrayList<>());
					for (String invoker : invokers) users.add(mod.translated().candidate().id() + ": " + invoker);
				});
			}
			Map<String, Map<InvokerBridge, List<String>>> frozen = new LinkedHashMap<>();
			bridges.forEach((target, byBridge) -> {
				Map<InvokerBridge, List<String>> copy = new LinkedHashMap<>();
				byBridge.forEach((bridge, users) -> copy.put(bridge, List.copyOf(users)));
				frozen.put(target, Collections.unmodifiableMap(copy));
			});
			return Collections.unmodifiableMap(frozen);
		}

		private static Map<String, List<DefaultBridge>> defaultBridgesOf(List<LoadedMod> mods) {
			Map<String, List<DefaultBridge>> bridges = new HashMap<>();
			for (LoadedMod mod : mods) {
				for (DefaultBridge bridge : mod.translated().defaultBridges()) {
					List<DefaultBridge> list = bridges.computeIfAbsent(bridge.target(), k -> new ArrayList<>());
					if (!list.contains(bridge)) list.add(bridge);
				}
			}
			bridges.replaceAll((target, list) -> List.copyOf(list));
			return Map.copyOf(bridges);
		}

		private static Set<String> environmentClassesOf(List<LoadedMod> mods) {
			Set<String> classes = new HashSet<>();
			for (LoadedMod mod : mods) classes.addAll(mod.translated().environmentClasses());
			return Set.copyOf(classes);
		}

		private static Map<String, Set<String>> overridableMethodsOf(List<LoadedMod> mods) {
			Map<String, Set<String>> methods = new HashMap<>();
			for (LoadedMod mod : mods) {
				for (String entry : mod.translated().overridableMethods()) {
					int space = entry.indexOf(' ');
					methods.computeIfAbsent(entry.substring(0, space), k -> new HashSet<>()).add(entry.substring(space + 1));
				}
			}
			methods.replaceAll((owner, set) -> Set.copyOf(set));
			return Map.copyOf(methods);
		}
	}

	/** What is known about other people's Fabric mods (a mod's NeoForge build, when installed, is used before this is looked at). */
	private static final CompatPlan COMPAT = CompatPlan.builtin();
	/** The report's section of the mixins the linkage analysis left out. */
	private static final String NEEDING_UNLOADED = "Mixins left out (they need a Fabric mod that isn't loading)";
	/** The report's section of the mixins left out as they failed in the last launch, as Mixin applied them (APPLY-1). */
	static final String FAILED_LAST_LAUNCH = "Mixins left out (they failed as Mixin applied them in the last launch)";

	/** A mod the platform provides (Minecraft, Java, Fabric Loader, Fabricated, native Fabric API modules). */
	private record Builtin(String id, String version, String name, List<String> aliases) {
	}

	/** Why a mod was disabled. */
	private record Drop(String reason, String suggestion, Candidate candidate) {
	}

	private final Input in;
	/** {@link Input#gameClasses}, each class read once: pre-flight, translation and the linkage checks read the game's again and again. */
	private final ClassBytesSource gameClassFiles;
	private final FabricatedConfig config;
	private final FabricApiPlan plan;
	private final Report report;
	private final EnvType side;
	/** NeoForge mods, one per id (the newest). */
	private final List<NeoForgeMod> neoForgeMods;
	/** NeoForge mods by id, and by the NeoForge form of each id they provide. */
	private final Map<String, NeoForgeMod> neoMods = new LinkedHashMap<>();
	/** The plan's Fabric API modules another mod provides ({@link #providedElsewhere}). */
	private final Map<String, NeoForgeMod> providedElsewhere;
	private final List<Builtin> builtins;
	/** Fabric mods installed for the other side only: a dependency on one is no requirement here, as on Fabric. */
	private final List<Candidate> otherSide = new ArrayList<>();
	/** Compat patches already reported as ignored ("mod target"): patches are worked out again every round. */
	private final Set<String> ignoredPatches = new HashSet<>();
	/** The mixins that failed as Mixin applied them in an earlier launch, by Fabric mod id and then {@code skipMixins} entry. */
	private final Map<String, Map<String, MixinFailures.Failure>> failedLastLaunch = new HashMap<>();
	/** Where the run's time goes, in the report (a launch with everything cached still scans and checks). */
	private final LaunchPhases phases = new LaunchPhases();

	private Pipeline(Input in) {
		this.in = in;
		this.gameClassFiles = in.gameClasses().memoised();
		this.config = in.config();
		this.plan = in.fabricApiPlan();
		this.report = new Report(in.fabricatedVersion());
		this.side = in.clientSide() ? EnvType.CLIENT : EnvType.SERVER;
		Map<String, NeoForgeMod> byId = newestById(in.neoForgeMods());
		this.neoForgeMods = List.copyOf(byId.values());
		neoMods.putAll(withProvides(byId));
		this.providedElsewhere = providedElsewhere(plan, neoForgeMods);
		this.builtins = new ArrayList<>(builtins(in, providedElsewhere.keySet()));
	}

	/**
	 * The plan's Fabric API modules another mod provides, by module id: a mod whose id is the module's (Forgified Fabric
	 * API's modules, Sodium's bundled ones) or that lists the module among the ids it provides. That mod provides the
	 * module, as only one copy of its packages can load, and Fabricated's own copy of a native module stands down: the
	 * platform glue leaves its classes, mixins and bridges out.
	 */
	public static Map<String, NeoForgeMod> providedElsewhere(FabricApiPlan plan, List<NeoForgeMod> neoForgeMods) {
		return providedElsewhere(plan, List.of(), neoForgeMods);
	}

	/**
	 * {@link #providedElsewhere(FabricApiPlan, List)} for the plan's modules and the other modules {@code more} names:
	 * those parts of Fabricated's in-game mod serve beyond the plan's ({@code NativeModules.modules()}: Forge 47's fuel
	 * hook serves fabric-content-registries-v0, which Fabricated passes through), which stand down for a provider too.
	 */
	public static Map<String, NeoForgeMod> providedElsewhere(FabricApiPlan plan, Collection<String> more, List<NeoForgeMod> neoForgeMods) {
		Map<String, NeoForgeMod> byNeoId = withProvides(newestById(neoForgeMods));
		Set<String> modules = new LinkedHashSet<>();
		for (FabricApiPlan.Module module : plan.modules().values()) modules.add(module.id());
		modules.addAll(more);
		Map<String, NeoForgeMod> provided = new LinkedHashMap<>();
		for (String module : modules) {
			NeoForgeMod provider = byNeoId.get(ModIds.toNeoForgeId(module));
			if (provider != null) provided.put(module, provider);
		}
		return provided;
	}

	/** Each NeoForge mod by id: a mod file may nest a copy of a mod found elsewhere, and NeoForge loads the newest. */
	private static Map<String, NeoForgeMod> newestById(List<NeoForgeMod> mods) {
		Map<String, NeoForgeMod> byId = new LinkedHashMap<>();
		for (NeoForgeMod m : mods) byId.merge(m.id(), m, (a, b) -> parseVersion(b.version()).compareTo(parseVersion(a.version())) > 0 ? b : a);
		return byId;
	}

	/** The mods by id and by the ids they provide (NeoForge ids), an id a mod has taking precedence over a provided one. */
	private static Map<String, NeoForgeMod> withProvides(Map<String, NeoForgeMod> byId) {
		Map<String, NeoForgeMod> all = new LinkedHashMap<>(byId);
		for (NeoForgeMod m : byId.values()) {
			for (String alias : m.provides()) all.putIfAbsent(ModIds.toNeoForgeId(alias), m);
		}
		return all;
	}

	public static Result run(Input in) {
		return new Pipeline(in).run();
	}

	/**
	 * Where this launch records a Fabric mod's mixin that fails as Mixin applies it, for the next to leave out
	 * (APPLY-1): the platform's glue records it as the launch stops; {@link #run} reads it.
	 */
	public static MixinFailures.Log mixinFailures(Input in) {
		return new MixinFailures.Log(MixinFailures.file(in.gameDir()),
				new MixinFailures.Launch(in.fabricatedVersion(), in.fabricatedBuild(), in.minecraftVersion(), in.neoForgeVersion()));
	}

	/** The launch as Fabricated's diagnostics block names it ({@link DiagnosticsBlock}): the loader and the versions. */
	public static DiagnosticsBlock.Launch launch(Input in) {
		return new DiagnosticsBlock.Launch(in.descriptor().loaderName(), in.neoForgeVersion(), in.minecraftVersion(), in.fabricatedVersion());
	}

	/**
	 * What the platform's glue needs as a launch stops on a Fabric mod's failure: where it records a mixin that failed
	 * as Mixin applied it (APPLY-1), the launch the diagnostics block names, and whether the platform's Mixin names a
	 * mixin's mod in the handlers it merges ({@link PlatformDescriptor#mixinNamesMods}).
	 */
	public record Diagnostics(MixinFailures.Log mixinFailures, DiagnosticsBlock.Launch launch, boolean mixinNamesMods) {
	}

	public static Diagnostics diagnostics(Input in) {
		return new Diagnostics(mixinFailures(in), launch(in), in.descriptor().mixinNamesMods());
	}

	/** What the diagnostics block says of a Fabric mod ({@link DiagnosticsBlock}): its id, name, version and jar. */
	public static DiagnosticsBlock.Mod diagnosed(Candidate c) {
		return new DiagnosticsBlock.Mod(c.id(), c.metadata().getName(), c.version(), c.origin());
	}

	private static List<Builtin> builtins(Input in, Set<String> providedElsewhere) {
		List<Builtin> list = new ArrayList<>();
		list.add(new Builtin("minecraft", in.minecraftVersion(), "Minecraft", List.of()));
		list.add(new Builtin("java", Integer.toString(Runtime.version().feature()), "Java " + Runtime.version().feature(), List.of()));
		list.add(new Builtin("fabricloader", FABRIC_LOADER_COMPAT_VERSION, "Fabric Loader (provided by Fabricated)", List.of("fabric-loader")));
		list.add(new Builtin(ModIds.FABRICATED, in.fabricatedVersion(), "Fabricated", List.of()));
		if (in.mixinExtrasVersion() != null) {
			list.add(new Builtin("mixinextras", in.mixinExtrasVersion(), "MixinExtras (provided by " + in.descriptor().loaderName() + ")", List.of("mixin_extras")));
		}
		for (FabricApiPlan.Module m : in.fabricApiPlan().modules().values()) {
			if (m.plan() == FabricApiPlan.Plan.NATIVE && !providedElsewhere.contains(m.id())) {
				list.add(new Builtin(m.id(), m.version(), m.id() + " (provided by Fabricated)", List.of()));
			}
		}
		return List.copyOf(list);
	}

	private Result run() {
		report.environment("Minecraft", in.minecraftVersion())
				.environment(in.descriptor().loaderName(), in.neoForgeVersion())
				.environment("Side", in.clientSide() ? "client" : "dedicated server")
				.environment("Fabric mod namespace", in.namespace() == Namespace.INTERMEDIARY ? "intermediary (remapped to Mojang names)" : "Mojang names (no remapping)")
				.environment("Mixin", in.runtimeMixinVersion())
				.environment("MixinExtras", in.mixinExtrasVersion() != null ? in.mixinExtrasVersion() : "not found")
				.environment("Vanilla game code", in.vanillaGame().location())
				.environment("Fabricated build", in.fabricatedBuild().isEmpty() ? "unknown" : in.fabricatedBuild())
				.environment("Java", Runtime.version().toString())
				.environment("Fabric API plan", plan.fabricApiVersion())
				.environment("Fabric Loader API", FABRIC_LOADER_COMPAT_VERSION);
		config.warnings().forEach(w -> report.line("Configuration warnings", w));

		CandidateScanner scanner = new CandidateScanner(in.cache(), config.limits(), in.descriptor().loaderName(), in.descriptor().absentLibraryPackages());
		CandidateScanner.Result scan = scanner.scan(in.fabricJars());
		// The jars the loaders among them downloaded in an earlier launch join the scan, as jars of the mods folder do.
		List<DownloadedMods.Download> downloads = DownloadedMods.of(scan.candidates().stream().map(Candidate::id).filter(this::mayLoad).toList(),
				in.gameDir(), in.minecraftVersion());
		if (!downloads.isEmpty()) {
			List<Path> jars = new ArrayList<>(in.fabricJars());
			Instant now = Instant.now();
			for (DownloadedMods.Download d : downloads) {
				jars.add(d.jar());
				report.line(DownloadedMods.SECTION, d.name() + ": " + d.jar().getFileName() + ", which " + d.loader() + " downloaded, loads as a Fabric mod;"
						+ " " + d.loader() + " leaves it to load so, without applying its automatic updates");
				if (d.stale(now)) {
					report.line(DownloadedMods.STALE_SECTION, d.name() + "'s jar " + d.jar() + " is " + Duration.between(d.modified(), now).toDays()
							+ " days old, and " + d.loader() + " doesn't update it while Fabricated loads it. To update it, delete that file: the next"
							+ " launch downloads the current one, and the launch after that loads it.");
				}
			}
			scan = scanner.scan(jars);
		}
		scan.rejected().forEach(r -> report.mod(new ModRow(r.origin(), "", "", Status.REJECTED, r.reason(), "Make sure this is an unmodified Fabric mod jar for this Minecraft version.")));
		scan.notes().forEach(n -> report.line("Discovery notes", n));
		List<Candidate> eligible = withoutOrphanedDownloads(filter(scan.candidates()), downloads, scan.candidates());
		phases.end("scan");
		loadMixinFailures(scan.candidates());
		for (FabricApiPlan.Module m : plan.modules().values()) {
			NeoForgeMod provider = providedElsewhere.get(m.id());
			if (provider != null) {
				report.mod(new ModRow(m.id(), provider.version(), provider.displayName(), Status.PROVIDED_BY_MOD, m.plan() == FabricApiPlan.Plan.NATIVE
						? "Fabricated's own copy of this module stands down: only one copy of its packages can load" : "", ""));
			} else if (m.plan() == FabricApiPlan.Plan.NATIVE) {
				report.mod(new ModRow(m.id(), m.version(), "Fabricated", Status.PROVIDED_NATIVELY, "", ""));
			}
		}
		// The installed Fabric API's modules the plan doesn't list, which a mod of the platform provides (filter skipped them).
		for (Candidate c : scan.candidates()) {
			if (plan.module(c.id()) != null || c.parentId() == null || !plan.isFabricApiModule(c.parentId())) continue;
			NeoForgeMod provider = neoMods.get(ModIds.toNeoForgeId(c.id()));
			if (provider != null) report.mod(new ModRow(c.id(), provider.version(), provider.displayName(), Status.PROVIDED_BY_MOD, "", ""));
		}

		LazyMappingTable mappingTable = null;
		String mappingsHash = "none";
		// Without Fabric mods to translate the table isn't needed; skip building it (it takes a few seconds).
		if (in.namespace() == Namespace.INTERMEDIARY && !eligible.isEmpty()) {
			try {
				Mappings m = in.mappings().get(in.cache(), config.mojangMappingsPath());
				mappingTable = new LazyMappingTable(m.table());
				mappingsHash = m.hash();
			} catch (MappingException | IOException e) {
				for (Candidate c : eligible) {
					report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.DISABLED, "Minecraft's official mapping file is unavailable: " + e.getMessage(),
							"Reinstall " + in.descriptor().loaderName() + " with its installer (it leaves the mapping files among the libraries), or set \"mojangMappingsPath\" in config/fabricated.json."));
				}
				eligible = List.of();
			}
		}
		FabricLoaderRuntime runtime = new FabricLoaderRuntime(side, in.gameDir(), in.configDir(), in.minecraftVersion(), in.development(),
				mappingTable != null ? MappingResolvers.intermediary(mappingTable) : MappingResolvers.identity(), in::launchArguments);
		phases.end("mappings");
		if (eligible.isEmpty()) return timed(assemble(runtime, new Rounds()));

		// The game as the platform's own transformers leave it as it loads, as Mixin sees it (CORPUS-61), and as Fabricated's
		// own mixins leave it: with the vanilla fields they restore, which Fabric mods use (PIP-1).
		PlatformCoremods coremods = in.descriptor().coremods(in.minecraftVersion());
		if (!coremods.isEmpty()) {
			report.environment(in.descriptor().loaderName() + "'s code transformers", "pre-flight reads the game as they leave it (the spawn calls of "
					+ coremods.redirectedClasses() + " classes through " + in.descriptor().loaderName() + "'s event hook, fields read through its getters)");
		}
		RestoredFields restored = RestoredFields.of(in.fabricatedFiles());
		// With vanilla's methods the platform took out (SEAM-1), and its calls the platform makes through its extensions and
		// hooks (SEAM-3, SEAM-4), put back where Fabric mods' mixins hook them, as they then load, but in the classes where a
		// native mod's mixin hooks the platform's code that would move, left as the platform has them.
		ClassBytesSource platformGame = coremods.over(gameClassFiles);
		Map<String, SeamConflicts.Conflict> keptSeams = SeamConflicts.of(platformGame, in.installedClasses(), in.cache(), String.join("|",
				in.fabricatedVersion(), in.fabricatedBuild(), in.minecraftVersion(), in.neoForgeVersion(), in.clientSide() ? "client" : "server"));
		keptSeams.forEach((owner, conflict) -> {
			boolean calls = VanillaSeams.putsBackCalls(owner);
			report.environment("Vanilla's " + (calls ? "calls" : "methods") + " not put back in " + owner.substring(owner.lastIndexOf('/') + 1),
					conflict.describe(in.descriptor().loaderName(), calls ? "vanilla's calls" : "vanilla's method") + "; Fabric mods' hooks of them find nothing there"
							+ " (" + VanillaSeams.findings(owner) + ")");
		});
		// A class whose rewrite throws is read, and loads, as the platform has it: the report names it, with what it threw.
		Map<String, String> seamFailures = new java.util.concurrent.ConcurrentSkipListMap<>();
		// Kept as read: the platform's transformers and the fields put back change classes as they are read.
		ClassBytesSource gameClasses = restored.over(VanillaSeams.over(platformGame, keptSeams.keySet(),
				(owner, failure) -> seamFailures.putIfAbsent(owner, String.valueOf(failure)))).memoised();
		ClassIndex game = new ClassIndex(gameClasses);
		// Mixins into the Fabric mods' classes are checked too, against those classes as they will load: on 1.21.11
		// remapped from intermediary names, as translating each mod remaps it.
		List<SafeArchive> opened = new ArrayList<>();
		LazyMappingTable table = mappingTable;
		// The packages the installed jars hold, the platform's, the game's, the libraries' and the mods' (a jar's own lookup
		// tells only class by class): pre-flight names a @Pseudo mixin whose target is missing from one of them (PRE-37).
		Set<String> heldPackages = new HashSet<>(in.platformPackages());
		eligible.forEach(c -> heldPackages.addAll(c.packages()));
		InstalledClasses installed = in.installedClasses().with(fabricJars(eligible, opened, table == null ? null : () -> {
			MappingTable loaded = table.table();
			return new JarRemapper(loaded, Supertypes.ofRuntime(game::supertypes, loaded), GameMethods.ofClasses(game::readNode));
		})).withPackages(heldPackages);
		TranslationEnvironment env = new TranslationEnvironment(in.minecraftVersion(), in.neoForgeVersion(), in.clientSide(), in.namespace(),
				in.runtimeMixinVersion(), in.mixinExtrasVersion(), in.lowestMixinBehavior(), in.fabricatedVersion() + " " + in.fabricatedBuild(), mappingTable, mappingsHash, game, in.untransformableClasses(),
				// In the game's names: on 1.21.11 the loader reads the obfuscated jar through Mojang's mappings.
				in.vanillaGame().classes(), installed, installed.isEmpty() ? game : new ClassIndex(gameClasses.or(installed)), unsupportedPackages(scan.candidates()),
				in.descriptor(), restored.bridgedFields(), keptSeams);
		phases.end("game classes");
		Rounds rounds = new Rounds();
		try {
			rounds.run(scan.candidates(), eligible, resolver(), new ModTranslator(env, in.cache(), config.limits()));
			// Only where the running Mixin refuses a static @Inject handler for an instance method (Forge 47's, CORPUS-87).
			if (MixinCompat.exactStaticInjects(in.runtimeMixinVersion())) {
				rounds.instanceHandlers = NativeModMixins.instanceHandlers(installed, line -> report.line("Other mods' mixins into Fabric mods", line));
			}
		} finally {
			synchronized (opened) {
				for (SafeArchive archive : opened) {
					try {
						archive.close();
					} catch (IOException e) {
						// Read only; nothing to lose.
					}
				}
			}
		}
		seamFailures.forEach((owner, failure) -> {
			boolean calls = VanillaSeams.putsBackCalls(owner);
			report.environment("Vanilla's " + (calls ? "calls" : "methods") + " not put back in " + owner.substring(owner.lastIndexOf('/') + 1),
					"putting " + (calls ? "vanilla's calls" : "vanilla's method") + " back failed as pre-flight read the class (" + failure + "), so it is read, and"
							+ " loads, as " + in.descriptor().loaderName() + " has it; Fabric mods' hooks of them find nothing there (" + VanillaSeams.findings(owner) + ")");
		});
		if (mappingTable != null) {
			MappingTable loaded = mappingTable.loaded();
			report.environment("Mappings", loaded != null ? loaded.classCount() + " classes, " + loaded.memberCount() + " members"
					: "not read: every Fabric mod's translation came from the cache (read when a mod first maps a name)");
		}
		phases.end("translation");
		return timed(assemble(runtime, rounds));
	}

	/** The result, once its phases' times are in its report. */
	private Result timed(Result result) {
		phases.end("assembly");
		report.line(LaunchPhases.SECTION, "Fabric mods: " + phases + " (" + phases.totals() + ")");
		return result;
	}

	/** Makes a remapper to runtime names. */
	@FunctionalInterface
	private interface RemapperSource {
		JarRemapper get() throws MappingException;
	}

	/** {@code source}'s remapper, made by the first call (a failure to make it is {@code source}'s at each call). */
	private static RemapperSource once(RemapperSource source) {
		return new RemapperSource() {
			private JarRemapper made;

			@Override
			public synchronized JarRemapper get() throws MappingException {
				if (made == null) made = source.get();
				return made;
			}
		};
	}

	/**
	 * The classes of the Fabric mods about to load, for pre-flight. A jar is opened only when a lookup names a class in
	 * one of its packages, then kept open until translation ends ({@code opened}).
	 *
	 * @param remapper makes the remapper of each class read to runtime names (1.21.11), when the first is read, or null
	 *                 where the jars have them (26.x)
	 */
	private List<InstalledClasses.Jar> fabricJars(List<Candidate> candidates, List<SafeArchive> opened, RemapperSource remapper) {
		RemapperSource base = remapper == null ? null : once(remapper);
		List<InstalledClasses.Jar> jars = new ArrayList<>();
		for (Candidate c : candidates) {
			Supplier<SafeArchive> archive = new Supplier<>() {
				private boolean tried;
				private SafeArchive open;

				@Override
				public synchronized SafeArchive get() {
					if (!tried) {
						tried = true;
						try {
							open = SafeArchive.open(c.path(), config.limits());
							synchronized (opened) {
								opened.add(open);
							}
						} catch (ArchiveException e) {
							open = null; // translating it reports the problem
						}
					}
					return open;
				}
			};
			// The jar's own classes too, which its classes may inherit from (CORPUS-86).
			RemapperSource own = base == null ? null : once(() -> base.get().with(Supertypes.ofClassFiles(name -> {
				SafeArchive a = archive.get();
				try {
					return a == null ? null : a.read(name + ".class");
				} catch (ArchiveException e) {
					return null;
				}
			})));
			jars.add(new InstalledClasses.Jar(c.metadata().getName(), name -> {
				int slash = name.lastIndexOf('/');
				if (!c.packages().contains(slash < 0 ? "" : name.substring(0, slash))) return false;
				SafeArchive a = archive.get();
				return a != null && a.contains(name + ".class");
			}, name -> {
				SafeArchive a = archive.get();
				byte[] data = a == null ? null : a.read(name + ".class");
				if (data == null || own == null) return data;
				try {
					return own.get().remapClass(data, name);
				} catch (MappingException | RuntimeException | StackOverflowError | OutOfMemoryError e) {
					// Not verified then; translating the mod reports it. Another mod's pre-flight reads this jar's classes.
					return null;
				}
			}, () -> mixinClasses(c, archive.get()), true));
		}
		return jars;
	}

	/** The mixin classes a Fabric jar's configs list for this side, by internal name; none from a config it can't read. */
	private List<String> mixinClasses(Candidate c, SafeArchive archive) {
		if (archive == null) return List.of();
		EnvType side = in.clientSide() ? EnvType.CLIENT : EnvType.SERVER;
		List<String> mixins = new ArrayList<>();
		for (FabricModMetadata.MixinEntry entry : c.metadata().compatHints().mixinsOr(c.metadata().mixins())) {
			if (!entry.environment().matches(side)) continue;
			try {
				byte[] data = archive.read(entry.config());
				if (data == null) continue;
				MixinConfigFile config = MixinConfigFile.parse(new String(data, StandardCharsets.UTF_8));
				for (String mixin : config.mixinsFor(in.clientSide())) mixins.add(config.internalName(mixin));
			} catch (ArchiveException | JsonException e) {
				// Translating the mod reports it.
			}
		}
		return mixins;
	}

	/**
	 * The packages of the unsupported Fabric API modules installed (the renderer API on 1.21.11) that no other jar has,
	 * with their module: a mixin using a class there fails as Mixin applies it.
	 */
	private Map<String, String> unsupportedPackages(List<Candidate> candidates) {
		Map<String, String> unsupported = new HashMap<>();
		Set<String> elsewhere = new HashSet<>();
		for (Candidate c : candidates) {
			FabricApiPlan.Module module = plan.module(c.id());
			if (module != null && module.plan() == FabricApiPlan.Plan.UNSUPPORTED) c.packages().forEach(p -> unsupported.putIfAbsent(p, c.id()));
			else elsewhere.addAll(c.packages());
		}
		unsupported.keySet().removeAll(elsewhere);
		return unsupported;
	}

	/** Candidates that should load, reporting the others. */
	private List<Candidate> filter(List<Candidate> candidates) {
		String loader = in.descriptor().loaderName();
		Map<String, String> builtinNames = new HashMap<>();
		for (Builtin b : builtins) builtinNames.put(b.id(), b.name());
		Map<String, String> replaced = in.descriptor().replacedMods(in.minecraftVersion());
		List<Candidate> eligible = new ArrayList<>();
		// NeoForge refuses two mods with one id, and distinct Fabric ids can share one ("a-b", "a_b").
		Map<String, Candidate> byNeoId = new HashMap<>();
		for (Candidate c : candidates) {
			String skipped = skipReason(c, builtinNames);
			if (!c.metadata().getEnvironment().matches(side)) otherSide.add(c);
			if (skipped != null) {
				report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.SKIPPED, skipped, ""));
				continue;
			}
			// A mod whose API the platform's in-game mod provides: the mods requiring it resolve as they would on Fabric.
			String replacement = replaced.get(c.id());
			if (replacement != null) {
				builtins.add(new Builtin(c.id(), c.version(), replacement, List.of()));
				report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.SKIPPED, replacement, ""));
				continue;
			}
			String neoId = ModIds.toNeoForgeId(c.id());
			NeoForgeMod neo = neoMods.get(neoId);
			if (neo != null && neo.id().equals(neoId)) {
				report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.SKIPPED,
						"a " + loader + " build of this mod is installed (" + neo.displayName() + " " + neo.version() + "); using it instead",
						"Remove the " + loader + " build to use the Fabric one."));
				continue;
			}
			if (neo != null) {
				report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.SKIPPED,
						loader + " mod " + neo.displayName() + " " + neo.version() + " provides it", ""));
				continue;
			}
			CompatPlan.Entry known = COMPAT.entry(c.id());
			String refusal = known.refusal(loader);
			if (refusal != null && !config.override(c.id()).loadUnsupported()) {
				report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.DISABLED, "its Fabric build isn't supported on " + loader + ": " + refusal,
						known.suggestion() != null ? known.suggestion() : "Install " + c.metadata().getName() + " for " + loader + " instead (from the same download page)."));
				continue;
			}
			// Even on request: the pair is broken whatever the player accepts.
			String pairing = notWithNeoForge(known);
			if (pairing != null) {
				report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.DISABLED, "its Fabric build can't run next to " + pairing,
						"Use the " + loader + " builds of both, or the Fabric builds of both."));
				continue;
			}
			if (refusal != null) report.line("Unsupported mods loaded on request (loadUnsupported)", c.id() + ": " + refusal);
			FabricatedConfig.ModOverride override = config.override(c.id());
			if (override.ignoreHints() && !c.metadata().compatHints().isEmpty()) {
				c = c.withMetadata(c.metadata().withCompatHints(CompatHints.NONE));
			}
			FabricApiPlan.Module module = plan.module(c.id());
			if (module != null && !module.dropDependencies().isEmpty()) {
				c = c.withMetadata(c.metadata().withoutDependencies(module.dropDependencies()));
				report.line("Fabric API modules loaded without a dependency",
						c.id() + " without " + String.join(", ", module.dropDependencies()) + ": " + module.reason());
			}
			CompatHints hints = c.metadata().compatHints();
			for (String w : hints.warnings()) report.line("Compatibility hint warnings", c.id() + ": " + w);
			if (!hints.isEmpty()) report.line("Compatibility hints (from the mod's fabric.mod.json)", c.id() + " " + hints.describe());
			Candidate clash = byNeoId.putIfAbsent(neoId, c);
			if (clash != null) {
				report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.DISABLED,
						"its " + loader + " mod id '" + neoId + "' is also the id of Fabric mod " + clash.id() + " (" + clash.origin() + "), and " + loader + " cannot load both",
						"Remove one of the two mods."));
				continue;
			}
			eligible.add(c);
		}
		return eligible;
	}

	/**
	 * Whether a scanned Fabric mod may load, as far as the player's configuration and the compatibility plan say (its
	 * dependencies are the resolver's): a downloaded jar is only looked for where its loader may load.
	 */
	private boolean mayLoad(String id) {
		FabricatedConfig.ModOverride override = config.override(id);
		return !override.disabled() && (COMPAT.entry(id).refusal(in.descriptor().loaderName()) == null || override.loadUnsupported());
	}

	/**
	 * {@code eligible} without the mods of a downloaded jar whose loader isn't among them after all: such a jar loads only
	 * with its loader, which runs what it downloaded (Essential's runs Essential's initialization).
	 */
	private List<Candidate> withoutOrphanedDownloads(List<Candidate> eligible, List<DownloadedMods.Download> downloads, List<Candidate> scanned) {
		if (downloads.isEmpty()) return eligible;
		Set<String> loading = eligible.stream().map(Candidate::id).collect(Collectors.toSet());
		List<String> orphanedOrigins = new ArrayList<>();
		for (DownloadedMods.Download d : downloads) {
			if (loading.contains(d.loader())) continue;
			for (Candidate c : scanned) {
				if (c.depth() == 0 && c.path().equals(d.jar())) orphanedOrigins.add(c.origin());
			}
		}
		if (orphanedOrigins.isEmpty()) return eligible;
		List<Candidate> kept = new ArrayList<>();
		for (Candidate c : eligible) {
			String origin = orphanedOrigins.stream().filter(o -> c.origin().equals(o) || c.origin().startsWith(o + "!/")).findFirst().orElse(null);
			if (origin == null) {
				kept.add(c);
				continue;
			}
			report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.SKIPPED, "downloaded by a Fabric mod's loader that isn't loading, and loads only with it", ""));
		}
		return kept;
	}

	/** The installed NeoForge mod next to which a Fabric build can't run, with why, or {@code null}. */
	private String notWithNeoForge(CompatPlan.Entry known) {
		for (Map.Entry<String, String> pair : known.notWithNeoForge().entrySet()) {
			NeoForgeMod neo = neoMods.get(ModIds.toNeoForgeId(pair.getKey()));
			if (neo != null) return "the " + in.descriptor().loaderName() + " mod " + neo.displayName() + " " + neo.version() + ": " + pair.getValue();
		}
		return null;
	}

	private String skipReason(Candidate c, Map<String, String> builtinNames) {
		if (config.override(c.id()).disabled()) return "disabled in config/fabricated.json";
		if (!c.metadata().getEnvironment().matches(side)) {
			return "only for the " + c.metadata().getEnvironment().name().toLowerCase(Locale.ROOT) + " side";
		}
		FabricApiPlan.Module module = plan.module(c.id());
		if (module != null && module.plan() == FabricApiPlan.Plan.UNSUPPORTED) return "Fabric API module not supported on " + in.descriptor().loaderName() + ": " + module.reason();
		if (module != null && module.plan() == FabricApiPlan.Plan.NATIVE && !providedElsewhere.containsKey(c.id())) {
			return "replaced by Fabricated's native implementation";
		}
		if (builtinNames.containsKey(c.id())) return "already provided by " + builtinNames.get(c.id());
		return null;
	}

	private DependencyResolver resolver() {
		DependencyResolver resolver = new DependencyResolver(in.descriptor().loaderName());
		for (Builtin b : builtins) {
			resolver.builtin(b.id(), parseVersion(b.version()), b.name());
			for (String alias : b.aliases()) resolver.builtin(alias, parseVersion(b.version()), b.name());
		}
		neoMods.forEach((id, m) -> resolver.neoForgeMod(id, parseVersion(m.version()), m.displayName()));
		for (Candidate c : otherSide) resolver.otherSide(c.id(), c.metadata().getVersion());
		return resolver;
	}

	/**
	 * The mixins that failed as Mixin applied them in an earlier launch, with this launch's builds and the mods' jars
	 * (APPLY-1): each translation leaves them out.
	 */
	private void loadMixinFailures(List<Candidate> scanned) {
		Map<String, String> jars = new HashMap<>();
		for (Candidate c : scanned) jars.put(c.id(), c.sha256());
		List<String> notes = new ArrayList<>();
		for (MixinFailures.Failure f : mixinFailures(in).load(jars, notes)) {
			failedLastLaunch.computeIfAbsent(f.mod(), k -> new TreeMap<>()).put(f.mixin(), f);
		}
		notes.forEach(n -> report.line(FAILED_LAST_LAUNCH, n));
	}

	/** What to tell the player when a dependency on {@code id} is missing. */
	private Map<String, String> missingHints() {
		Map<String, String> hints = new HashMap<>();
		String loader = in.descriptor().loaderName();
		String fapiHint = "Install Fabric API " + plan.fabricApiVersion() + " (the official Fabric jar) in the mods folder; Fabricated loads the parts that work on " + loader + ".";
		hints.put("fabric-api", fapiHint);
		hints.put("fabric", fapiHint);
		for (FabricApiPlan.Module m : plan.modules().values()) {
			if (m.plan() == FabricApiPlan.Plan.UNSUPPORTED) {
				hints.put(m.id(), "The Fabric API module " + m.id() + " cannot run on " + loader + " (" + m.reason() + "); this mod cannot be used with Fabricated.");
			} else if (m.plan() != FabricApiPlan.Plan.NATIVE) {
				hints.put(m.id(), fapiHint);
			}
		}
		return hints;
	}

	/** Resolve → translate → guard packages → analyse linkage, repeated until no further mod drops out. */
	private final class Rounds {
		final Map<String, Drop> dropped = new LinkedHashMap<>();
		final Map<String, List<PreflightFinding>> failedFindings = new HashMap<>();
		/** Later rounds hit the cache for mods translated earlier in this launch; this remembers the real work. */
		final Map<String, Long> translatedThisLaunch = new HashMap<>();
		/** Mods the resolver disabled for unmet dependencies (strictDependencies turns these into errors). */
		final Set<String> dependencyFailures = new TreeSet<>();
		/** Mixins the linkage analysis leaves out, by mod id: each one's {@code skipMixins} entry and why. */
		final Map<String, Map<String, String>> leftOutMixins = new TreeMap<>();
		List<TranslatedMod> translated = List.of();
		Map<String, PackageGuard.Decision> decisions = Map.of();
		Map<String, List<String>> linkage = Map.of();
		/** Compat patches that applied in the last round, by target mod id. */
		Map<String, List<AppliedPatch>> patches = Map.of();
		/** The last round's load orderings left out to break a cycle (ORDER-1). */
		List<LoadOrderings.LeftOut> orderingsLeftOut = List.of();
		DependencyResolver.Result resolution;
		/** The handlers of other mods' mixins into the Fabric mods' classes to apply as instance handlers ({@link NativeModMixins}). */
		Map<String, Set<String>> instanceHandlers = Map.of();

		/** Every Fabric jar found, loading or not: what a mod that isn't loading would have provided. */
		private List<Candidate> scanned = List.of();

		void run(List<Candidate> scanned, List<Candidate> eligible, DependencyResolver resolver, ModTranslator translator) {
			this.scanned = scanned;
			Map<String, List<String>> aliases = new HashMap<>();
			config.overrides().forEach((id, o) -> aliases.put(id, o.aliases()));
			Map<String, String> hints = missingHints();
			PackageGuard packageGuard = new PackageGuard(config.limits(), in.descriptor().serviceFiles(), in.descriptor().providedPackages(),
					in.descriptor().absentLibraryPackages());
			// Every round either removes at least one mod or finishes, so this bound is never the limiting factor.
			for (int round = 0; round <= eligible.size() + 1; round++) {
				List<Candidate> active = eligible.stream().filter(c -> !dropped.containsKey(c.id())).toList();
				Map<String, String> unavailable = new HashMap<>();
				dropped.forEach((id, d) -> unavailable.put(id, d.reason()));
				resolution = resolver.resolve(active, aliases, hints, unavailable);
				boolean changed = !resolution.disabled().isEmpty();
				for (DependencyResolver.Disabled d : resolution.disabled()) {
					dropped.put(d.candidate().id(), new Drop(d.reason(), d.suggestion(), d.candidate()));
					dependencyFailures.add(d.candidate().id());
				}
				List<TranslatedMod> ordered = translate(resolution.ordered(), translator, aliases);
				changed |= ordered.size() != resolution.ordered().size();

				PackageGuard.Result guard = packageGuard.check(ordered, in.platformPackages(), in.untransformableClasses());
				for (PackageGuard.Conflict conflict : guard.conflicts()) {
					dropped.put(conflict.mod().candidate().id(), new Drop(conflict.reason(), conflict.suggestion(), conflict.mod().candidate()));
					changed = true;
				}
				if (changed) continue;
				translated = ordered;
				decisions = guard.decisions();
				if (!analyseLinkage(ordered)) break;
			}
		}

		/** Translates in parallel; failures are dropped. Returns the translated mods in resolution order. */
		private List<TranslatedMod> translate(List<Candidate> mods, ModTranslator translator, Map<String, List<String>> aliases) {
			Map<String, String> providerOf = providerOf(mods, aliases);
			LoadOrderings.Result orderings = LoadOrderings.withoutCycles(fabricOrderings(mods, providerOf));
			orderingsLeftOut = orderings.leftOut();
			patches = patchesFor(mods);
			Map<String, List<AppliedPatch>> applied = patches;
			Map<String, TranslatedMod> results = new ConcurrentHashMap<>();
			Map<Candidate, TranslationException> failures = new ConcurrentHashMap<>();
			mods.parallelStream().forEach(c -> {
				try {
					FabricApiPlan.Module module = plan.module(c.id());
					Set<String> leftOut = new TreeSet<>(leftOutMixins.getOrDefault(c.id(), Map.of()).keySet());
					leftOut.addAll(failedLastLaunch.getOrDefault(c.id(), Map.of()).keySet());
					// Fabricated's skips, unlike the player's, are never reported as matching no mixin.
					Set<String> planned = new TreeSet<>(leftOut);
					if (module != null) planned.addAll(module.skipMixins());
					results.put(c.id(), translator.translate(c, withSkips(effectiveOverride(config, plan, c, applied.getOrDefault(c.id(), List.of())), leftOut),
							Set.copyOf(planned), loadAfter(c, providerOf, orderings.after().get(c.id()))));
				} catch (TranslationException e) {
					failures.put(c, e);
				} catch (StackOverflowError e) {
					// ASM parses nested annotation values recursively: a hostile class can nest them without end.
					failures.put(c, new TranslationException("The jar is unsafe or corrupt: a class is nested too deeply to read",
							"Remove " + c.id() + " or get it from a trusted source.", List.of(), e));
				} catch (OutOfMemoryError e) {
					// ASM before 9.9 allocates the length an attribute claims before reading it: a 2 GiB array for a class
					// of a few bytes, which the VM refuses, leaving the heap as it was (SEC-6).
					failures.put(c, new TranslationException("The jar is unsafe or corrupt, or needs more memory than the game has to translate: " + e,
							"Remove " + c.id() + " or get it from a trusted source; a very large mod may need more memory for the game.", List.of(), e));
				} catch (RuntimeException e) {
					failures.put(c, new TranslationException("Unexpected error: " + e,
							"Report this to Fabricated with logs/fabric-bridge-report.txt (it has the stack trace).", List.of(), e));
				}
			});
			failures.forEach((c, e) -> {
				dropped.put(c.id(), new Drop(e.getMessage(), e.suggestion(), c));
				failedFindings.put(c.id(), e.findings());
				if (e.getCause() != null) {
					for (String line : causeLines(c.id(), e.getCause())) report.line("Translation errors", line);
				}
			});
			List<TranslatedMod> ordered = new ArrayList<>();
			for (Candidate c : mods) {
				TranslatedMod t = results.get(c.id());
				if (t == null) continue;
				ordered.add(t);
				if (!t.cacheHit()) translatedThisLaunch.put(c.id(), t.millis());
			}
			return ordered;
		}

		/** A translated mod as linkage analysis reads it: the hashes of its jar and overlay (the input's when unreadable). */
		private String translatedClasses(TranslatedMod t) {
			try {
				return t.candidate().id() + "@" + in.cache().sha256(t.jar()) + "+" + (t.overlay() == null ? "" : in.cache().sha256(t.overlay()));
			} catch (IOException e) {
				return t.candidate().id() + "@" + t.candidate().sha256();
			}
		}

		/**
		 * Linkage analysis on the final set; returns whether another round runs: it disabled a mod, or found mixins to
		 * leave out, which the next round translates their mods without.
		 */
		private boolean analyseLinkage(List<TranslatedMod> ordered) {
			LinkageAnalysis analysis = new LinkageAnalysis(in.cache(), config.limits(), in.clientSide());
			Map<String, String> unloaded = unloadedPackages(ordered);
			// What the analysis reads: every mod's translated classes (which an override or another Fabricated build
			// changes, not the jar), and the NeoForge mods whose classes count as present: a Fabric API module another
			// mod provides is that mod's classes (PROVIDER-1), as are a multi-loader library's.
			String fingerprint = Hashing.sha256(ordered.stream().map(this::translatedClasses).sorted().collect(Collectors.joining(","))
					+ "|" + in.minecraftVersion() + "|" + in.neoForgeVersion() + "|" + plan.fabricApiVersion() + "|" + in.fabricatedVersion()
					+ "|" + in.fabricatedBuild() + "|" + String.join(",", new TreeSet<>(unloaded.keySet()))
					+ "|" + in.neoForgeMods().stream().map(m -> m.id() + "@" + m.version()).sorted().collect(Collectors.joining(",")));
			try (JarClassSource jars = new JarClassSource(ordered, config.limits())) {
				linkage = analysis.analyse(ordered, gameClassFiles.or(in.nativeApiClasses()).or(jars).or(in.installedClasses()),
						in.nativeApiInterfaces(), fingerprint, unloaded, name -> in.installedClasses().owner(name) != null);
			}
			boolean dropped = false;
			for (TranslatedMod t : ordered) {
				List<String> issues = linkage.get(t.neoForgeId());
				if (issues == null) continue;
				Map<String, String> leaveOut = new TreeMap<>();
				for (String issue : issues) {
					String skip = LinkageAnalysis.leftOutMixin(issue);
					if (skip != null) leaveOut.put(skip, issue);
				}
				Map<String, String> already = leftOutMixins.computeIfAbsent(t.candidate().id(), k -> new TreeMap<>());
				if (!already.keySet().containsAll(leaveOut.keySet())) {
					already.putAll(leaveOut);
					dropped = true;
					continue;
				}
				String unloadedUse = issues.stream().filter(LinkageAnalysis::isUnloadedUse).findFirst().orElse(null);
				if (unloadedUse != null) {
					// Mixin would stop the game applying it, whatever strictLinkage says; a class extending a nested mod's
					// would throw as the mod first uses it, where on Fabric the nested mod is always there (CORPUS-89).
					String what = LinkageAnalysis.isNestedUse(unloadedUse) ? "a class of it needs a mod it nests, which isn't loading: "
							: "a mixin uses a mod that isn't loading: ";
					this.dropped.put(t.candidate().id(), new Drop(what + unloadedUse,
							"See why that mod isn't loading in this report; this one can load once it does.", t.candidate()));
					dropped = true;
					continue;
				}
				FabricApiPlan.Module module = plan.module(t.candidate().id());
				boolean fapiModule = module != null;
				// What a module misses of Fabric Loader is Fabricated's to provide, not a reason to drop the module.
				boolean fabricApiReference = issues.stream().anyMatch(i -> i.contains("net.fabricmc.fabric.") && !LinkageAnalysis.isLoaderIssue(i));
				// A module planned without some of its dependencies refers to what they would add, where its code never
				// runs (on 1.21.11 the model loading API's wrapper models call the renderer API's emitQuads, which NeoForge
				// never calls): those stay warnings, and its plan's CI check covers the rest.
				boolean plannedWithout = fapiModule && !module.dropDependencies().isEmpty();
				if (config.strictLinkage() || fapiModule && fabricApiReference && !plannedWithout) {
					this.dropped.put(t.candidate().id(), new Drop("references code that does not exist at runtime: " + issues.get(0), fapiModule
							? "This Fabric API module depends on internals that Fabricated implements differently; mods needing it cannot run yet."
							: "Update the mod, or set \"strictLinkage\": false to load it anyway.", t.candidate()));
					dropped = true;
				}
			}
			return dropped;
		}

		/**
		 * The packages only Fabric jars that aren't loading have (disabled, refused or dropped), each with one such
		 * mod's id, outside the platform's. Classes there exist nowhere else unless an installed NeoForge mod or
		 * Fabricated has them, which the linkage analysis checks per class.
		 */
		private Map<String, String> unloadedPackages(List<TranslatedMod> ordered) {
			Set<String> loading = new HashSet<>();
			for (TranslatedMod t : ordered) loading.addAll(t.candidate().packages());
			Map<String, String> unloaded = new HashMap<>();
			Set<String> loadingIds = ordered.stream().map(t -> t.candidate().id()).collect(Collectors.toSet());
			for (Candidate c : scanned) {
				// A mod only for the other side isn't on Fabric either: a mixin using it (in a class of its own mod that
				// only that side loads, as GlitchCore's into its client render helper) is as safe as it is there.
				if (loadingIds.contains(c.id()) || !c.metadata().getEnvironment().matches(side)) continue;
				for (String p : c.packages()) {
					// A library jar the platform already provides isn't loading, but its classes exist.
					if (!loading.contains(p) && !in.platformPackages().contains(p)) unloaded.putIfAbsent(p, c.id());
				}
			}
			return unloaded;
		}
	}

	/** A compat patch from mod {@code patchId} that applies to its target this round. */
	private record AppliedPatch(String patchId, CompatHints.Patch patch) {
	}

	/**
	 * Compat patches among {@code mods}, by target: a patch applies while its mod depends on the target and both are
	 * loading (and the player didn't turn the target's hints off). Recomputed every round, so a patch whose own mod
	 * drops out stops applying.
	 */
	private Map<String, List<AppliedPatch>> patchesFor(List<Candidate> mods) {
		Set<String> ids = mods.stream().map(Candidate::id).collect(Collectors.toSet());
		Map<String, List<AppliedPatch>> byTarget = new HashMap<>();
		for (Candidate c : mods) {
			for (CompatHints.Patch patch : c.metadata().compatHints().patches()) {
				String target = patch.target();
				boolean depends = c.metadata().getDependencies().stream()
						.anyMatch(d -> d.getKind() == ModDependency.Kind.DEPENDS && d.getModId().equals(target));
				if (target.equals(c.id()) || !ids.contains(target) || config.override(target).ignoreHints()) continue;
				if (!depends) {
					if (ignoredPatches.add(c.id() + " " + target)) {
						report.line("Compatibility hint warnings", c.id() + ": the patch for " + target + " is ignored, as " + c.id() + " does not depend on it");
					}
					continue;
				}
				byTarget.computeIfAbsent(target, k -> new ArrayList<>()).add(new AppliedPatch(c.id(), patch));
			}
		}
		return byTarget;
	}

	/** Every id a candidate answers to (its own, {@code provides}, config aliases) → that candidate's id. */
	private static Map<String, String> providerOf(List<Candidate> mods, Map<String, List<String>> aliases) {
		Map<String, String> providerOf = new HashMap<>();
		for (Candidate c : mods) {
			providerOf.putIfAbsent(c.id(), c.id());
			for (String id : c.metadata().getProvides()) providerOf.putIfAbsent(id, c.id());
			for (String id : aliases.getOrDefault(c.id(), List.of())) providerOf.putIfAbsent(id, c.id());
		}
		return providerOf;
	}

	/** Whether a mod's overlay orders it after the target of this dependency, when present. */
	private static boolean ordersAfter(ModDependency dep) {
		return dep.getKind() == ModDependency.Kind.DEPENDS || dep.getKind() == ModDependency.Kind.RECOMMENDS;
	}

	/** The translated Fabric mods each mod depends on or recommends, by their Fabric ids, cycles included. */
	private static Map<String, List<String>> fabricOrderings(List<Candidate> mods, Map<String, String> providerOf) {
		Map<String, List<String>> after = new LinkedHashMap<>();
		for (Candidate c : mods) {
			List<String> ids = new ArrayList<>();
			for (ModDependency dep : c.metadata().getDependencies()) {
				String provider = ordersAfter(dep) ? providerOf.get(dep.getModId()) : null;
				if (provider != null && !provider.equals(c.id())) ids.add(provider);
			}
			after.put(c.id(), ids);
		}
		return after;
	}

	/**
	 * NeoForge ids the mod's overlay should order it after: the Fabric mods it depends on, less the orderings left out to
	 * break a cycle (ORDER-1), and its present NeoForge dependencies.
	 */
	private List<String> loadAfter(Candidate c, Map<String, String> providerOf, List<String> fabricAfter) {
		List<String> after = new ArrayList<>();
		for (String id : fabricAfter) after.add(ModIds.toNeoForgeId(id));
		for (ModDependency dep : c.metadata().getDependencies()) {
			if (!ordersAfter(dep) || providerOf.containsKey(dep.getModId())) continue;
			String id = dep.getModId();
			NeoForgeMod neo = neoMods.getOrDefault(id, neoMods.get(ModIds.toNeoForgeId(id)));
			if (neo != null) after.add(neo.id());
		}
		return after;
	}

	/** Reports the outcome and builds the Fabric Loader runtime's view of every mod. */
	private Result assemble(FabricLoaderRuntime runtime, Rounds rounds) {
		for (Map.Entry<String, Drop> d : rounds.dropped.entrySet()) {
			Candidate c = d.getValue().candidate();
			report.mod(new ModRow(d.getKey(), c.version(), c.origin(), Status.DISABLED, d.getValue().reason(), d.getValue().suggestion()));
			for (PreflightFinding f : rounds.failedFindings.getOrDefault(d.getKey(), List.of())) {
				String limit = KnownLimits.ofFinding(in.descriptor().loaderName(), f);
				report.line("Mixin pre-flight failures", d.getKey() + ": " + f + (limit == null ? "" : " - " + limit));
			}
		}
		if (rounds.resolution != null) {
			rounds.resolution.warnings().forEach(w -> report.line("Dependency warnings", w));
			for (LoadOrderings.LeftOut o : rounds.orderingsLeftOut) {
				report.line("Load order", o.mod() + " doesn't load after " + o.after() + ", which it depends on: they depend on each other,"
						+ " directly or through other mods, which Fabric allows and " + in.descriptor().loaderName() + " refuses (ORDER-1)");
			}
			rounds.resolution.crossLoaderLinks().forEach((id, targets) -> report.line("Cross-loader dependencies",
					id + " uses " + in.descriptor().loaderName() + " build(s) of " + targets + "; this usually works for multi-loader libraries but is not guaranteed"));
		}

		// Built-ins first: a Fabric mod's "provides" never shadows Minecraft, Fabricated or a native module.
		for (Builtin b : builtins) addBuiltin(runtime, b.id(), b.version(), b.name(), b.aliases(), Map.of(), builtinFiles(b.id()));

		List<LoadedMod> loaded = new ArrayList<>();
		Map<String, ModContainerImpl> containers = new LinkedHashMap<>();
		Set<String> finalIds = rounds.translated.stream().map(t -> t.candidate().id()).filter(id -> !rounds.dropped.containsKey(id))
				.collect(Collectors.toSet());
		for (TranslatedMod translated : rounds.translated) {
			Candidate c = translated.candidate();
			if (!finalIds.contains(c.id())) continue;
			TranslatedMod t = withKnownLimits(translated);
			PackageGuard.Decision decision = rounds.decisions.get(t.neoForgeId());
			reportLoaded(t, rounds.translatedThisLaunch.get(c.id()), decision, rounds.linkage.get(t.neoForgeId()),
					rounds.leftOutMixins.getOrDefault(c.id(), Map.of()));

			ModOrigin origin = c.parentId() == null
					? new ModContainerImpl.Origin(ModOrigin.Kind.PATH, List.of(c.path()), null, null)
					: new ModContainerImpl.Origin(ModOrigin.Kind.NESTED, List.of(), c.parentId(), c.origin().substring(c.origin().lastIndexOf("!/") + 2));
			ModContainerImpl container = new ModContainerImpl(c.metadata(), List.of(t.jar()), origin,
					finalIds.contains(c.parentId()) ? c.parentId() : null,
					c.nestedChildren().stream().filter(finalIds::contains).toList(), runtime, t.overlay());
			FabricatedConfig.ModOverride override = config.override(c.id());
			List<String> extraIds = new ArrayList<>(c.metadata().getProvides());
			extraIds.addAll(override.aliases());
			// The id the platform's list of mods knows it by, which a data pack's mod_loaded condition names: Moonlight's
			// Fabric build asks Fabric Loader for that condition's mod (CORPUS-109).
			extraIds.add(t.neoForgeId());
			runtime.addMod(container, extraIds);
			Set<String> skipEntrypoints = new HashSet<>(override.skipEntrypoints());
			for (AppliedPatch p : rounds.patches.getOrDefault(c.id(), List.of())) {
				skipEntrypoints.addAll(p.patch().skipEntrypoints());
				report.line("Compatibility patches", c.id() + " <- " + p.patchId() + ": skips mixins " + p.patch().skipMixins()
						+ ", entrypoints " + p.patch().skipEntrypoints());
			}
			Map<String, List<EntrypointSpec>> entrypoints = new LinkedHashMap<>(c.metadata().compatHints().entrypointsOf(c.metadata().entrypoints()));
			entrypoints.keySet().removeAll(skipEntrypoints);
			runtime.addEntrypoints(container, entrypoints);
			List<String> pluginNotes = new ArrayList<>();
			List<Interop.Annotation> plugins = Interop.annotations(entrypoints, pluginNotes);
			plugins.forEach(p -> report.line("Plugins for other mods", c.id() + ": " + p.host() + " plugin " + p.className()));
			pluginNotes.forEach(n -> report.line("Plugins for other mods", c.id() + ": " + n));
			loaded.add(new LoadedMod(t, decision != null ? decision : PackageGuard.Decision.NONE, plugins));
			runtime.addLanguageAdapters(container, c.metadata().languageAdapters());
			containers.put(c.id(), container);
		}
		// NeoForge mods, visible through Fabric's API.
		for (NeoForgeMod m : neoForgeMods) {
			Map<String, CustomValue> customValues = new LinkedHashMap<>();
			m.properties().forEach((key, value) -> customValues.put(key, CustomValueImpl.fromJson(value)));
			addBuiltin(runtime, m.id(), m.version(), m.displayName(), m.provides(), customValues, m.files());
		}

		in.cache().notes().forEach(n -> report.line("Cache", n));
		return new Result(config, loaded, runtime, containers, report, Set.copyOf(rounds.dependencyFailures), providedElsewhere.keySet(),
				rounds.instanceHandlers);
	}

	/**
	 * Why translating a mod failed, for a bug report: each exception of the cause chain with its first frames (the
	 * report has no other copy: core doesn't log).
	 */
	static List<String> causeLines(String modId, Throwable cause) {
		List<String> lines = new ArrayList<>();
		lines.add(modId + ":");
		int depth = 0;
		for (Throwable t = cause; t != null && depth < 5; t = t.getCause() == t ? null : t.getCause(), depth++) {
			lines.add((depth == 0 ? "  " : "  Caused by: ") + t);
			StackTraceElement[] frames = t.getStackTrace();
			for (int i = 0; i < Math.min(frames.length, 12); i++) lines.add("    at " + frames[i]);
			if (frames.length > 12) lines.add("    ... " + (frames.length - 12) + " more");
		}
		return lines;
	}

	/** The report's section for the mixins pre-flight left out. */
	static String leftOutSection(String loader) {
		return "Mixins left out (" + loader + "'s code differs where they hook in)";
	}

	/** The report's section for the mixins pre-flight left out that their configs' plugins turned down too (LEAVE-4). */
	static final String LEFT_OUT_BY_PLUGINS = "Mixins their configs' plugins leave out (as on Fabric)";

	/** A pre-flight finding's line in the report. */
	private static String findingLine(String id, PreflightFinding f) {
		return id + ": " + f + (f.suggestion().isEmpty() ? "" : " - " + f.suggestion());
	}

	/** What a mod's row says of the mixins pre-flight left out of it, which {@code section} lists. */
	private static String leftOutCount(long count, String section) {
		return ", " + count + " mixin(s) left out in whole or in part, so the features they hook in for don't work (see " + section + ")";
	}

	/**
	 * Takes the mixins of {@code rejected} (by class name) out of what the report says pre-flight left out of
	 * {@code mods}, and out of their rows' counts: their configs' plugins turned each down as Mixin asked them, as on
	 * Fabric, where those mixins never apply either (LEAVE-4). They are listed apart, by config. What an earlier call took
	 * out stays out.
	 */
	public static void leftOutByPlugins(Report report, List<LoadedMod> mods, Set<String> rejected) {
		if (rejected.isEmpty()) return;
		Predicate<PreflightFinding> turnedDown = f -> f.mixin() != null && rejected.contains(f.mixin());
		for (LoadedMod mod : mods) {
			String id = mod.translated().candidate().id();
			List<PreflightFinding> leftOut = mod.translated().findings().stream().filter(f -> f.severity() == Severity.LEFT_OUT).toList();
			Map<String, Set<String>> byConfig = new TreeMap<>();
			String section = null;
			for (PreflightFinding f : leftOut) {
				String from = turnedDown.test(f) ? report.withdraw(findingLine(id, f)) : null;
				if (from == null) continue;
				section = from;
				byConfig.computeIfAbsent(f.config(), k -> new TreeSet<>()).add(f.mixin());
			}
			if (section == null) continue;
			byConfig.forEach((config, mixins) -> report.line(LEFT_OUT_BY_PLUGINS, id + ": " + config + "'s plugin leaves out " + mixins.size()
					+ " mixin(s): " + String.join(", ", mixins)));
			long left = leftOut.stream().filter(turnedDown.negate()).map(f -> f.config() + " " + f.mixin()).distinct().count();
			String counted = Pattern.quote(", ") + "\\d+" + Pattern.quote(leftOutCount(0, section).substring(3));
			String now = left == 0 ? "" : leftOutCount(left, section);
			report.detail(id, detail -> detail.replaceFirst(counted, Matcher.quoteReplacement(now)));
		}
	}

	/**
	 * {@code t} with its pre-flight findings that are a known limit on this platform saying so after their suggestion
	 * ({@link KnownLimits}), as the report and its count of what plugins leave out read them.
	 */
	private TranslatedMod withKnownLimits(TranslatedMod t) {
		String loader = in.descriptor().loaderName();
		List<PreflightFinding> findings = t.findings().stream().map(f -> {
			String limit = KnownLimits.ofFinding(loader, f);
			return limit == null ? f : new PreflightFinding(f.severity(), f.config(), f.mixin(), f.message(),
					f.suggestion().isEmpty() ? limit : f.suggestion() + " " + limit, f.handler());
		}).toList();
		return findings.equals(t.findings()) ? t : new TranslatedMod(t.candidate(), t.neoForgeId(), t.jar(), t.overlay(), findings,
				t.accessTransformers(), t.notes(), t.injectedInterfaces(), t.defaultBridges(), t.environmentClasses(), t.overridableMethods(),
				t.restoredSeams(), t.invokerBridges(), t.cacheHit(), t.millis());
	}

	/** @param leftOutMixins the mixins the linkage analysis left out of the mod, each with why */
	private void reportLoaded(TranslatedMod t, Long millis, PackageGuard.Decision decision, List<String> linkageIssues, Map<String, String> leftOutMixins) {
		Candidate c = t.candidate();
		String loader = in.descriptor().loaderName();
		Map<String, MixinFailures.Failure> failed = failedLastLaunch.getOrDefault(c.id(), Map.of());
		long leftOut = t.findings().stream().filter(f -> f.severity() == Severity.LEFT_OUT).map(f -> f.config() + " " + f.mixin()).distinct().count();
		String detail = (millis == null ? "cached" : "translated in " + millis + " ms")
				+ (t.accessTransformers() > 0 ? ", " + t.accessTransformers() + " access transformer(s)" : "")
				+ (t.injectedInterfaces().isEmpty() ? "" : ", " + t.injectedInterfaces().size() + " injected interface(s)")
				+ (leftOut == 0 ? "" : leftOutCount(leftOut, leftOutSection(loader)))
				+ (leftOutMixins.isEmpty() ? "" : ", " + leftOutMixins.size() + " mixin(s) left out that need a Fabric mod that isn't loading (see "
						+ NEEDING_UNLOADED + ")")
				+ (failed.isEmpty() ? "" : ", " + failed.size() + " mixin(s) left out that failed as Mixin applied them in the last launch (see "
						+ FAILED_LAST_LAUNCH + ")");
		report.mod(new ModRow(c.id(), c.version(), c.origin(), Status.LOADED, detail, ""));
		for (PreflightFinding f : t.findings()) {
			report.line(f.severity() == Severity.LEFT_OUT ? leftOutSection(loader) : "Mixin pre-flight warnings", findingLine(c.id(), f));
		}
		leftOutMixins.values().forEach(issue -> report.line(NEEDING_UNLOADED, c.id() + ": " + issue.substring(issue.indexOf("] ") + 2)));
		for (MixinFailures.Failure f : failed.values()) {
			report.line(FAILED_LAST_LAUNCH, c.id() + ": " + f.mixin() + " failed as Mixin applied it in the last launch (" + f.reason() + ")");
			// The diagnostics block the launch it failed in wrote, saying what this launch does about it.
			String block = DiagnosticsBlock.render(List.of(new DiagnosticsBlock.Entry(diagnosed(c), f.mixin(), f.target(), null)), launch(in),
					"leaves it out until this mod's jar, Fabricated, Minecraft or " + loader + " changes; delete .fabricated/" + MixinFailures.FILE_NAME
							+ " to try it again, and report it to Fabricated with this report");
			for (String line : block.split("\n")) report.line(FAILED_LAST_LAUNCH, "  " + line);
		}
		for (String n : t.notes()) report.line("Translation notes", c.id() + ": " + n);
		FabricApiPlan.Module planned = plan.module(c.id());
		if (planned != null && !planned.skipMixins().isEmpty()) {
			report.line("Fabric API mixins skipped (conflict with " + loader + ")", c.id() + ": " + planned.skipMixins()
					+ (planned.reason().isEmpty() ? "" : " - " + planned.reason()));
		}
		if (decision != null) decision.notes().forEach(n -> report.line("Package guard", c.id() + " " + n));
		if (linkageIssues != null) linkageIssues.forEach(i -> report.line("Linkage warnings (code that will fail if it runs)", c.id() + ": " + i));
	}

	/** User overrides, plus the mod's own hints and the plan's known-conflicting mixins for pass-through Fabric API modules. */
	static FabricatedConfig.ModOverride effectiveOverride(FabricatedConfig config, FabricApiPlan plan, Candidate c, List<AppliedPatch> patches) {
		FabricatedConfig.ModOverride user = config.override(c.id());
		FabricApiPlan.Module module = plan.module(c.id());
		Set<String> skip = new TreeSet<>(user.skipMixins());
		if (module != null) skip.addAll(module.skipMixins());
		skip.addAll(c.metadata().compatHints().skipMixins());
		for (AppliedPatch p : patches) skip.addAll(p.patch().skipMixins());
		if (skip.equals(user.skipMixins())) return user;
		return new FabricatedConfig.ModOverride(user.disabled(), Set.copyOf(skip), user.skipEntrypoints(), user.aliases(), user.ignorePreflight(),
				user.ignoreHints(), user.loadUnsupported());
	}

	/** The override with more mixins to skip. */
	private static FabricatedConfig.ModOverride withSkips(FabricatedConfig.ModOverride o, Set<String> skips) {
		if (o.skipMixins().containsAll(skips)) return o;
		Set<String> all = new TreeSet<>(o.skipMixins());
		all.addAll(skips);
		return new FabricatedConfig.ModOverride(o.disabled(), Set.copyOf(all), o.skipEntrypoints(), o.aliases(), o.ignorePreflight(), o.ignoreHints(),
				o.loadUnsupported());
	}

	/**
	 * A built-in mod's files: Fabric Loader gives every mod a root, and mods take the first without checking (OneConfig,
	 * and owo's data loader, which resolves every mod's {@code data} folder in its root: CORPUS-77). Minecraft's are the
	 * game's, Java's its home, the others those of the mod that provides them: MixinExtras is NeoForge's, which ships it,
	 * and on Forge the in-game mod's, which nests it.
	 */
	private List<Path> builtinFiles(String id) {
		return switch (id) {
			case "minecraft" -> in.gameFiles();
			case "java" -> List.of(Path.of(System.getProperty("java.home")));
			case "mixinextras" -> neoMods.containsKey("neoforge") ? neoMods.get("neoforge").files() : in.fabricatedFiles();
			default -> in.fabricatedFiles();
		};
	}

	private static void addBuiltin(FabricLoaderRuntime runtime, String id, String version, String name, List<String> aliases,
			Map<String, CustomValue> customValues, List<Path> files) {
		FabricModMetadata md = FabricModMetadata.builtin(id, parseVersion(version), name, "", customValues);
		ModOrigin origin = new ModContainerImpl.Origin(files.isEmpty() ? ModOrigin.Kind.UNKNOWN : ModOrigin.Kind.PATH, files, null, null);
		runtime.addMod(new ModContainerImpl(md, files, origin, null, List.of(), runtime, null), aliases);
	}

	/**
	 * A platform's or a NeoForge mod's version, as Fabric code compares it. A NeoForge mod's version may carry build
	 * metadata with a '+' of its own (Forgified Fabric API's {@code 0.116.15+2.3.6+1.21.1}), which Fabric's SemVer
	 * refuses, leaving a plain string no version range matches. Build metadata never orders versions, so such a version
	 * compares by what comes before its first '+', and keeps the rest as its build metadata.
	 */
	static Version parseVersion(String version) {
		String text = version == null || version.isEmpty() ? "0" : version;
		try {
			Version parsed = VersionParser.parse(text, false);
			int plus = text.indexOf('+');
			if (parsed instanceof SemanticVersion || plus <= 0) return parsed;
			SemanticVersion head;
			try {
				head = VersionParser.parseSemantic(text.substring(0, plus));
			} catch (VersionParsingException e) {
				return parsed;
			}
			int[] components = new int[head.getVersionComponentCount()];
			for (int i = 0; i < components.length; i++) components[i] = head.getVersionComponent(i);
			return new SemanticVersionImpl(components, head.getPrereleaseKey().orElse(null), text.substring(plus + 1));
		} catch (VersionParsingException e) {
			throw new IllegalArgumentException("Unparseable version " + version, e);
		}
	}
}
