package io.github.cmdralph.fabricated.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.bytecode.InstalledClasses;
import io.github.cmdralph.fabricated.core.testutil.TestSources;

/**
 * LAMBDA-15: an injector naming a lambda of vanilla's whose code the patch changed, and whose number it gave to another,
 * is pointed at the one lambda of its kind that keeps vanilla's calls.
 */
class ChangedLambdaTest {
	private static final String SET_KEY = "Lnet/minecraft/client/Options;setKey(I)V";
	private static final String SELECTOR = "lambda$new$1";

	private static final String CHANGE = "add(button -> options.start());";
	private static final String RESET = "add(button -> { options.setKey(1); options.save(); });";
	/** NeoForge's additions: a lambda of its own before the reset button's, and a call in that one. */
	private static final String BUILDER = "build(name -> name.trim());";
	private static final String PATCHED = "add(button -> { options.setDefault(); options.setKey(1); options.save(); });";
	/** As NeoForge 26.2 and 26.3 have it: the reset lambda takes {@code this}. */
	private static final String PATCHED_INSTANCE = "add(button -> { touch(); options.setDefault(); options.setKey(1); options.save(); });";

	private static final String WRAP = wrap("", "private static void wrap(Options options, int key, Operation<Void> original)");

	@Test
	void theWrapperFollowsVanillasLambdaToTheOneTakingThisThatKeepsItsCalls(@TempDir Path dir) throws Exception {
		Run run = run(dir, CHANGE + BUILDER + PATCHED_INSTANCE, WRAP);
		assertTrue(run.before().stream().anyMatch(f -> f.message().contains("setKey")), run.before().toString());
		assertEquals("lambda$new$2(Lnet/minecraft/client/Options;Lnet/minecraft/client/Button;)V", run.selector(), run.notes().toString());
		assertTrue(run.notes().stream().anyMatch(f -> f.message().contains("expects a call to setKey in vanilla's lambda$new$1, which this game build"
				+ " numbers lambda$new$2")), run.notes().toString());
		assertEquals(List.of(), run.after());
	}

	@Test
	void theWrapperFollowsVanillasLambdaToTheStaticOneThatKeepsItsCalls(@TempDir Path dir) throws Exception {
		Run run = run(dir, CHANGE + BUILDER + PATCHED, WRAP);
		assertEquals("lambda$new$2(Lnet/minecraft/client/Options;Lnet/minecraft/client/Button;)V", run.selector(), run.notes().toString());
		assertEquals(List.of(), run.after());
	}

	@Test
	void aLambdaThatKeepsItsNameIsLeftAsItIs(@TempDir Path dir) throws Exception {
		// NeoForge 26.1.2's: the call is added, the number is vanilla's.
		Run run = run(dir, CHANGE + PATCHED, WRAP);
		assertNull(run.repaired(), run.notes().toString());
		assertEquals(List.of(), run.before());
	}

	@Test
	void nothingMovesWhereTheLambdaCantBeTold(@TempDir Path dir) throws Exception {
		Map<String, String> cases = new HashMap<>();
		cases.put("two candidates", CHANGE + BUILDER + PATCHED + "add(button -> { options.setKey(1); options.save(); options.start(); });");
		cases.put("a call of vanilla's missing", CHANGE + BUILDER + "add(button -> { options.setDefault(); options.setKey(1); });");
		cases.put("vanilla's calls out of order", CHANGE + BUILDER + "add(button -> { options.save(); options.setKey(1); });");
		cases.put("the call made more often", CHANGE + BUILDER + "add(button -> { options.setKey(1); options.save(); options.setKey(2); });");
		for (Map.Entry<String, String> stays : cases.entrySet()) {
			Run run = run(dir.resolve(stays.getKey()), stays.getValue(), WRAP);
			assertNull(run.repaired(), stays.getKey() + ": " + run.notes());
		}
	}

	@Test
	void anInjectorThatCantFollowStays(@TempDir Path dir) throws Exception {
		Map<String, String> cases = new HashMap<>();
		cases.put("an ordinal", wrap(", ordinal = 0", "private static void wrap(Options options, int key, Operation<Void> original)"));
		cases.put("a local", wrap("", "private static void wrap(Options options, int key, Operation<Void> original,"
				+ " @com.llamalad7.mixinextras.sugar.Local Button button)"));
		cases.put("an instance handler on a static lambda", wrap("", "private void wrap(Options options, int key, Operation<Void> original)"));
		for (Map.Entry<String, String> stays : cases.entrySet()) {
			Run run = run(dir.resolve(stays.getKey()), CHANGE + BUILDER + PATCHED, stays.getValue());
			assertNull(run.repaired(), stays.getKey() + ": " + run.notes());
		}
	}

	@Test
	void aStaticModifyArgStaysOffALambdaTakingThis(@TempDir Path dir) throws Exception {
		// Mixin holds a @ModifyArg handler to its target's modifier, where it takes a static @WrapOperation or @Redirect one.
		String modify = "@ModifyArg(method = \"" + SELECTOR + "\", at = @At(value = \"INVOKE\", target = \"" + SET_KEY + "\"))"
				+ " private static int modify(int key) { return key; }";
		assertNull(run(dir.resolve("instance"), CHANGE + BUILDER + PATCHED_INSTANCE, modify).repaired());
		assertNotNull(run(dir.resolve("static"), CHANGE + BUILDER + PATCHED, modify).repaired());
	}

