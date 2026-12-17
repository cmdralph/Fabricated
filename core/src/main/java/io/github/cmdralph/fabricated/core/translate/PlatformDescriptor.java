package io.github.cmdralph.fabricated.core.translate;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricated.core.accesswidener.AccessTransformerConverter;
import io.github.cmdralph.fabricated.core.json.Json;
import io.github.cmdralph.fabricated.core.mixin.PlatformCoremods;

/**
 * How the platform's loader learns of a translated Fabric mod (docs/PORTING.md §6 item 5): where it reads a mod's
 * descriptor and in which dialect, what the overlay's manifest adds, whether it adds enum constants from a mod's
 * enum extension file, and which fields its coremods keep private. NeoForge's is {@link #NEOFORGE} and Forge's {@link #FORGE}; a branch for another loader hands the
 * pipeline its own.
 */
public interface PlatformDescriptor {
	/** NeoForge's ({@link NeoForge}). */
	PlatformDescriptor NEOFORGE = new NeoForge();

	/**
	 * NeoForge's: {@code META-INF/neoforge.mods.toml} as {@link ModsTomlWriter} writes it. A NeoForge version's own
	 * descriptor extends it (NeoForge 21.1's reads service files otherwise, {@link #serviceFiles}).
	 */
	class NeoForge implements PlatformDescriptor {
		/** For a NeoForge version's own descriptor; {@link #NEOFORGE} otherwise. */
		protected NeoForge() {
		}

		@Override
		public String path() {
			return ModsTomlWriter.PATH;
		}

		@Override
		public String write(ModsTomlWriter.Spec spec) {
			return ModsTomlWriter.write(spec);
		}
	}

	/** Forge's, 47 to 67 ({@link Forge}). */
	PlatformDescriptor FORGE = new Forge();

	/**
	 * Forge's, 47 to 67: {@code META-INF/mods.toml} in Forge's dialect ({@link ModsTomlWriter#writeForge}), the mixin
	 * configs in the manifest's {@code MixinConfigs}, where Mixin's default platform agent reads them (comma-separated),
	 * and no enum extension files. A Forge version's own descriptor extends it, so that it answers Forge's for all it
	 * doesn't change, methods added here later among them: Forge 47's wrapped Forge's method by method and answered
	 * NeoForge's defaults for the two added after it was written (PLAT-6).
	 */
	class Forge implements PlatformDescriptor {
		/** For a Forge version's own descriptor; {@link #FORGE} otherwise. */
		protected Forge() {
		}

		@Override
		public String loaderName() {
			return "Forge";
		}

		@Override
		public ServiceFiles serviceFiles() {
			return ServiceFiles.FROM_THE_GUARD;
		}

		@Override
		public String path() {
			return ModsTomlWriter.FORGE_PATH;
		}

		@Override
		public String write(ModsTomlWriter.Spec spec) {
			return ModsTomlWriter.writeForge(spec);
		}

		@Override
		public Map<String, String> manifestAttributes(ModsTomlWriter.Spec spec) {
			if (spec.mixins().isEmpty()) return Map.of();
			return Map.of("MixinConfigs", spec.mixins().stream().map(ModsTomlWriter.MixinConfigSpec::config).collect(Collectors.joining(",")));
		}

		@Override
		public boolean enumExtensions() {
			return false;
		}

		/** No: Forge runs Mixin itself, which names a mixin by its config alone and no mod in its handlers. */
		@Override
		public boolean mixinNamesMods() {
			return false;
		}

		/**
		 * No: Forge 47 to 67 read the lists in {@code forge}'s namespace, decode only the modifiers a list names, and read
		 * no {@code neoforge:conditions} (their {@code LootModifierManager}). The stubs only broke the {@code forge} lists,
		 * which Porting Lib reads on Fabric for 1.20.1 mods: Farmer's Delight's and Supplementaries' lost their
		 * {@code replace}, and neither Forge 47's manager nor Porting Lib's read them (CORPUS-98).
		 */
		@Override
		public boolean readsNeoForgeLootModifiers() {
			return false;
		}

		@Override
		public Map<String, String> privateFields() {
			return AccessTransformerConverter.FORGE_PRIVATE_FIELDS;
		}

		/**
		 * Yes: Fabricated's Mixin extension on Forge 47 to 67 applies them as a class's mixins apply (IRIS-1: Forge 47
		 * keeps {@code ShaderInstance}'s constructor taking a shader's name only to call the one taking its location).
		 */
		@Override
		public boolean handsOffConstructorArguments() {
			return true;
		}

