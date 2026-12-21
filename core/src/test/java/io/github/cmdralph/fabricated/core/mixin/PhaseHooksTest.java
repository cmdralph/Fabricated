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
 * IRIS-3: injectors of one mixin setting different constants through a setter the mod adds to a game class go together
 * where one of them is left out.
 */
class PhaseHooksTest {
	private static final String ENTITIES = "Lnet/minecraft/world/Level;entities()V";
	/** The call the platform replaced: its {@code renderLevel} calls the overload. */
	private static final String REPLACED = "Lnet/minecraft/world/Engine;render(I)V";
	private static final String SIGNATURE = "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V";

	private static final String RESET = head("reset", set("Phase.EVERYTHING"));
	private static final String OPAQUE = "@Inject(method = \"renderLevel\", at = @At(value = \"INVOKE\", target = \"" + ENTITIES + "\"))"
			+ " private void opaque(CallbackInfo ci) { if (engine != null) { " + set("Phase.OPAQUE") + " engine.render(1); } }";
	private static final String TRANSLUCENT = redirect("translucent", set("Phase.TRANSLUCENT") + " instance.render(a);");
	private static final String OTHER = head("other", "engine.render(2);");

	/** Iris's: the reset at the head, the early opaque pass and the redirect of the call the platform replaced. */
	@Test
	void theInjectorsKeepingAPhaseThroughTheModsSetterGoWithTheOneLeftOut(@TempDir Path dir) throws Exception {
		List<PreflightFinding> findings = check(dir, RESET + OPAQUE + TRANSLUCENT + OTHER);
		assertEquals(Set.of("translucent" + redirectDesc(), "reset" + SIGNATURE, "opaque" + SIGNATURE), leftOut(findings), findings.toString());
		assertEquals("The injector of reset" + SIGNATURE + " goes with that of translucent" + redirectDesc() + ", which can't apply: they set"
				+ " com.example.Phased.setPhase, a setter this mod adds to net.minecraft.world.Engine, to constants (EVERYTHING here, TRANSLUCENT there),"
				+ " so what it holds would be left half set (IRIS-3)", message(findings, "reset" + SIGNATURE));
		assertEquals(3, findings.size(), findings.toString());
	}

	@Test
	void nothingGoesWhereNoneOfThemIsLeftOut(@TempDir Path dir) throws Exception {
		// Forge 52, whose repairs point the redirect at the call its code makes.
		String applying = redirect("translucent", set("Phase.TRANSLUCENT") + " instance.render(a);").replace(REPLACED, "Lnet/minecraft/world/Level;entities()V")
				.replace("(Engine instance, int a)", "(Level instance)").replace("instance.render(a);", "instance.entities();");
		assertEquals(List.of(), check(dir, RESET + OPAQUE + applying));
	}

	@Test
	void aSetterOfTheGamesOrALibrarysGroupsNothing(@TempDir Path dir) throws Exception {
		// The same code, the setter's interface the game's, then a library's (not in the mod's jar).
		List<PreflightFinding> game = check(dir.resolve("game"), "net.minecraft.world.Phased", RESET + OPAQUE + TRANSLUCENT, "", "");
		assertEquals(Set.of("translucent" + redirectDesc()), leftOut(game), game.toString());
		List<PreflightFinding> library = check(dir.resolve("library"), "com.library.Phased", RESET + OPAQUE + TRANSLUCENT, "", "");
		assertEquals(Set.of("translucent" + redirectDesc()), leftOut(library), library.toString());
	}

	@Test
	void aMethodThatDoesMoreThanStoreItsArgumentGroupsNothing(@TempDir Path dir) throws Exception {
		// A registration: each call adds something of its own.
		List<PreflightFinding> findings = check(dir, "com.example.Phased", RESET + OPAQUE + TRANSLUCENT, "", "all.add(value);");
		assertEquals(Set.of("translucent" + redirectDesc()), leftOut(findings), findings.toString());
	}

	@Test
	void anUnrelatedSetterStays(@TempDir Path dir) throws Exception {
		String flags = head("on", "((Phased) (Object) engine).setFlag(true);") + head("off", "((Phased) (Object) engine).setFlag(false);");
		List<PreflightFinding> findings = check(dir, flags + TRANSLUCENT);
		assertEquals(Set.of("translucent" + redirectDesc()), leftOut(findings), findings.toString());
	}

