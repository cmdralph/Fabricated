package io.github.cmdralph.fabricated.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricated.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.bytecode.InstalledClasses;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding.Severity;
import io.github.cmdralph.fabricated.core.testutil.TestSources;

/**
 * IRIS-3: injectors of one mixin setting a phase through a setter the mod adds to a game class go together where the one
 * that set it last is left out.
 */
class PhaseHooksTest {
	private static final String ENTITIES = "Lnet/minecraft/world/Level;entities()V";
	/** The calls the platform replaced: its {@code renderLevel} calls the overloads. */
	private static final String REPLACED = "Lnet/minecraft/world/Engine;render(I)V";
	private static final String REPLACED_AFTER = "Lnet/minecraft/world/Engine;done(I)V";
	private static final String SIGNATURE = "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V";

	private static final String RESET = head("reset", set("Phase.EVERYTHING"));
	/** Iris's early pass: it names a profiler section, asks its own settings and draws, besides setting the phase. */
	private static final String OPAQUE = inject("opaque", "@At(value = \"INVOKE\", target = \"" + ENTITIES + "\")",
			"profiler.popPush(\"opaque\"); if (mixed()) { " + set("Phase.OPAQUE") + " engine.render(1); } else { engine.render(1); }")
			+ " private boolean mixed() { return java.util.Optional.ofNullable(engine).map(e -> e != null).orElse(false); }";
	private static final String TRANSLUCENT = redirect("translucent", set("Phase.TRANSLUCENT") + " instance.render(a);");
	private static final String TRANSLUCENT_ONLY = "translucent(Lnet/minecraft/world/Engine;I)V";

	/** Iris's: the reset at the head, the early opaque pass and the redirect of the call the platform replaced. */
	@Test
	void theInjectorsKeepingAPhaseThroughTheModsSetterGoWithTheOneLeftOut(@TempDir Path dir) throws Exception {
		// The reset sets the phase through a method of the mixin's own.
		String reset = head("reset", "everything();") + " private void everything() { " + set("Phase.EVERYTHING") + " }";
		List<PreflightFinding> findings = new Mod().check(dir, reset + OPAQUE + TRANSLUCENT + head("other", "engine.render(2);"));
		assertEquals(Set.of(TRANSLUCENT_ONLY, "reset" + SIGNATURE, "opaque" + SIGNATURE), leftOut(findings), findings.toString());
		assertEquals("The injector of reset" + SIGNATURE + " goes with that of " + TRANSLUCENT_ONLY + ", which can't apply: that one was the last in"
				+ " renderLevel to set com.example.Phased.setPhase, a setter this mod adds to net.minecraft.world.Engine, so without it what this one"
				+ " sets (EVERYTHING) would stay where TRANSLUCENT followed (IRIS-3)", message(findings, "reset" + SIGNATURE));
		assertEquals(3, findings.size(), findings.toString());
	}

	@Test
	void nothingGoesWhereNoneOfThemIsLeftOut(@TempDir Path dir) throws Exception {
		// Forge 52, whose repairs point the redirect at the call its code makes.
		String applying = " @Redirect(method = \"renderLevel()V\", at = @At(value = \"INVOKE\", target = \"" + ENTITIES + "\"))"
				+ " private void translucent(Level instance) { " + set("Phase.TRANSLUCENT") + " instance.entities(); }";
		assertEquals(List.of(), new Mod().check(dir, RESET + OPAQUE + applying));
	}

	@Test
	void nothingGoesWithoutVanillasCodeToOrderThemIn(@TempDir Path dir) throws Exception {
		Mod mod = new Mod();
		mod.vanillasCode = false;
		assertStay("no vanilla", mod.check(dir, RESET + TRANSLUCENT));
	}

	@Test
	void aPluginMayKeepAnyOfThemFromApplying(@TempDir Path dir) throws Exception {
		Mod mod = new Mod();
		mod.config = ",\"plugin\":\"com.example.Plugin\"";
		assertStay("plugin", mod.check(dir, RESET + TRANSLUCENT));
	}

