package io.github.cmdralph.fabricated.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricated.core.metadata.FabricModJsonParser;
import io.github.cmdralph.fabricated.core.metadata.FabricModMetadata;
import io.github.cmdralph.fabricated.core.remap.LazyMappingTable;
import io.github.cmdralph.fabricated.core.remap.MappingTable;
import io.github.cmdralph.fabricated.core.report.DiagnosticsBlock;
import io.github.cmdralph.fabricated.core.report.KnownLimits;
import io.github.cmdralph.fabricated.core.runtime.registrants.RegistersAsItLoads;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.EntrypointException;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.entrypoint.EntrypointStorage;
import net.fabricmc.loader.impl.metadata.EntrypointMetadata;

class FabricLoaderRuntimeTest {
	static final List<String> CALLS = new ArrayList<>();

	public static final class Good implements ModInitializer {
		@Override
		public void onInitialize() {
			CALLS.add("good");
		}
	}

	public static final class Bad implements ModInitializer {
		@Override
		public void onInitialize() {
			throw new IllegalStateException("boom");
		}
	}

	public static final class Added implements ModInitializer {
		@Override
		public void onInitialize() {
			CALLS.add("added");
		}
	}

	private static FabricLoaderRuntime runtime() {
		return new FabricLoaderRuntime(EnvType.SERVER, Path.of("game"), Path.of("game/config"), "26.2", false,
				MappingResolvers.identity(), () -> new String[] {"--accessToken", "secret", "--nogui"});
	}

	private static ModContainerImpl mod(FabricLoaderRuntime rt, String id, String mainClass) throws Exception {
		FabricModMetadata md = FabricModJsonParser.parse("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0\","
				+ "\"provides\":[\"" + id + "-provided\"],\"entrypoints\":{\"main\":[\"" + mainClass + "\"],\"custom\":[\"" + mainClass + "\"]}}");
		ModContainerImpl c = new ModContainerImpl(md, List.of(), new ModContainerImpl.Origin(ModOrigin.Kind.PATH, List.of(), null, null), null, List.of(), rt, null);
		rt.addMod(c, md.getProvides());
		rt.addEntrypoints(c, md.entrypoints());
		return c;
	}

	@Test
	void aJvmFailureWrappedByReflectionIsNotOnlyTheModsFailure() {
		OutOfMemoryError oom = new OutOfMemoryError();
		assertSame(oom, EntrypointRunner.fatalCause(new RuntimeException("adapter", new java.lang.reflect.InvocationTargetException(oom))));
		assertNull(EntrypointRunner.fatalCause(new RuntimeException(new StackOverflowError())), "a stack overflow is the mod's own failure");
		RuntimeException a = new RuntimeException();
		RuntimeException b = new RuntimeException(a);
		a.initCause(b);
		assertNull(EntrypointRunner.fatalCause(b), "a looping cause chain ends");
	}

	@Test
	void runsEntrypointsInOrderAndIsolatesFailures() throws Exception {
		CALLS.clear();
		FabricLoaderRuntime rt = runtime();
		mod(rt, "good_mod", Good.class.getName());
		mod(rt, "bad_mod", Bad.class.getName());
		AtomicReference<String> context = new AtomicReference<>();
		List<String> contexts = new ArrayList<>();
		EntrypointRunner runner = new EntrypointRunner(rt, new EntrypointRunner.ContextHook() {
			@Override
			public void enter(String modId) {
				context.set(modId);
				contexts.add(modId);
			}

			@Override
			public void exit() {
				context.set(null);
			}
		});
		List<EntrypointRunner.Failure> failures = runner.run("main", ModInitializer.class, ModInitializer::onInitialize);
		assertEquals(List.of("good"), CALLS);
		assertEquals(1, failures.size());
		assertEquals("bad_mod", failures.getFirst().modId());
		assertTrue(failures.getFirst().describe().contains("boom"));
		assertEquals(List.of("good_mod", "bad_mod"), contexts);
		assertEquals(null, context.get());
		assertTrue(runner.run("main", ModInitializer.class, ModInitializer::onInitialize).isEmpty(), "a failed mod's entrypoints are skipped");
	}