	@Test
	void injectorsPassingTheSameConstantBracketingTheirOwnWorkOrPassingAnotherValueStay(@TempDir Path dir) throws Exception {
		String same = head("same", set("Phase.TRANSLUCENT"));
		String bracket = head("bracket", set("Phase.OPAQUE") + " engine.render(2); " + set("Phase.EVERYTHING"));
		String chosen = head("chosen", set("engine != null ? Phase.OPAQUE : Phase.EVERYTHING"));
		String passed = head("passed", "phase(Phase.OPAQUE); phase(Phase.EVERYTHING);") + " private void phase(Phase p) { " + set("p") + " }";
		for (String[] stays : new String[][] {{"same", same}, {"bracket", bracket}, {"chosen", chosen}, {"passed", passed}}) {
			List<PreflightFinding> findings = check(dir.resolve(stays[0]), stays[1] + TRANSLUCENT);
			assertEquals(Set.of("translucent" + redirectDesc()), leftOut(findings), stays[0] + ": " + findings);
		}
	}

	@Test
	void anInjectorIntoAnotherMethodStays(@TempDir Path dir) throws Exception {
		List<PreflightFinding> findings = check(dir, head("tick", set("Phase.EVERYTHING")).replace("renderLevel", "tick") + TRANSLUCENT);
		assertEquals(Set.of("translucent" + redirectDesc()), leftOut(findings), findings.toString());
	}

	@Test
	void aPartnerWhoseOwnFailureWouldDisableTheModStays(@TempDir Path dir) throws Exception {
		// A mixin adding an interface: only an injector using nothing of its own can be left out.
		String engine = "((Phased) (Object) Engine.shared)";
		String hooks = head("reset", engine + ".setPhase(Phase.EVERYTHING);") + head("own", "helper(); " + engine + ".setPhase(Phase.OPAQUE);")
				+ redirect("translucent", engine + ".setPhase(Phase.TRANSLUCENT);") + " private void helper() { }";
		List<PreflightFinding> findings = check(dir, "com.example.Phased", hooks, " implements com.example.Duck", "");
		assertEquals(Set.of("translucent" + redirectDesc(), "reset" + SIGNATURE), leftOut(findings), findings.toString());
		assertEquals(List.of(), findings.stream().filter(f -> f.severity() == Severity.FAIL).toList());
		assertEquals("The injector of own" + SIGNATURE + " stays, though that of translucent" + redirectDesc() + " can't apply and they set"
				+ " com.example.Phased.setPhase, a setter this mod adds to net.minecraft.world.Engine, to constants (OPAQUE here, TRANSLUCENT there),"
				+ " so what it holds would be left half set: leaving it out would disable the mod (IRIS-3)",
				findings.stream().filter(f -> f.severity() == Severity.INFO).map(PreflightFinding::message).collect(Collectors.joining("\n")));
	}

	@Test
	void theInjectorsKeepingStateInAFieldWithAPartnerGoWithItAndOnesThatCannotGoAloneTakeTheMixin(@TempDir Path dir) throws Exception {
		String counting = head("reset", "count++; " + set("Phase.EVERYTHING")) + head("counted", "count++;");
		List<PreflightFinding> findings = check(dir, "private int count; " + counting + TRANSLUCENT);
		assertEquals(Set.of("translucent" + redirectDesc(), "reset" + SIGNATURE, "counted" + SIGNATURE), leftOut(findings), findings.toString());
		// A field other code may use: no injector keeping it can be left out alone.
		List<PreflightFinding> whole = check(dir.resolve("whole"), "public int count; " + counting + TRANSLUCENT);
		assertEquals(1, whole.stream().filter(f -> f.severity() == Severity.LEFT_OUT && f.handler() == null).count(), whole.toString());
	}

	private static String set(String value) {
		return "((Phased) (Object) engine).setPhase(" + value + ");";
	}

	private static String head(String name, String code) {
		return " @Inject(method = \"renderLevel\", at = @At(\"HEAD\")) private void " + name + "(CallbackInfo ci) { " + code + " }";
	}

	private static String redirect(String name, String code) {
		return " @Redirect(method = \"renderLevel\", at = @At(value = \"INVOKE\", target = \"" + REPLACED + "\"))"
				+ " private void " + name + "(Engine instance, int a) { " + code + " }";
	}

	private static String redirectDesc() {
		return "(Lnet/minecraft/world/Engine;I)V";
	}