	@Test
	void aMixinIntoSeveralClassesGroupsNothing(@TempDir Path dir) throws Exception {
		Mod mod = new Mod();
		mod.targets = "{net.minecraft.world.Level.class, net.minecraft.world.Other.class}";
		assertStay("two targets", mod.check(dir, RESET + TRANSLUCENT));
	}

	@Test
	void aSetterOfTheGamesOrALibrarysGroupsNothing(@TempDir Path dir) throws Exception {
		// The same code, the setter's interface the game's, then a library's (not in the mod's jar).
		for (String setter : new String[] {"net.minecraft.world.Phased", "com.library.Phased"}) {
			Mod mod = new Mod();
			mod.setter = setter;
			assertStay(setter, mod.check(dir.resolve(setter), RESET + TRANSLUCENT));
		}
	}

	@Test
	void aMethodThatDoesMoreThanStoreItsArgumentGroupsNothing(@TempDir Path dir) throws Exception {
		// A registration: each call adds something of its own.
		Mod mod = new Mod();
		mod.setterCode = "all.add(value);";
		assertStay("registration", mod.check(dir, RESET + TRANSLUCENT));
	}

	@Test
	void onlyWhatTheLeftOutOneSetLastIsTakenBack(@TempDir Path dir) throws Exception {
		String off = inject("off", "@At(\"RETURN\")", set("Phase.EVERYTHING"));
		Map<String, String> stay = Map.of(
				// A pair closing itself: the one at the returns runs after the one left out.
				"pair", head("on", set("Phase.OPAQUE")) + off + TRANSLUCENT,
				"same", head("same", set("Phase.TRANSLUCENT")) + TRANSLUCENT,
				// Two at one point, of which either may run last.
				"tied", head("one", set("Phase.TRANSLUCENT")) + head("two", set("Phase.OPAQUE")) + TRANSLUCENT,
				// Vanilla ended on EVERYTHING, set after the call the redirect takes, and still does.
				"ends the same", RESET + TRANSLUCENT + redirectAfter("closing", set("Phase.EVERYTHING") + " instance.done(a);"),
				"shifted", inject("shifted", "@At(value = \"INVOKE\", target = \"" + ENTITIES + "\", shift = At.Shift.AFTER)", set("Phase.OPAQUE")) + TRANSLUCENT,
				"sliced", " @Inject(method = \"renderLevel()V\", at = @At(\"HEAD\"), slice = @Slice) private void sliced(CallbackInfo ci) { "
						+ set("Phase.OPAQUE") + " }" + TRANSLUCENT);
		for (Map.Entry<String, String> stays : stay.entrySet()) {
			List<PreflightFinding> findings = new Mod().check(dir.resolve(stays.getKey()), stays.getValue());
			assertEquals(Set.of(), leftOut(findings).stream().filter(h -> !h.startsWith("translucent") && !h.startsWith("closing"))
					.collect(Collectors.toSet()), stays.getKey() + ": " + findings);
		}
		List<PreflightFinding> findings = new Mod().check(dir.resolve("ends elsewhere"),
				RESET + TRANSLUCENT + redirectAfter("closing", set("Phase.OPAQUE") + " instance.done(a);"));
		assertEquals(Set.of(TRANSLUCENT_ONLY, "closing(Lnet/minecraft/world/Engine;I)V", "reset" + SIGNATURE), leftOut(findings), findings.toString());
		// What the last one still applying sets counts, not what one before it did.
		List<PreflightFinding> again = new Mod().check(dir.resolve("again"), RESET + OPAQUE
				+ redirect("translucent", set("Phase.EVERYTHING") + " instance.render(a);"));
		assertEquals(Set.of(TRANSLUCENT_ONLY, "reset" + SIGNATURE, "opaque" + SIGNATURE), leftOut(again), again.toString());
	}