		/**
		 * Forge 61 to 67's transformers of game classes ({@link PlatformCoremods#forge}, CORPUS-78); none for Forge 47's
		 * 1.20.1, whose branch describes its own.
		 */
		@Override
		public PlatformCoremods coremods(String minecraftVersion) {
			return PlatformCoremods.forge(minecraftVersion);
		}

		/**
		 * Mod Menu's only: Forge's in-game mod provides Mod Menu's API, not Forge Config API Port's, whose Fabric jar loads
		 * as other mods do, with its own copy of NeoForge's config classes, which Forge lacks (REPL-1). Mod Menu's jar stays
		 * out: Forge lists mods and their config screens itself, the screens Fabric mods offer through Mod Menu's API among
		 * them, and Mod Menu's hooks into the title screen, which Forge patches, stopped the Forge 66 client once it loaded.
		 */
		@Override
		public Map<String, String> replacedMods(String minecraftVersion) {
			return Map.of("modmenu", "Fabricated shows the config screens Fabric mods offer through Mod Menu's API in Forge's mod list;"
					+ " Mod Menu's own screens, which hook the title screen Forge patches, aren't loaded");
		}

		/**
		 * None beyond the packages the loader reads from Forge's layers and mod files: Forge has none of NeoForge's,
		 * which Forge Config API Port's Fabric jar copies and needs (PLAT-5).
		 */
		@Override
		public List<String> providedPackages() {
			return List.of();
		}

		/**
		 * Forge reads no mod's pack without metadata ("Missing metadata in pack mod:...", then "Missing data pack", in the
		 * forge branch's server smoke on Forge 64 to 66), where NeoForge makes one: the formats are those Fabricated's own
		 * in-game mod on Forge declares, whose pack loads on Forge 61 to 66.
		 */
		@Override
		public byte[] packMetadata(ModsTomlWriter.Spec spec) {
			Map<String, Object> pack = new LinkedHashMap<>();
			pack.put("description", spec.displayName());
			pack.put("min_format", 82);
			pack.put("max_format", 2048);
			return (Json.write(Map.of("pack", pack), true) + "\n").getBytes(StandardCharsets.UTF_8);
		}
	}

	/**
	 * Fabric mods Fabricated leaves out on this platform, by id, each with the report's line: their jar isn't loaded, and
	 * mods requiring them resolve at its version. NeoForge's by default, whose in-game mod provides their API (Forge
	 * Config API Port's Fabric API on NeoForge's config system, which the port copies; Mod Menu's API in NeoForge's mod
	 * list). From Minecraft 26.4 on the port loads: its copy is in packages of its own, and of NeoForge's it uses only the
	 * specs (CFG-5).
	 */
	default Map<String, String> replacedMods(String minecraftVersion) {
		Map<String, String> replaced = new LinkedHashMap<>();
		replaced.put("modmenu", "Fabricated shows the config screens Fabric mods offer through Mod Menu's API in NeoForge's mod list");
		if (!configPortHasItsOwnPackages(minecraftVersion)) {
			replaced.put("forgeconfigapiport", "Fabricated provides Forge Config API Port's Fabric API on NeoForge's own config system, which the port copies");
		}
		return replaced;
	}

	/** Whether Forge Config API Port for this Minecraft version has version 6 of its API, 26.4's. */
	private static boolean configPortHasItsOwnPackages(String minecraftVersion) {
		Matcher m = MixinCompat.MINECRAFT.matcher(minecraftVersion);
		if (!m.matches()) return false;
		int major = Integer.parseInt(m.group(1));
		return major > 26 || major == 26 && Integer.parseInt(m.group(2)) >= 4;
	}

	/**
	 * Package prefixes (internal form) the platform's loader owns besides the libraries every platform provides
	 * ({@code PlatformLibraries.PROVIDED_PACKAGES}) and the packages the loader reads from the platform's layers: a Fabric
	 * mod's copy of a package there is left out for the platform's. NeoForge's by default, its whole namespace.
	 */
	default List<String> providedPackages() {
		return List.of("net/neoforged/");
	}

	/**
	 * Package prefixes of the libraries every platform provides ({@code PlatformLibraries.PROVIDED_PACKAGES}) that this
	 * platform's game doesn't have: a Fabric mod's copy of a package there stays the mod's. None by default; Minecraft
	 * 1.19.2 has no JOML, which the game ships from 1.19.3, so a mod for it nests its own (Sodium 0.4).
	 */
	default List<String> absentLibraryPackages() {
		return List.of();
	}