	/** A mod whose entrypoint registers an entry of the platform's namespace and throws, as the runner records it (CORPUS-121). */
	public static final class Registering implements ModInitializer {
		@Override
		public void onInitialize() {
			RECORDING.add(PlatformIdRegistrations.recording());
			PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
			throw new IllegalStateException("after registering");
		}
	}

	private static final List<Boolean> RECORDING = new ArrayList<>();

	/**
	 * CORPUS-121: the platform's entries an entrypoint registers are recorded with its mod while it runs, and nothing is
	 * recorded once it has, failing or not, as the runner stops recording in its {@code finally}.
	 */
	@Test
	void registrationsAreRecordedWhileAnEntrypointRunsOnly() throws Exception {
		PlatformIdRegistrations.clear();
		RECORDING.clear();
		FabricLoaderRuntime rt = runtime();
		mod(rt, "loot_mod", Registering.class.getName());
		EntrypointRunner runner = new EntrypointRunner(rt, new EntrypointRunner.ContextHook() {
			@Override
			public void enter(String modId) {
			}

			@Override
			public void exit() {
			}
		});
		assertEquals(1, runner.run("main", ModInitializer.class, ModInitializer::onInitialize).size());
		assertEquals(List.of(true), RECORDING);
		assertEquals("loot_mod", PlatformIdRegistrations.registrant("minecraft:loot_condition_type", "forge:loot_table_id").modId());
		assertFalse(PlatformIdRegistrations.recording(), "the failed entrypoint's mod is no longer running");
		PlatformIdRegistrations.registered("minecraft:block", "forge:later", "forge");
		assertNull(PlatformIdRegistrations.registrant("minecraft:block", "forge:later"));
		PlatformIdRegistrations.clear();
	}

	public static final class TouchesAnotherModsClass implements ModInitializer {
		@Override
		public void onInitialize() {
			if (!RegistersAsItLoads.REGISTERED) throw new IllegalStateException("not initialized");
		}
	}

	/**
	 * CORPUS-121: an entry a class of another mod registers as it is initialized, while an entrypoint runs, is that mod's
	 * code's, named with the frame of it that registered; the entrypoint's mod was named before.
	 */
	@Test
	void anEntryAnotherModsClassRegistersAsItIsInitializedNamesThatMod() throws Exception {
		PlatformIdRegistrations.clear();
		FabricLoaderRuntime rt = runtime();
		mod(rt, "entry_mod", TouchesAnotherModsClass.class.getName());
		EntrypointRunner runner = new EntrypointRunner(rt, new EntrypointRunner.ContextHook() {
			@Override
			public void enter(String modId) {
			}

			@Override
			public void exit() {
			}
		});
		assertEquals(List.of(), runner.run("main", ModInitializer.class, ModInitializer::onInitialize));
		DiagnosticsBlock.Mod entry = new DiagnosticsBlock.Mod("entry_mod", "Entry Mod", "1.0", "entry_mod-1.0.jar");
		DiagnosticsBlock.Mod other = new DiagnosticsBlock.Mod("other_mod", "Other Mod", "2.0", "other_mod-2.0.jar");
		DiagnosticsBlock block = new DiagnosticsBlock(List.of(
				new DiagnosticsBlock.Owner(entry, "entry_mod", Set.of(TouchesAnotherModsClass.class.getPackageName().replace('.', '/')), Set.of()),
				new DiagnosticsBlock.Owner(other, "other_mod", Set.of(RegistersAsItLoads.class.getPackageName().replace('.', '/')), Set.of())), false);
		KnownLimits.RegisteredAgain again = KnownLimits.ofRegisteredAgain("Forge", "1.19.2", new RuntimeException("Attempted to register ID"
				+ " ResourceKey[minecraft:loot_condition_type / forge:loot_table_id] at different raw IDs (19, 23)!"), (registry, id) -> {
					PlatformIdRegistrations.Registration r = PlatformIdRegistrations.registrant(registry, id);
					return r == null ? null : block.registrant(r.modId(), r.entrypoint(), r.frames());
				});
		PlatformIdRegistrations.clear();
		assertEquals(other, again.by().mod(), "the class's mod, not the entrypoint's");
		assertTrue(again.by().frame().startsWith(RegistersAsItLoads.class.getName() + ".<clinit>(RegistersAsItLoads.java:"), again.by().frame());
		assertEquals("Known limit on Forge 1.19.2: forge:loot_table_id, an entry of Forge's own, was registered into minecraft:loot_condition_type by"
				+ " the code of the Fabric mod Other Mod (other_mod-2.0.jar) as Entry Mod's main entrypoint ran; Forge registers it again after the"
				+ " Fabric mods' main entrypoints have run, and Fabric API's registry sync refuses it there, stopping the game (\"different raw IDs\");"
				+ " use the Forge build of Other Mod (CORPUS-121)", again.limit());
	}