	@Test
	void injectorsIntoAnotherMethodOrOverloadStay(@TempDir Path dir) throws Exception {
		List<PreflightFinding> findings = new Mod().check(dir, RESET + head("tick", set("Phase.OPAQUE")).replace("renderLevel()V", "tick")
				+ head("overload", set("Phase.OPAQUE")).replace("renderLevel()V", "renderLevel(I)V") + TRANSLUCENT);
		assertEquals(Set.of(TRANSLUCENT_ONLY, "reset" + SIGNATURE), leftOut(findings), findings.toString());
		// One whose method can't be told may set it in this one: a name both overloads have, or several names.
		for (String[] unsure : new String[][] {{"name", "\"renderLevel\""}, {"several", "{\"renderLevel()V\", \"tick\"}"}}) {
			assertStay(unsure[0], new Mod().check(dir.resolve(unsure[0]),
					RESET + head("unsure", set("Phase.OPAQUE")).replace("\"renderLevel()V\"", unsure[1]) + TRANSLUCENT));
		}
	}

	@Test
	void eachMustSetOneConstantOnTheSameObject(@TempDir Path dir) throws Exception {
		Map<String, String> stay = new HashMap<>();
		stay.put("another object", RESET + head("other", "((Phased) (Object) Engine.shared).setPhase(Phase.OPAQUE);") + TRANSLUCENT);
		stay.put("chosen", RESET + head("chosen", set("engine != null ? Phase.OPAQUE : Phase.EVERYTHING")) + TRANSLUCENT);
		stay.put("passed", RESET + head("passed", "phase(Phase.OPAQUE); phase(Phase.EVERYTHING);") + " private void phase(Phase p) { " + set("p")
				+ " }" + TRANSLUCENT);
		// Two constants on one object: the injector brackets its own work.
		stay.put("bracket", RESET + head("bracket", set("Phase.OPAQUE") + " engine.render(2); " + set("Phase.EVERYTHING")) + TRANSLUCENT);
		stay.put("chosen object", head("chosen", "((Phased) (Object) (engine != null ? engine : Engine.shared)).setPhase(Phase.OPAQUE);")
				+ redirect("translucent", "((Phased) (Object) Engine.shared).setPhase(Phase.TRANSLUCENT);"));
		stay.put("parameter", RESET + redirect("translucent", "((Phased) (Object) instance).setPhase(Phase.TRANSLUCENT);"));
		// In a static handler the first local is a parameter, not this.
		stay.put("static", head("reset", "((Phased) (Object) this).setPhase(Phase.EVERYTHING);")
				+ redirect("translucent", "((Phased) (Object) instance).setPhase(Phase.TRANSLUCENT);").replace("private void", "private static void"));
		for (Map.Entry<String, String> stays : stay.entrySet()) {
			assertStay(stays.getKey(), new Mod().check(dir.resolve(stays.getKey()), stays.getValue()));
		}
	}

	@Test
	void constantsAreToldApartByTheirValues(@TempDir Path dir) throws Exception {
		String[][] pairs = {{"setLevel", "1L", "10L"}, {"setLevel", "0L", "9L"}, {"setLevel", "1L", "0L"}, {"setSize", "3", "300"}, {"setSize", "1", "100"},
				{"setPhase", "null", "Phase.TRANSLUCENT"}};
		for (String[] pair : pairs) {
			String name = pair[0] + " " + pair[1] + " " + pair[2];
			String hooks = head("reset", call(pair[0], pair[1])) + redirect("translucent", call(pair[0], pair[2]));
			List<PreflightFinding> findings = new Mod().check(dir.resolve(name), hooks);
			assertEquals(Set.of(TRANSLUCENT_ONLY, "reset" + SIGNATURE), leftOut(findings), name + ": " + findings);
			assertStay(name + " equal", new Mod().check(dir.resolve(name + " equal"),
					head("reset", call(pair[0], pair[2])) + redirect("translucent", call(pair[0], pair[2]))));
		}
	}