	private static Set<String> leftOut(List<PreflightFinding> findings) {
		return findings.stream().filter(f -> f.severity() == Severity.LEFT_OUT).map(PreflightFinding::handler).collect(Collectors.toSet());
	}

	private static String message(List<PreflightFinding> findings, String handler) {
		return findings.stream().filter(f -> handler.equals(f.handler())).findFirst().orElseThrow().message();
	}

	private static List<PreflightFinding> check(Path dir, String members) throws Exception {
		return check(dir, "com.example.Phased", members, "", "");
	}

	/**
	 * Checks a mod whose {@code EngineMixin} adds {@code setter}'s interface to the engine and whose {@code LevelMixin},
	 * declared {@code implemented}, has {@code members}; {@code setPhase} stores its argument, or runs {@code setterCode}.
	 */
	private static List<PreflightFinding> check(Path dir, String setter, String members, String implemented, String setterCode) throws Exception {
		String type = setter.substring(setter.lastIndexOf('.') + 1);
		Map<String, String> sources = new HashMap<>();
		sources.put("net/minecraft/world/Engine.java", "package net.minecraft.world; public class Engine { public static Engine shared;"
				+ " public void render(int a) { } public void render(int a, boolean b) { } }");
		sources.put("net/minecraft/world/Level.java", "package net.minecraft.world; public class Level { Engine engine;"
				+ " public void entities() { } void renderLevel() { entities(); engine.render(1, true); } void tick() { } }");
		sources.put(setter.replace('.', '/') + ".java", "package " + setter.substring(0, setter.lastIndexOf('.')) + "; public interface " + type
				+ " { void setPhase(com.example.Phase phase); void setFlag(boolean flag); }");
		sources.put("com/example/Phase.java", "package com.example; public enum Phase { EVERYTHING, OPAQUE, TRANSLUCENT }");
		sources.put("com/example/Duck.java", "package com.example; public interface Duck { }");
		sources.put("org/spongepowered/asm/mixin/injection/At.java", "package org.spongepowered.asm.mixin.injection; public @interface At { String value();"
				+ " String target() default \"\"; }");
		sources.put("org/spongepowered/asm/mixin/injection/Inject.java",
				"package org.spongepowered.asm.mixin.injection; public @interface Inject { String[] method(); At[] at(); }");
		sources.put("org/spongepowered/asm/mixin/injection/Redirect.java",
				"package org.spongepowered.asm.mixin.injection; public @interface Redirect { String[] method(); At at(); }");
		sources.put("org/spongepowered/asm/mixin/injection/callback/CallbackInfo.java",
				"package org.spongepowered.asm.mixin.injection.callback; public class CallbackInfo { }");
		sources.put("com/example/mixin/EngineMixin.java", "package com.example.mixin; import com.example.Phase;"
				+ " @org.spongepowered.asm.mixin.Mixin(net.minecraft.world.Engine.class) public class EngineMixin implements " + setter + " {"
				+ " private Phase phase; private boolean flag; private final java.util.List<Object> all = new java.util.ArrayList<>();"
				+ " public void setPhase(Phase value) { " + (setterCode.isEmpty() ? "this.phase = value;" : setterCode) + " }"
				+ " public void setFlag(boolean value) { this.flag = value; } }");
		sources.put("com/example/mixin/LevelMixin.java", "package com.example.mixin; import com.example.Phase; import " + setter + ";"
				+ " import net.minecraft.world.*; import org.spongepowered.asm.mixin.*; import org.spongepowered.asm.mixin.injection.*;"
				+ " import org.spongepowered.asm.mixin.injection.callback.*; @Mixin(Level.class) public class LevelMixin" + implemented + " {"
				+ " @Shadow Engine engine; " + members + " }");
		Map<String, byte[]> classes = TestSources.compile(dir, TestSources.MIXIN_ANNOTATIONS, sources);
		ClassBytesSource mod = name -> name.startsWith("com/example/") ? classes.get(name) : null;
		MixinConfigFile config = MixinConfigFile.parse("{\"required\":true,\"package\":\"com.example.mixin\",\"mixins\":[\"EngineMixin\",\"LevelMixin\"],"
				+ "\"injectors\":{\"defaultRequire\":1}}");
		return new MixinPreflight(new ClassIndex(classes::get), InstalledClasses.NONE, mod, ClassBytesSource.EMPTY, false, true, ClassBytesSource.EMPTY)
				.check("test.mixins.json", config, Refmap.EMPTY, Set.of());
	}
}