	/** CORPUS-120: where the mapping table fails to load, the side's question answers no, and the failure is described. */
	@Test
	void aMappingTableThatFailsToLoadTellsNothingOfTheSide() {
		abstract class Failing implements net.fabricmc.loader.api.MappingResolver, MappingResolvers.SideClasses {
		}
		Failing resolver = new Failing() {
			@Override
			public boolean otherSideOnly(String name) {
				throw new IllegalStateException("Fabricated could not load the mappings");
			}

			@Override
			public java.util.Collection<String> getNamespaces() {
				return List.of();
			}

			@Override
			public String getCurrentRuntimeNamespace() {
				return "named";
			}

			@Override
			public String mapClassName(String namespace, String className) {
				return className;
			}

			@Override
			public String unmapClassName(String namespace, String className) {
				return className;
			}

			@Override
			public String mapFieldName(String namespace, String owner, String name, String descriptor) {
				return name;
			}

			@Override
			public String mapMethodName(String namespace, String owner, String name, String descriptor) {
				return name;
			}
		};
		EntrypointRunner.Failure failure = new EntrypointRunner.Failure("m", "main", "x.Y", new ClassNotFoundException("net.minecraft.class_746"),
				EntrypointRunner.side(EnvType.SERVER, resolver));
		assertTrue(failure.describe().contains("remapping miss"), failure.describe());
	}