	@Test
	void whereOneOfThemMustStayAllDo(@TempDir Path dir) throws Exception {
		String opaque = set("Phase.OPAQUE");
		String writes = "it does more than set the value";
		String[][] partners = {
				{"field", "private int count;" + head("own", "count++; " + opaque), writes},
				{"static", "private static int total;" + head("own", "total++; " + opaque), writes},
				{"array", head("own", "array[0] = 1; " + opaque), writes},
				{"own method", "private int count; private void count() { count++; }" + head("own", "count(); " + opaque), writes},
				{"lambda", "private int count;" + head("own", "Object o = java.util.Optional.of(engine).map(e -> { count++; return e; }); " + opaque), writes},
				{"cancel", head("own", "ci.cancel(); " + opaque), writes},
				{"second setter", head("own", opaque + " " + call("setFlag", "true")), writes},
				{"shadow", "@Shadow void stir() { }" + head("own", "stir(); " + opaque), writes},
				{"another call on the engine", head("own", "engine.done(1); " + opaque), writes},
				{"discarded", head("own", "java.util.List.of().size(); " + opaque), writes},
				{"redirect", " @Redirect(method = \"renderLevel()V\", at = @At(value = \"INVOKE\", target = \"" + ENTITIES + "\"))"
						+ " private void own(Level instance) { " + opaque + " }", "it is not an @Inject"},
				{"optional", head("own", opaque).replace("at = @At(\"HEAD\"))", "at = @At(\"HEAD\"), require = 0)"), "the mod doesn't require it"},
				{"shared state", "private int count;" + head("own", "if (count > 0) { " + opaque + " }") + head("counts", "count++;"),
						"it keeps state with other code of this mixin"},
				{"public state", "public int count;" + head("own", "if (count > 0) { " + opaque + " }"), "it keeps state with other code of this mixin"}};
		for (String[] partner : partners) {
			List<PreflightFinding> findings = new Mod().check(dir.resolve(partner[0]), RESET + partner[1] + TRANSLUCENT);
			assertEquals(Set.of(TRANSLUCENT_ONLY), leftOut(findings), partner[0] + ": " + findings);
			assertEquals("The injector of " + TRANSLUCENT_ONLY + ", which can't apply, was the last in renderLevel to set com.example.Phased.setPhase;"
					+ " those setting it before stay, as they did before, since that of own" + (partner[0].equals("redirect")
							? "(Lnet/minecraft/world/Level;)V" : SIGNATURE) + " can't be left out: " + partner[2] + " (IRIS-3)", info(findings), partner[0]);
		}
	}

	@Test
	void anInjectorUsingSomethingOfAMixinThatCannotBeLeftOutKeepsThemAll(@TempDir Path dir) throws Exception {
		// A mixin adding an interface: only an injector using nothing of its own can be left out.
		String engine = "((Phased) (Object) Engine.shared)";
		Mod mod = new Mod();
		mod.implemented = " implements com.example.Duck";
		List<PreflightFinding> findings = mod.check(dir, head("reset", engine + ".setPhase(Phase.EVERYTHING);")
				+ head("own", "helper(); " + engine + ".setPhase(Phase.OPAQUE);") + redirect("translucent", engine + ".setPhase(Phase.TRANSLUCENT);")
				+ " private void helper() { }");
		assertEquals(Set.of(TRANSLUCENT_ONLY), leftOut(findings), findings.toString());
		assertEquals(List.of(), findings.stream().filter(f -> f.severity() == Severity.FAIL).toList());
		assertEquals("The injector of " + TRANSLUCENT_ONLY + ", which can't apply, was the last in renderLevel to set com.example.Phased.setPhase;"
				+ " those setting it before stay, as they did before, since that of own" + SIGNATURE
				+ " can't be left out: leaving it out would disable the mod (IRIS-3)", info(findings));
	}