	/**
	 * Who reads a translated Fabric mod's service files ({@code META-INF/services}) to make its module declare them.
	 * Java's modules take only binary class names, of the service and of each provider, where Fabric's class path reads
	 * a file as ServiceLoader does: a comment from any {@code #}, the rest of the line trimmed.
	 */
	enum ServiceFiles {
		/**
		 * The platform reads each file itself as it is (SecureJarHandler 3's {@code Provider.fromPath}: strict UTF-8, every
		 * line trimmed a provider's name unless blank or begun by {@code #}), and a file it can't take stops the module
		 * being built: a mod's own file it would refuse is left out. NeoForge 21.1's.
		 */
		AS_THEY_ARE,
		/**
		 * The platform reads them itself as ServiceLoader does (UTF-8 with replacement, a comment cut), each file named as a
		 * class, a qualified name or not, handed to the module: NeoForge on FML 10 and later.
		 */
		AS_SERVICE_LOADER_DOES,
		/**
		 * The module declares what the package guard decided ({@code PackageGuard.Decision#provides}), read as ServiceLoader
		 * reads it, a line or a file not naming a class left out: Forge's, whose module metadata Fabricated writes. Its
		 * reader still reads every service file of a module's jars as it opens them, strictly as UTF-8 (securemodules, since
		 * Forge 52), so a file whose bytes aren't is left out of the module, its providers declared all the same.
		 */
		FROM_THE_GUARD
	}

	/** Who reads a translated mod's service files ({@link ServiceFiles}): NeoForge's on FML 10 and later by default. */
	default ServiceFiles serviceFiles() {
		return ServiceFiles.AS_SERVICE_LOADER_DOES;
	}

	/** The loader's name as players know it, for Fabricated's report: {@code NeoForge} by default. */
	default String loaderName() {
		return "NeoForge";
	}

	/** Where the platform's loader reads a mod's descriptor in its jar. */
	String path();

	/** The translated mod's descriptor. */
	String write(ModsTomlWriter.Spec spec);

	/** Attributes the overlay's manifest needs besides Fabricated's own; none by default. */
	default Map<String, String> manifestAttributes(ModsTomlWriter.Spec spec) {
		return Map.of();
	}

	/** Whether the platform's loader adds enum constants from the file a descriptor names (ENUM-1). */
	default boolean enumExtensions() {
		return true;
	}

	/**
	 * Whether the platform's Mixin names a mixin's mod, in its messages ({@code <config>:<mixin> from mod <id>}) and in
	 * the handlers it merges ({@code handler$<id>$<mod id>$<name>}): Fabric's does, which NeoForge runs, so NeoForge's by
	 * default.
	 */
	default boolean mixinNamesMods() {
		return true;
	}

	/**
	 * Whether the platform reads global loot modifiers as NeoForge does: the list in {@code neoforge}'s namespace from
	 * every jar, and each file through its {@code neoforge:conditions}. Translation then turns off those a Fabric jar
	 * carries for its NeoForge build, which Fabric doesn't read (CORPUS-23). NeoForge's by default.
	 */
	default boolean readsNeoForgeLootModifiers() {
		return true;
	}

	/**
	 * The fields the platform's loader reads through a getter its patches add and requires to stay private, as
	 * {@code owner field} in the game's runtime names, to that getter: an access widener can't open them (PLAT-4).
	 * NeoForge's by default.
	 */
	default Map<String, String> privateFields() {
		return AccessTransformerConverter.NEOFORGE_PRIVATE_FIELDS;
	}

	/**
	 * The platform's own transformers of game classes, which change them as they load before Mixin applies any mod's
	 * mixins: pre-flight reads the game's classes as they leave them (CORPUS-61). NeoForge's by default.
	 */
	default PlatformCoremods coremods(String minecraftVersion) {
		return PlatformCoremods.neoForge(minecraftVersion);
	}

	/**
	 * Whether the platform has a constructor whose arguments a translated mixin's field names hand them to the one it
	 * calls, once Mixin has applied the class's mixins ({@code ConstructorHandoffs}): pre-flight then points an injector
	 * into a constructor the platform keeps only to call another one at that one, its handler given the arguments of the
	 * first (IRIS-1). Not by default: NeoForge's in-game mod applies none.
	 */
	default boolean handsOffConstructorArguments() {
		return false;
	}

	/**
	 * The {@code pack.mcmeta} a mod whose jar has none is given, as Fabric API's resource loader gives every mod's
	 * resources one on Fabric; null when the platform's loader makes its own (NeoForge).
	 */
	default byte[] packMetadata(ModsTomlWriter.Spec spec) {
		return null;
	}
}
