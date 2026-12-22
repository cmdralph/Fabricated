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

	private static final String CTOR = "Options options, int x, int y";
	private static final String IMPORTS = "package com.example.mixin; import net.minecraft.client.*; import org.spongepowered.asm.mixin.*;"
			+ " import org.spongepowered.asm.mixin.injection.*; import com.llamalad7.mixinextras.injector.*;"
			+ " import com.llamalad7.mixinextras.injector.wrapoperation.*; ";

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

	@Test
	void aLambdaThePatchAddsIsNotTakenForOneThatBecameSomethingElse(@TempDir Path dir) throws Exception {
		// NeoForge's own button keeps vanilla's calls; what became of vanilla's tells that it isn't vanilla's.
		String similar = "add(button -> { options.setKey(-1); options.save(); });";
		Map<String, String> cases = new HashMap<>();
		cases.put("captures one more", "int extra = options.hashCode(); " + CHANGE + BUILDER
				+ "add(button -> { options.setKey(1 + extra); options.save(); });" + similar);
		cases.put("a method reference", CHANGE + BUILDER + "add(this::reset);" + similar);
		for (Map.Entry<String, String> stays : cases.entrySet()) {
			Run run = run(dir.resolve(stays.getKey()), stays.getValue(), WRAP);
			assertNull(run.repaired(), stays.getKey() + ": " + run.notes());
		}
		// A method reference vanilla's creating method makes too, and one of another interface the patch adds.
		Run same = runFrom(dir.resolve("references"), CHANGE + "add(this::reset);" + RESET,
				CHANGE + "add(this::reset);" + BUILDER + "build(String::trim);" + PATCHED, WRAP);
		assertNotNull(same.repaired(), same.notes().toString());
	}

	@Test
	void valuesThatMayHaveChangedPlacesAreNotHandedToAHandlerTakingThem(@TempDir Path dir) throws Exception {
		String vanilla = CHANGE + "add(button -> { options.setKey(x); options.log(y); });";
		String swapped = CHANGE + BUILDER + "add(button -> { options.log(y); options.setKey(x); options.log(y); });";
		String kept = CHANGE + BUILDER + "add(button -> { options.setDefault(); options.setKey(x); options.log(y); });";
		String taking = wrap("", "private static void wrap(Options options, int key, Operation<Void> original, Options o, int a, int b, Button button)");
		assertNull(runFrom(dir.resolve("swapped"), vanilla, swapped, taking).repaired());
		// Each creating method loads them from the same parameters.
		assertNotNull(runFrom(dir.resolve("same order"), vanilla, kept, taking).repaired());
		// A handler taking none of them.
		assertNotNull(runFrom(dir.resolve("none taken"), vanilla, swapped, WRAP).repaired());
		// From local variables, the order can't be told.
		String locals = "int a = options.hashCode(); int b = a + 1; ";
		assertNull(runFrom(dir.resolve("locals"), locals + vanilla.replace("(x)", "(a)").replace("(y)", "(b)"),
				locals + kept.replace("(x)", "(a)").replace("(y)", "(b)"), taking).repaired());
		// Nor where the creating method takes other parameters: the same slots hold other values.
		Run moved = run(dir.resolve("parameters"), "Options options, int x, int y", vanilla, "Options options, int z, int x, int y",
				CHANGE + BUILDER + "add(button -> { options.setDefault(); options.setKey(z); options.log(x); });", taking, null);
		assertNull(moved.repaired(), moved.notes().toString());
		// No two of one type: each can only be in its place.
		String one = "int a = options.hashCode(); " + CHANGE;
		assertNotNull(runFrom(dir.resolve("types"), one + "add(button -> { options.setKey(a); });",
				one + BUILDER + "add(button -> { options.setDefault(); options.setKey(a); });",
				wrap("", "private static void wrap(Options options, int key, Operation<Void> original, Options o, int a, Button button)")).repaired());
	}

	@Test
	void whatEachInjectorTakesFromTheCallIsNotCountedAsTheLambdas(@TempDir Path dir) throws Exception {
		String vanilla = CHANGE + "add(button -> { options.log(options.pick(x)); options.log(y); });";
		String swapped = CHANGE + BUILDER + "add(button -> { options.log(y); options.log(options.pick(x)); options.log(y); });";
		String pick = "Lnet/minecraft/client/Options;pick(I)I";
		String modify = "@ModifyExpressionValue(method = \"" + SELECTOR + "\", at = @At(value = \"INVOKE\", target = \"" + pick + "\"))"
				+ " private static int modify(int picked%s) { return picked; }";
		assertNotNull(runFrom(dir.resolve("value"), vanilla, swapped, modify.formatted("")).repaired());
		assertNull(runFrom(dir.resolve("value taking"), vanilla, swapped, modify.formatted(", Options o")).repaired());
		String redirect = "@Redirect(method = \"" + SELECTOR + "\", at = @At(value = \"INVOKE\", target = \"" + pick + "\"))"
				+ " private static int redirect(Options options, int value%s) { return value; }";
		assertNotNull(runFrom(dir.resolve("redirect"), vanilla, swapped, redirect.formatted("")).repaired());
		assertNull(runFrom(dir.resolve("redirect taking"), vanilla, swapped, redirect.formatted(", Options o")).repaired());
	}

	@Test
	void aWrapperStaysWhereTheModAlreadyHooksThatLambda(@TempDir Path dir) throws Exception {
		// The mod has a hook for each of two builds: moved, both would wrap this build's one call.
		String other = " @WrapOperation(method = \"lambda$new$2\", at = @At(value = \"INVOKE\", target = \"" + SET_KEY + "\"))"
				+ " private static void other(Options options, int key, Operation<Void> original) { original.call(options, key); }";
		Run own = run(dir.resolve("own"), CHANGE + BUILDER + PATCHED, WRAP + other);
		assertNull(own.repaired(), own.notes().toString());
		Run another = runBeside(dir.resolve("another mixin"), CHANGE + BUILDER + PATCHED, WRAP,
				"@Mixin(Entry.class) public class OtherMixin {" + other + " }");
		assertNull(another.repaired(), another.notes().toString());
		// Hooks at another call, at the head, in another class or in a lambda of other parameters leave it free.
		Map<String, String> free = new HashMap<>();
		free.put("another call", other.replace("setKey(I)V", "save()V").replace("Options options, int key, ", "Options options, ")
				.replace("options, key)", "options)"));
		free.put("after the call", " @Inject(method = \"lambda$new$2\", at = @At(value = \"INVOKE_ASSIGN\", target = \"" + SET_KEY + "\"))"
				+ " private static void after() { }");
		free.put("the head", " @Inject(method = \"lambda$new$2\", at = @At(\"HEAD\")) private static void head() { }");
		free.put("other parameters", other.replace("\"lambda$new$2\"", "\"lambda$new$2(I)V\""));
		for (Map.Entry<String, String> stays : free.entrySet()) {
			Run run = run(dir.resolve(stays.getKey()), CHANGE + BUILDER + PATCHED, WRAP + stays.getValue());
			assertNotNull(run.repaired(), stays.getKey() + ": " + run.notes());
		}
		assertNotNull(runBeside(dir.resolve("another class"), CHANGE + BUILDER + PATCHED, WRAP,
				"@Mixin(Options.class) public class OtherMixin {" + other + " }").repaired());
	}

	@Test
	void vanillasLambdaMustBeTheOneOfItsKind(@TempDir Path dir) throws Exception {
		// Two of vanilla's alike, one of them gone: the one left may be either.
		assertNull(runFrom(dir.resolve("two of vanilla's"), CHANGE + RESET + "add(button -> { options.setKey(2); options.save(); });",
				CHANGE + BUILDER + PATCHED, WRAP).repaired());
		// One of another interface with the same parameters is not of its kind.
		Run other = runFrom(dir.resolve("interfaces"), CHANGE + RESET + "release(button -> { options.setKey(2); options.save(); });",
				CHANGE + BUILDER + PATCHED + "release(button -> { options.setDefault(); options.setKey(2); options.save(); });", WRAP);
		assertNotNull(other.repaired(), other.notes().toString());
		assertNull(run(dir.resolve("gone to another interface"), CHANGE + BUILDER + PATCHED.replace("add(", "release("), WRAP).repaired());
		// Nor one with other parameters, though others of vanilla's have them.
		String logged = "add(button -> { options.setKey(x); options.save(); });";
		assertNull(runFrom(dir.resolve("other parameters"), CHANGE + RESET + logged,
				CHANGE + BUILDER + "add(button -> { options.setDefault(); options.setKey(x); options.save(); });", WRAP).repaired());
		// Nor though one of another interface has those parameters too.
		String released = "release(button -> { options.setKey(x); options.save(); });";
		assertNull(runFrom(dir.resolve("another interface's parameters"), CHANGE + RESET + released, CHANGE + BUILDER
				+ "add(button -> { options.setDefault(); options.setKey(x); options.save(); });" + released.replace("options.setKey", "options.setDefault(); options.setKey"),
				WRAP).repaired());
	}

	@Test
	void aLambdaCreatedInALambdaIsNotFollowed(@TempDir Path dir) throws Exception {
		// Which of this build's outer lambdas is vanilla's isn't known, though one here has its name and parameters.
		// javac numbers vanilla's inner lambda 1 and its outer 2; here 1 is another button's and 2 the outer one.
		Run run = runFrom(dir, CHANGE + "add(button -> run(() -> { options.setKey(1); options.save(); }));",
				"add(button -> { run(() -> { options.setDefault(); options.setKey(1); options.save(); }); add(other -> options.start()); });", WRAP);
		assertNull(run.repaired(), run.notes().toString());
	}

	@Test
	void onlyOneSelectorWithoutACancellableCallbackMoves(@TempDir Path dir) throws Exception {
		assertNull(run(dir.resolve("selectors"), CHANGE + BUILDER + PATCHED,
				WRAP.replace("\"" + SELECTOR + "\"", "{\"" + SELECTOR + "\", \"lambda$new$0\"}")).repaired());
		assertNull(run(dir.resolve("cancellable"), CHANGE + BUILDER + PATCHED, wrap("", "private static void wrap(Options options, int key,"
				+ " Operation<Void> original, @com.llamalad7.mixinextras.sugar.Cancellable"
				+ " org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Object> cir)")).repaired());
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
		return run(dir, CTOR, CHANGE + RESET, CTOR, patched, handler, null);
	}

	/** With {@code other}, the source of a second mixin of the mod's. */
	private static Run runBeside(Path dir, String patched, String handler, String other) throws Exception {
		return run(dir, CTOR, CHANGE + RESET, CTOR, patched, handler, other);
	}

	/** Against another vanilla constructor than the usual two buttons. */
	private static Run runFrom(Path dir, String vanillas, String patched, String handler) throws Exception {
		return run(dir, CTOR, vanillas, CTOR, patched, handler, null);
	}

	/** The repairs of a mod's {@code EntryMixin} with {@code handler}, and {@code other}, a second mixin's source. */
	private static Run run(Path dir, String vanillaTakes, String vanillas, String patchedTakes, String patched, String handler, String other)
			throws Exception {
		Map<String, byte[]> vanilla = TestSources.compile(dir.resolve("vanilla"), game(vanillaTakes, vanillas));
		Map<String, byte[]> game = TestSources.compile(dir.resolve("game"), game(patchedTakes, patched));
		Map<String, String> sources = new HashMap<>(mod(handler));
		if (other != null) sources.put("com/example/mixin/OtherMixin.java", IMPORTS + other);
		Map<String, byte[]> mixin = TestSources.compile(dir.resolve("mod"), TestSources.MIXIN_ANNOTATIONS, game(vanillaTakes, vanillas), sources);
		Map<String, byte[]> mod = new HashMap<>(mixin);
		mod.keySet().removeIf(name -> !name.startsWith("com/example/"));
		MixinConfigFile config = MixinConfigFile.parse("{\"required\":true,\"package\":\"com.example.mixin\",\"mixins\":[\"EntryMixin\"],"
				+ "\"injectors\":{\"defaultRequire\":1}}");
		ClassIndex index = new ClassIndex(game::get);
		Supplier<MixinPreflight> preflight = () -> new MixinPreflight(index, InstalledClasses.NONE, mod::get,
				ClassBytesSource.EMPTY, false, true, vanilla::get).ownClasses(mod.keySet());
		List<PreflightFinding> before = preflight.get().check("test.mixins.json", config, Refmap.EMPTY, Set.of());
		List<PreflightFinding> notes = new ArrayList<>();
		byte[] repaired = preflight.get().repairs("test.mixins.json", config, Refmap.EMPTY, Set.of(), notes)
				.get("com/example/mixin/EntryMixin.class");
		if (repaired != null) mod.put("com/example/mixin/EntryMixin", repaired);
		return new Run(before, notes, repaired, preflight.get().check("test.mixins.json", config, Refmap.EMPTY, Set.of()));
	}

	/** A key binding's row, whose constructor takes {@code takes} and adds its buttons' lambdas as {@code body} does. */
	private static Map<String, String> game(String takes, String body) {
		return Map.of(
				"net/minecraft/client/Button.java", "package net.minecraft.client; public class Button { }",
				"net/minecraft/client/Press.java", "package net.minecraft.client; public interface Press { void onPress(Button button); }",
				"net/minecraft/client/Release.java", "package net.minecraft.client; public interface Release { void onRelease(Button button); }",
				"net/minecraft/client/Name.java", "package net.minecraft.client; public interface Name { String name(String name); }",
				"net/minecraft/client/Options.java", "package net.minecraft.client; public class Options { public void start() { }"
						+ " public void setKey(int key) { } public void setDefault() { } public void save() { } public void log(int value) { }"
						+ " public int pick(int value) { return value; } }",
				"net/minecraft/client/Entry.java", "package net.minecraft.client; public class Entry { void add(Press press) { }"
						+ " void release(Release release) { } void build(Name name) { } void touch() { } void run(Runnable run) { } void reset(Button button) { }"
						+ " public Entry(" + takes + ") { " + body + " } }");
	}

	private static Map<String, String> mod(String handler) {
		Map<String, String> sources = new HashMap<>(Map.of(
				"org/spongepowered/asm/mixin/injection/At.java", "package org.spongepowered.asm.mixin.injection; public @interface At { String value();"
						+ " String target() default \"\"; int ordinal() default -1; }",
				"org/spongepowered/asm/mixin/injection/ModifyArg.java",
				"package org.spongepowered.asm.mixin.injection; public @interface ModifyArg { String[] method(); At at(); }",
				"com/llamalad7/mixinextras/injector/wrapoperation/WrapOperation.java", "package com.llamalad7.mixinextras.injector.wrapoperation;"
						+ " public @interface WrapOperation { String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); }",
				"com/llamalad7/mixinextras/injector/wrapoperation/Operation.java",
				"package com.llamalad7.mixinextras.injector.wrapoperation; public interface Operation<R> { R call(Object... args); }",
				"com/llamalad7/mixinextras/sugar/Local.java", "package com.llamalad7.mixinextras.sugar; public @interface Local { }",
				"com/llamalad7/mixinextras/sugar/Cancellable.java", "package com.llamalad7.mixinextras.sugar; public @interface Cancellable { }",
				"org/spongepowered/asm/mixin/injection/Inject.java",
				"package org.spongepowered.asm.mixin.injection; public @interface Inject { String[] method(); At[] at(); }"));
		sources.putAll(Map.of(
				"org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable.java",
				"package org.spongepowered.asm.mixin.injection.callback; public class CallbackInfoReturnable<R> { }",
				"org/spongepowered/asm/mixin/injection/Redirect.java",
				"package org.spongepowered.asm.mixin.injection; public @interface Redirect { String[] method(); At at(); }",
				"com/llamalad7/mixinextras/injector/ModifyExpressionValue.java", "package com.llamalad7.mixinextras.injector;"
						+ " public @interface ModifyExpressionValue { String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); }",
				"com/example/mixin/EntryMixin.java", IMPORTS + "@Mixin(Entry.class) public class EntryMixin { " + handler + " }"));
		return sources;
	}
}