	@Test
	void anotherMixinOfTheModSettingItKeepsThemAll(@TempDir Path dir) throws Exception {
		String calls = " @org.spongepowered.asm.mixin.Mixin(net.minecraft.world.Other.class) public class OtherMixin {"
				+ " void run(com.example.Phased engine) { engine.setPhase(com.example.Phase.OPAQUE); } }";
		Mod listed = new Mod();
		listed.other = calls;
		assertStay("same config", listed.check(dir.resolve("listed"), RESET + TRANSLUCENT));
		// A mixin of another config of the mod.
		Mod unlisted = new Mod();
		unlisted.other = calls;
		unlisted.listOther = false;
		assertStay("another config", unlisted.check(dir.resolve("unlisted"), RESET + TRANSLUCENT));
		// The mod's other code sets it when it runs, not as this method does.
		Mod code = new Mod();
		code.other = " public class OtherMixin { void run(com.example.Phased engine) { engine.setPhase(com.example.Phase.OPAQUE); } }";
		code.listOther = false;
		List<PreflightFinding> findings = code.check(dir.resolve("code"), RESET + TRANSLUCENT);
		assertEquals(Set.of(TRANSLUCENT_ONLY, "reset" + SIGNATURE), leftOut(findings), findings.toString());
	}

	@Test
	void anUnrelatedSetterStays(@TempDir Path dir) throws Exception {
		assertStay("flags", new Mod().check(dir, head("on", call("setFlag", "true")) + head("off", call("setFlag", "false")) + TRANSLUCENT));
	}

	/** A hook ITEM-2 takes may be the one that set the phase last: the groupings run until they add nothing. */
	@Test
	void theGroupingsRunUntilNoneAddsAnInjector(@TempDir Path dir) throws Exception {
		List<PreflightFinding> findings = new Mod().check(dir, head("sets", set("Phase.OPAQUE"))
				+ inject("clears", "@At(\"RETURN\")", "com.example.Holder.STATE.remove(); " + set("Phase.EVERYTHING"))
				+ redirect("translucent", "com.example.Holder.STATE.set(1);"));
		assertEquals(Set.of(TRANSLUCENT_ONLY, "clears" + SIGNATURE, "sets" + SIGNATURE), leftOut(findings), findings.toString());
	}

	@Test
	void whyOneStaysIsSaidOnce(@TempDir Path dir) throws Exception {
		// The first round takes the counting hook with the redirect, so there is a second.
		List<PreflightFinding> findings = new Mod().check(dir, "private int count;"
				+ head("reset", set("Phase.EVERYTHING")).replace("at = @At(\"HEAD\"))", "at = @At(\"HEAD\"), require = 0)") + head("counted", "count++;")
				+ redirect("translucent", "count++; " + set("Phase.TRANSLUCENT")));
		assertEquals(Set.of(TRANSLUCENT_ONLY, "counted" + SIGNATURE), leftOut(findings), findings.toString());
		assertEquals(findings.stream().distinct().toList(), findings);
	}

	/** The phase hook stays in the first round, for the state it shares with one the second round knows to go: only the last word is kept. */
	@Test
	void whyOneStaysIsNotSaidOfOneThatGoesAfterAll(@TempDir Path dir) throws Exception {
		List<PreflightFinding> findings = new Mod().check(dir, "private int count;"
				+ head("sets", "if (count > 0) { " + set("Phase.OPAQUE") + " }") + head("counts", "count++; com.example.Holder.STATE.remove();")
				+ redirect("translucent", "com.example.Holder.STATE.set(1); " + set("Phase.TRANSLUCENT")));
		assertEquals(Set.of(TRANSLUCENT_ONLY, "sets" + SIGNATURE, "counts" + SIGNATURE), leftOut(findings), findings.toString());
		assertEquals("", info(findings));
	}