	private static String wrap(String at, String signature) {
		return "@WrapOperation(method = \"" + SELECTOR + "\", at = @At(value = \"INVOKE\", target = \"" + SET_KEY + "\"" + at + ")) "
				+ signature + " { original.call(options, key); }";
	}

	/** The repairs of a mod's mixin, what it was found before them and after. */
	private record Run(List<PreflightFinding> before, List<PreflightFinding> notes, byte[] repaired, List<PreflightFinding> after) {
		String selector() {
			assertNotNull(repaired, notes.toString());
			ClassNode node = new ClassNode();
			new ClassReader(repaired).accept(node, 0);
			MethodNode handler = node.methods.stream().filter(m -> !m.name.startsWith("<")).findFirst().orElseThrow();
			Object selectors = Annotations.value(Annotations.all(handler).get(0), "method");
			return (String) ((List<?>) selectors).get(0);
		}
	}

	private static Run run(Path dir, String patched, String handler) throws Exception {
		Map<String, byte[]> vanilla = TestSources.compile(dir.resolve("vanilla"), game(CHANGE + RESET));
		Map<String, byte[]> game = TestSources.compile(dir.resolve("game"), game(patched));
		Map<String, byte[]> mixin = TestSources.compile(dir.resolve("mod"), TestSources.MIXIN_ANNOTATIONS, game(CHANGE + RESET), mod(handler));
		Map<String, byte[]> mod = new HashMap<>(Map.of("com/example/mixin/EntryMixin", mixin.get("com/example/mixin/EntryMixin")));
		MixinConfigFile config = MixinConfigFile.parse("{\"required\":true,\"package\":\"com.example.mixin\",\"mixins\":[\"EntryMixin\"],"
				+ "\"injectors\":{\"defaultRequire\":1}}");
		ClassIndex index = new ClassIndex(game::get);
		Supplier<MixinPreflight> preflight = () -> new MixinPreflight(index, InstalledClasses.NONE, mod::get,
				ClassBytesSource.EMPTY, false, true, vanilla::get);
		List<PreflightFinding> before = preflight.get().check("test.mixins.json", config, Refmap.EMPTY, Set.of());
		List<PreflightFinding> notes = new ArrayList<>();
		byte[] repaired = preflight.get().repairs("test.mixins.json", config, Refmap.EMPTY, Set.of(), notes)
				.get("com/example/mixin/EntryMixin.class");
		if (repaired != null) mod.put("com/example/mixin/EntryMixin", repaired);
		return new Run(before, notes, repaired, preflight.get().check("test.mixins.json", config, Refmap.EMPTY, Set.of()));
	}

	/** A key binding's row, whose constructor adds its buttons' lambdas as {@code body} does. */
	private static Map<String, String> game(String body) {
		return Map.of(
				"net/minecraft/client/Button.java", "package net.minecraft.client; public class Button { }",
				"net/minecraft/client/Press.java", "package net.minecraft.client; public interface Press { void onPress(Button button); }",
				"net/minecraft/client/Name.java", "package net.minecraft.client; public interface Name { String name(String name); }",
				"net/minecraft/client/Options.java", "package net.minecraft.client; public class Options { public void start() { }"
						+ " public void setKey(int key) { } public void setDefault() { } public void save() { } }",
				"net/minecraft/client/Entry.java", "package net.minecraft.client; public class Entry { void add(Press press) { }"
						+ " void build(Name name) { } void touch() { } public Entry(Options options) { " + body + " } }");
	}

	private static Map<String, String> mod(String handler) {
		return Map.of(
				"org/spongepowered/asm/mixin/injection/At.java", "package org.spongepowered.asm.mixin.injection; public @interface At { String value();"
						+ " String target() default \"\"; int ordinal() default -1; }",
				"org/spongepowered/asm/mixin/injection/ModifyArg.java",
				"package org.spongepowered.asm.mixin.injection; public @interface ModifyArg { String[] method(); At at(); }",
				"com/llamalad7/mixinextras/injector/wrapoperation/WrapOperation.java", "package com.llamalad7.mixinextras.injector.wrapoperation;"
						+ " public @interface WrapOperation { String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); }",
				"com/llamalad7/mixinextras/injector/wrapoperation/Operation.java",
				"package com.llamalad7.mixinextras.injector.wrapoperation; public interface Operation<R> { R call(Object... args); }",
				"com/llamalad7/mixinextras/sugar/Local.java", "package com.llamalad7.mixinextras.sugar; public @interface Local { }",
				"com/example/mixin/EntryMixin.java", "package com.example.mixin; import net.minecraft.client.*; import org.spongepowered.asm.mixin.*;"
						+ " import org.spongepowered.asm.mixin.injection.*; import com.llamalad7.mixinextras.injector.wrapoperation.*;"
						+ " @Mixin(Entry.class) public class EntryMixin { " + handler + " }");
	}
}
