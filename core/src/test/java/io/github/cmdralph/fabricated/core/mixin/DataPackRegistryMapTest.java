package io.github.cmdralph.fabricated.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricated.core.testutil.BytesClassLoader;
import io.github.cmdralph.fabricated.core.testutil.TestSources;

/**
 * Forge 43's map of the data pack registries kept where a mod's mixin replaces it with a copy (CORPUS-128), on the JVM:
 * the initializer as Forge 43 patches it, a copy as BCLib's {@code @ModifyArg} makes it, and the registry Forge adds later.
 */
class DataPackRegistryMapTest {
	private static final Map<String, String> SOURCES = Map.of(
			"net/minecraft/Util.java", "package net.minecraft; public class Util { public static <T> T make(java.util.function.Supplier<T> s) { return s.get(); } }",
			"net/minecraftforge/registries/DataPackRegistriesHooks.java", """
					package net.minecraftforge.registries;
					import java.util.*;
					public final class DataPackRegistriesHooks {
						static Map<String, String> copy;
						public static Map<String, String> grabBuiltinRegistries(Map<String, String> vanilla) {
							copy = new HashMap<>(vanilla);
							Map<String, String> view = Collections.unmodifiableMap(copy);
							io.github.cmdralph.fabricated.forge.DataPackRegistries.viewed(view);
							return view;
						}
						public static void addRegistryCodec(String key, String data) { copy.put(key, data); }
						public static Map<String, String> copy() { return copy; }
					}
					""",
			"io/github/cmdralph/fabricated/forge/DataPackRegistries.java", """
					package io.github.cmdralph.fabricated.forge;
					import java.util.Map;
					public final class DataPackRegistries {
						private static Map<String, String> view;
						public static void viewed(Map<String, String> v) { view = v; }
						public static Map<String, String> kept(Map<String, String> assigned) {
							return io.github.cmdralph.fabricated.core.mixin.DataPackRegistryMap.kept(assigned, view,
									net.minecraftforge.registries.DataPackRegistriesHooks.copy());
						}
					}
					""",
			"test/Copy.java", """
					package test;
					import java.util.*;
					import java.util.function.Supplier;
					public final class Copy {
						public static String mode = "none";
						public static Supplier<Map<String, String>> wrap(Supplier<Map<String, String>> vanilla) {
							if (mode.equals("none")) return vanilla;
							return () -> {
								Map<String, String> copy = new HashMap<>(vanilla.get());
								if (mode.equals("replace")) copy.put("minecraft:dimension_type", "the mod's");
								copy.put("bclib:biomes", "bclib");
								return Collections.unmodifiableMap(copy);
							};
						}
					}
					""",
			"net/minecraft/core/RegistryAccess.java", """
					package net.minecraft.core;
					import java.util.Map;
					public interface RegistryAccess {
						Map<String, String> REGISTRIES = net.minecraft.Util.make(test.Copy.wrap(
								() -> net.minecraftforge.registries.DataPackRegistriesHooks.grabBuiltinRegistries(Map.of("minecraft:dimension_type", "vanilla"))));
					}
					""",
			"net/minecraft/core/Other.java", "package net.minecraft.core; public interface Other { java.util.Map<String, String> M = new java.util.HashMap<>(); }");

	/** RegistryAccess's map once Forge added its own registry, a copy made as {@code mode} says, transformed or not. */
	private static Map<?, ?> registries(Map<String, byte[]> classes, String mode, boolean transformed) throws Exception {
		Map<String, byte[]> loaded = new HashMap<>(classes);
		if (transformed) {
			ClassNode node = new ClassNode();
			new ClassReader(classes.get("net/minecraft/core/RegistryAccess")).accept(node, 0);
			assertTrue(DataPackRegistryMap.transform(node));
			ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
			node.accept(writer);
			loaded.put("net/minecraft/core/RegistryAccess", writer.toByteArray());
		}
		ClassLoader loader = new BytesClassLoader(loaded);
		loader.loadClass("test.Copy").getField("mode").set(null, mode);
		Map<?, ?> registries = (Map<?, ?>) loader.loadClass("net.minecraft.core.RegistryAccess").getField("REGISTRIES").get(null);
		loader.loadClass("net.minecraftforge.registries.DataPackRegistriesHooks").getMethod("addRegistryCodec", String.class, String.class)
				.invoke(null, "forge:biome_modifier", "forge");
		return registries;
	}

	@Test
	void aCopyAddingEntriesKeepsForgesViewWithThemAndWhatForgeAddsLater(@TempDir Path dir) throws Exception {
		Map<String, byte[]> classes = TestSources.compile(dir, SOURCES);
		assertEquals(Map.of("minecraft:dimension_type", "vanilla", "bclib:biomes", "bclib", "forge:biome_modifier", "forge"),
				registries(classes, "add", true), "the copy's entry and Forge's later one");
		assertFalse(registries(classes, "add", false).containsKey("forge:biome_modifier"), "untransformed, the copy misses Forge's");
		assertEquals(Map.of("minecraft:dimension_type", "vanilla", "forge:biome_modifier", "forge"), registries(classes, "none", true),
				"no mod touched it: Forge's view, as it was");
		assertEquals(Map.of("minecraft:dimension_type", "the mod's", "bclib:biomes", "bclib"), registries(classes, "replace", true),
				"a copy replacing one of Forge's entries stays as the mod made it");
	}

	@Test
	void onlyForge43sRegistryAccessIsTransformed(@TempDir Path dir) throws Exception {
		Map<String, byte[]> classes = TestSources.compile(dir, SOURCES);
		ClassNode other = new ClassNode();
		new ClassReader(classes.get("net/minecraft/core/Other")).accept(other, 0);
		assertFalse(DataPackRegistryMap.transform(other));
		// As Forge 47's: a RegistryAccess that never calls Forge's hooks.
		Map<String, String> later = new HashMap<>(SOURCES);
		later.put("net/minecraft/core/RegistryAccess.java", "package net.minecraft.core; public interface RegistryAccess { java.util.Map<String, String> REGISTRIES"
				+ " = new java.util.HashMap<>(); }");
		ClassNode registryAccess = new ClassNode();
		new ClassReader(TestSources.compile(dir.resolve("later"), later).get("net/minecraft/core/RegistryAccess")).accept(registryAccess, 0);
		assertFalse(DataPackRegistryMap.transform(registryAccess));
	}

	@Test
	void keptKeepsWhatAModOnlyAdded() {
		Map<String, String> forges = new HashMap<>(Map.of("a", "1"));
		Map<String, String> view = java.util.Collections.unmodifiableMap(forges);
		assertSame(view, DataPackRegistryMap.kept(view, view, forges));
		Map<String, String> removed = Map.of("b", "2");
		assertSame(removed, DataPackRegistryMap.kept(removed, view, forges), "a copy without one of Forge's entries");
		assertSame(view, DataPackRegistryMap.kept(Map.of("a", "1", "b", "2"), view, forges));
		assertEquals(Map.of("a", "1", "b", "2"), forges);
		Map<String, String> none = Map.of("c", "3");
		assertSame(none, DataPackRegistryMap.kept(none, null, forges), "Forge's hook never ran");
	}
}