	private static String set(String value) {
		return call("setPhase", value);
	}

	private static String call(String setter, String value) {
		return "((Phased) (Object) engine)." + setter + "(" + value + ");";
	}

	private static String inject(String name, String at, String code) {
		return " @Inject(method = \"renderLevel()V\", at = " + at + ") private void " + name + "(CallbackInfo ci) { " + code + " }";
	}

	private static String head(String name, String code) {
		return inject(name, "@At(\"HEAD\")", code);
	}

	private static String redirect(String name, String code) {
		return " @Redirect(method = \"renderLevel()V\", at = @At(value = \"INVOKE\", target = \"" + REPLACED + "\"))"
				+ " private void " + name + "(Engine instance, int a) { " + code + " }";
	}

	private static String redirectAfter(String name, String code) {
		return redirect(name, code).replace(REPLACED, REPLACED_AFTER);
	}

	private static Set<String> leftOut(List<PreflightFinding> findings) {
		return findings.stream().filter(f -> f.severity() == Severity.LEFT_OUT).map(PreflightFinding::handler).collect(Collectors.toSet());
	}

	/** Only the redirect that can't apply is left out. */
	private static void assertStay(String name, List<PreflightFinding> findings) {
		assertEquals(Set.of(TRANSLUCENT_ONLY), leftOut(findings), name + ": " + findings);
	}

	private static String message(List<PreflightFinding> findings, String handler) {
		return findings.stream().filter(f -> handler.equals(f.handler())).findFirst().orElseThrow().message();
	}

	private static String info(List<PreflightFinding> findings) {
		return findings.stream().filter(f -> f.severity() == Severity.INFO).map(PreflightFinding::message).collect(Collectors.joining("\n"));
	}

	/**
	 * A mod whose {@code EngineMixin} adds {@code setter}'s interface to the engine and whose {@code LevelMixin} has the
	 * members checked; {@code setPhase} stores its argument, or runs {@code setterCode}.
	 */
	private static final class Mod {
		String setter = "com.example.Phased";
		String setterCode = "this.phase = value;";
		String implemented = "";
		String targets = "net.minecraft.world.Level.class";
		String config = "";
		String other;
		boolean listOther = true;
		boolean vanillasCode = true;