	/**
	 * A Fabric mod's package directories are found in its jar, as Fabric Loader's class loader finds them (SCAN-1), even
	 * in a jar without directory entries; files are not, nor anything outside the jar, nor mods the game doesn't load.
	 */
	/** PACK-2: a built-in pack's directory in the overlay, whose files take priority over the mod's; the roots stay the jar's. */
	@Test
	void aContainerFindsDirectoriesOfItsOverlay(@TempDir Path dir) throws Exception {
		Path overlay = dir.resolve("overlay.jar");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(overlay))) {
			zip.putNextEntry(new ZipEntry("resourcepacks/extra/data/test/recipe/conditioned.json"));
			zip.write("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		FabricModMetadata md = FabricModJsonParser.parse("{\"schemaVersion\":1,\"id\":\"packed\",\"version\":\"1.0\"}");
		ModContainerImpl mod = new ModContainerImpl(md, List.of(), new ModContainerImpl.Origin(ModOrigin.Kind.PATH, List.of(), null, null),
				null, List.of(), runtime(), overlay);
		assertTrue(mod.overlayDirectory("resourcepacks/extra").map(p -> Files.isRegularFile(p.resolve("data/test/recipe/conditioned.json"))).orElse(false));
		assertTrue(mod.overlayDirectory("resourcepacks/other").isEmpty());
		assertTrue(mod.getRootPaths().isEmpty(), "the overlay isn't a root");
		ModContainerImpl plain = new ModContainerImpl(md, List.of(), new ModContainerImpl.Origin(ModOrigin.Kind.PATH, List.of(), null, null),
				null, List.of(), runtime(), null);
		assertTrue(plain.overlayDirectory("resourcepacks/extra").isEmpty());
	}

	@Test
	void findsFabricModsDirectories(@TempDir Path dir) throws Exception {
		Path jar = dir.resolve("scanned.jar");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
			zip.putNextEntry(new ZipEntry("com/example/scanned/module/Registered.class"));
			zip.write(new byte[] {(byte) 0xCA, (byte) 0xFE});
			zip.closeEntry();
		}
		FabricLoaderRuntime rt = runtime();
		FabricModMetadata md = FabricModJsonParser.parse("{\"schemaVersion\":1,\"id\":\"scanned\",\"version\":\"1.0\"}");
		ModContainerImpl mod = new ModContainerImpl(md, List.of(jar), new ModContainerImpl.Origin(ModOrigin.Kind.PATH, List.of(jar), null, null),
				null, List.of(), rt, null);
		rt.addMod(mod, List.of());
		assertTrue(rt.fabricModDirectories("com/example/scanned/module").isEmpty(), "not before the game layer loads it");
		rt.setClassLoader(mod, getClass().getClassLoader());

		List<Path> found = rt.fabricModDirectories("com/example/scanned/module");
		assertEquals(1, found.size(), found.toString());
		assertTrue(Files.exists(found.getFirst().resolve("Registered.class")));
		assertEquals(found, rt.fabricModDirectories("com/example/scanned/module/"));
		String uri = found.getFirst().toUri().toString();
		assertTrue(uri.startsWith("jar:file:") && uri.contains("!/com/example/scanned/module"), uri);
		assertTrue(rt.fabricModDirectories("com/example/scanned/module/Registered.class").isEmpty(), "a file is the game loader's to find");
		assertTrue(rt.fabricModDirectories("com/example/../../..").isEmpty(), "nothing outside the jar");
		assertTrue(rt.fabricModDirectories("com/example/missing").isEmpty());
	}

	@Test
	void exposesModsEntrypointsAndSharesInstances() throws Exception {
		FabricLoaderRuntime rt = runtime();
		mod(rt, "good_mod", Good.class.getName());
		assertTrue(rt.isModLoaded("good_mod"));
		assertTrue(rt.isModLoaded("good_mod-provided"));
		assertEquals(1, rt.getAllMods().size(), "aliases are not duplicated");
		List<ModInitializer> custom = rt.getEntrypoints("custom", ModInitializer.class);
		List<ModInitializer> main = rt.getEntrypoints("main", ModInitializer.class);
		assertSame(custom.getFirst(), main.getFirst(), "same declaration and type gives the same instance");
		assertEquals("good_mod", rt.getEntrypointContainers("main", ModInitializer.class).getFirst().getProvider().getMetadata().getId());
		assertEquals(List.of("--nogui"), List.of(rt.getLaunchArguments(true)));
		assertEquals(EnvType.SERVER, rt.getEnvironmentType());

		mod(rt, "bad_mod", "does.not.Exist");
		assertThrows(EntrypointException.class, () -> rt.getEntrypoints("main", ModInitializer.class));
		// Containers create their instance when asked, so a broken one doesn't hide the others.
		List<EntrypointContainer<ModInitializer>> containers = rt.getEntrypointContainers("main", ModInitializer.class);
		assertEquals(2, containers.size());
		assertSame(main.getFirst(), containers.getFirst().getEntrypoint());
		assertThrows(EntrypointException.class, () -> containers.get(1).getEntrypoint());
	}

	/**
	 * LOADER-4: a mod adds an entrypoint to Fabric Loader's storage as FrozenLib does, by reflection on
	 * {@code FabricLoaderImpl}'s private fields and with a container it tests against Fabric Loader's class; the loader
	 * then returns it after those the mods' metadata declares. This installs the runtime for the rest of the JVM's tests,
	 * none of which reads the installed loader.
	 */
	@Test
	@SuppressWarnings("unchecked")
	void anEntrypointAddedToFabricLoadersStorageComesAfterTheDeclaredOnes() throws Exception {
		CALLS.clear();
		FabricLoaderRuntime rt = runtime();
		mod(rt, "good_mod", Good.class.getName());
		ModContainerImpl removed = mod(rt, "removed_mod", Good.class.getName());
		rt.removeMod("removed_mod");
		rt.install();
		FabricLoaderImpl loader = FabricLoaderImpl.INSTANCE;
		Field storageField = FabricLoaderImpl.class.getDeclaredField("entrypointStorage");
		storageField.setAccessible(true);
		Field adapterField = FabricLoaderImpl.class.getDeclaredField("adapterMap");
		adapterField.setAccessible(true);
		EntrypointStorage storage = (EntrypointStorage) storageField.get(loader);
		Map<String, LanguageAdapter> adapters = (Map<String, LanguageAdapter>) adapterField.get(loader);
		net.fabricmc.loader.impl.ModContainerImpl container =
				(net.fabricmc.loader.impl.ModContainerImpl) loader.getModContainer("good_mod").orElseThrow();

		storage.add(container, "main", metadata("default", Added.class.getName()), adapters);
		rt.getEntrypoints("main", ModInitializer.class).forEach(ModInitializer::onInitialize);

		assertEquals(List.of("good", "added"), CALLS);
		assertThrows(Exception.class, () -> storage.add(container, "main", metadata("kotlin", Added.class.getName()), adapters),
				"an adapter the map lacks is refused, as Fabric Loader refuses it");
		assertThrows(UnsupportedOperationException.class, () -> adapters.put("kotlin", adapters.get("default")));
		assertThrows(IllegalArgumentException.class, () -> rt.addEntrypoint(removed, "main", "default", Added.class.getName()),
				"a mod that won't load declares none");
		assertEquals(2, rt.getEntrypoints("main", ModInitializer.class).size());
	}

	private static EntrypointMetadata metadata(String adapter, String value) {
		return new EntrypointMetadata() {
			@Override
			public String getAdapter() {
				return adapter;
			}

			@Override
			public String getValue() {
				return value;
			}
		};
	}

	@Test
	void aRemovedModIsGone() throws Exception {
		FabricLoaderRuntime rt = runtime();
		mod(rt, "good_mod", Good.class.getName());
		rt.removeMod("good_mod");
		assertFalse(rt.isModLoaded("good_mod"));
		assertFalse(rt.isModLoaded("good_mod-provided"), "its other ids go too");
		assertTrue(rt.getAllMods().isEmpty());
		assertTrue(rt.getEntrypoints("main", ModInitializer.class).isEmpty());
	}

	@Test
	void objectShareNotifiesWaiters() {
		ObjectShareImpl share = new ObjectShareImpl();
		List<Object> seen = new ArrayList<>();
		share.whenAvailable("mod:key", (k, v) -> seen.add(v));
		share.put("mod:key", "value");
		assertEquals(List.of("value"), seen);
		assertEquals("value", share.putIfAbsent("mod:key", "other"));
		assertThrows(IllegalArgumentException.class, () -> share.get("nonamespace"));
	}

	@Test
	void mappingResolversTranslateIntermediaryNames() {
		MappingTable table = MappingTable.fromMembers(Map.of("net/minecraft/class_1", "net/minecraft/world/Level"),
				Map.of("method_5", Map.of("net/minecraft/class_1.method_5()V", "tick")));
		MappingResolver r = MappingResolvers.intermediary(new LazyMappingTable(() -> table));
		assertEquals("named", r.getCurrentRuntimeNamespace());
		assertEquals("net.minecraft.world.Level", r.mapClassName("intermediary", "net.minecraft.class_1"));
		assertEquals("net.minecraft.class_1", r.unmapClassName("intermediary", "net.minecraft.world.Level"));
		assertEquals("tick", r.mapMethodName("intermediary", "net.minecraft.class_1", "method_5", "()V"));
		assertEquals("unchanged", r.mapClassName("official", "unchanged"));
		MappingResolver id = MappingResolvers.identity();
		assertEquals("official", id.getCurrentRuntimeNamespace());
		assertEquals("a.B", id.mapClassName("intermediary", "a.B"));
	}

	@Test
	void sanitizedLaunchArgumentsDropEverySensitiveValue() {
		FabricLoaderRuntime rt = new FabricLoaderRuntime(EnvType.CLIENT, Path.of("game"), Path.of("game/config"), "26.2", false,
				MappingResolvers.identity(), () -> new String[] {"--username", "Steve", "--proxyPass", "hunter2", "--UUID", "abc",
						"--userProperties", "{}", "--accessToken=secret", "--gameDir", "game"});
		assertEquals(List.of("--gameDir", "game"), List.of(rt.getLaunchArguments(true)));
	}

	@Test
	void hyphenatedFabricIdsFindTheirNeoForgeBuild() throws Exception {
		FabricLoaderRuntime rt = runtime();
		mod(rt, "cloth_config", "missing.Main");
		org.junit.jupiter.api.Assertions.assertTrue(rt.isModLoaded("cloth-config"));
		org.junit.jupiter.api.Assertions.assertTrue(rt.getModContainer("cloth-config").isPresent());
	}
}