		List<PreflightFinding> check(Path dir, String members) throws Exception {
			String type = setter.substring(setter.lastIndexOf('.') + 1);
			Map<String, String> sources = new HashMap<>(game("engine.render(1, true); engine.done(1, true);"));
			sources.put(setter.replace('.', '/') + ".java", "package " + setter.substring(0, setter.lastIndexOf('.')) + "; public interface " + type
					+ " { void setPhase(com.example.Phase phase); void setFlag(boolean flag); void setLevel(long level); void setSize(int size); }");
			sources.put("com/example/Phase.java", "package com.example; public enum Phase { EVERYTHING, OPAQUE, TRANSLUCENT }");
			sources.put("com/example/Holder.java", "package com.example; public class Holder {"
					+ " public static final ThreadLocal<Integer> STATE = new ThreadLocal<>(); }");
			sources.put("com/example/Duck.java", "package com.example; public interface Duck { }");
			sources.put("com/example/Plugin.java", "package com.example; public class Plugin { }");
			String injection = "org/spongepowered/asm/mixin/injection/";
			String stubs = "package org.spongepowered.asm.mixin.injection; ";
			sources.put(injection + "At.java", stubs + "public @interface At { String value(); String target() default \"\";"
					+ " Shift shift() default Shift.NONE; enum Shift { NONE, AFTER } }");
			sources.put(injection + "Slice.java", stubs + "public @interface Slice { }");
			sources.put(injection + "Inject.java", stubs + "public @interface Inject { String[] method(); At[] at(); Slice[] slice() default {};"
					+ " int require() default -1; }");
			sources.put(injection + "Redirect.java", stubs + "public @interface Redirect { String[] method(); At at(); }");
			sources.put(injection + "callback/CallbackInfo.java", "package org.spongepowered.asm.mixin.injection.callback;"
					+ " public class CallbackInfo { public void cancel() { } }");
			sources.put("com/example/mixin/EngineMixin.java", "package com.example.mixin; import com.example.Phase;"
					+ " @org.spongepowered.asm.mixin.Mixin(net.minecraft.world.Engine.class) public class EngineMixin implements " + setter + " {"
					+ " private Phase phase; private boolean flag; private long level; private int size;"
					+ " private final java.util.List<Object> all = new java.util.ArrayList<>();"
					+ " public void setPhase(Phase value) { " + setterCode + " } public void setFlag(boolean value) { this.flag = value; }"
					+ " public void setLevel(long value) { this.level = value; } public void setSize(int value) { this.size = value; } }");
			sources.put("com/example/mixin/LevelMixin.java", "package com.example.mixin; import com.example.Phase; import " + setter + ";"
					+ " import net.minecraft.world.*; import net.minecraft.util.profiling.ProfilerFiller; import org.spongepowered.asm.mixin.*;"
					+ " import org.spongepowered.asm.mixin.injection.*; import org.spongepowered.asm.mixin.injection.callback.*; @Mixin(" + targets + ")"
					+ " public class LevelMixin" + implemented + " { @Shadow Engine engine; @Shadow ProfilerFiller profiler; @Shadow int[] array; " + members + " }");
			if (other != null) sources.put("com/example/mixin/OtherMixin.java", "package com.example.mixin; " + other);
			Map<String, byte[]> classes = TestSources.compile(dir.resolve("mod"), TestSources.MIXIN_ANNOTATIONS, sources);
			Map<String, byte[]> vanilla = TestSources.compile(dir.resolve("vanilla"), Map.of(), game("engine.render(1); engine.done(1);"));
			ClassBytesSource mod = name -> name.startsWith("com/example/") ? classes.get(name) : null;
			MixinConfigFile file = MixinConfigFile.parse("{\"required\":true,\"package\":\"com.example.mixin\",\"mixins\":[\"EngineMixin\",\"LevelMixin\""
					+ (other != null && listOther ? ",\"OtherMixin\"" : "") + "],\"injectors\":{\"defaultRequire\":1}" + config + "}");
			return new MixinPreflight(new ClassIndex(classes::get), InstalledClasses.NONE, mod, ClassBytesSource.EMPTY, false, true,
					vanillasCode ? vanilla::get : ClassBytesSource.EMPTY)
					.ownClasses(classes.keySet().stream().filter(n -> n.startsWith("com/example/")).toList())
					.check("test.mixins.json", file, Refmap.EMPTY, Set.of());
		}

		/** The game's classes, whose {@code renderLevel} ends with {@code calls}. */
		private static Map<String, String> game(String calls) {
			return Map.of(
					"net/minecraft/world/Engine.java", "package net.minecraft.world; public class Engine { public static Engine shared;"
							+ " public void render(int a) { } public void render(int a, boolean b) { }"
							+ " public void done(int a) { } public void done(int a, boolean b) { } }",
					"net/minecraft/util/profiling/ProfilerFiller.java", "package net.minecraft.util.profiling;"
							+ " public interface ProfilerFiller { void popPush(String name); }",
					"net/minecraft/world/Other.java", "package net.minecraft.world; public class Other { Engine engine; int[] array;"
							+ " net.minecraft.util.profiling.ProfilerFiller profiler; void renderLevel() { } }",
					"net/minecraft/world/Level.java", "package net.minecraft.world; public class Level { Engine engine; int[] array;"
							+ " net.minecraft.util.profiling.ProfilerFiller profiler; public void entities() { }"
							+ " void renderLevel() { entities(); " + calls + " } void renderLevel(int i) { } void tick() { } void stir() { } }");
		}
	}
}
