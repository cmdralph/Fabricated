package io.github.cmdralph.fabricated.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.bytecode.InstalledClasses;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding.Severity;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** {@link SplitMethods}: hooks at a method of vanilla's the platform split into methods it draws one at a time (HUD-9). */
class SplitMethodsTest {
	private static final String HUD = "net/minecraft/client/Hud";
	private static final String GRAPHICS = "net/minecraft/client/Graphics";
	private static final String FRAME = "(L" + GRAPHICS + ";)V";
	private static final String STATUS = "status" + FRAME;
	private static final String MIXIN = "com/example/mixin/Bubbles";
	private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
	private static final String WRAP_OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
	private static final String OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;";
	private static final String MODIFY_VALUE = "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;";
	private static final String CALLBACK_INFO = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
	private static final String BLIT = "L" + GRAPHICS + ";blit(Ljava/lang/Object;I)V";
	private static final String AIR = "L" + HUD + ";air(Ljava/lang/Object;)I";
	private static final String WRAP_DESC = "(L" + GRAPHICS + ";Ljava/lang/Object;I" + OPERATION + ")V";

	/** How the platform's class differs from the one that splits vanilla's method. */
	private enum Platform {
		SPLIT,
		/** Another of the methods draws the bubble too. */
		BUBBLE_TWICE,
		/** The split method is called again, by the constructor's other lambda. */
		DRAWN_TWICE,
		/** A public method still runs the method that was split. */
		STILL_RUN,
		/** The split method draws another sprite. */
		OTHER_SPRITE,
		/** The split method draws the bubble in a loop. */
		LOOPED
	}

	@Test
	void hooksOfAStatementTheSplitMethodHasMoveThere() throws Exception {
		// HUD-9: NeoForge 21.1's renderPlayerHealth only calls its layer methods, and its renderAirLevel draws vanilla's air
		// bubbles with its own y. Apoli's wrapper of the bubble's sprite (sliced from the water check) and Puzzles Lib's
		// modifier of the air supply move there, their handlers as they are.
		Map<String, byte[]> mod = new HashMap<>(Map.of(MIXIN, mixin(cw -> {
			wrapBubble(cw, "sprite", null);
			modifyAir(cw, "supply", false);
		})));
		List<PreflightFinding> notes = new ArrayList<>();
		Map<String, byte[]> repaired = preflight(mod, Platform.SPLIT, true).repairs("test.mixins.json", config(), Refmap.EMPTY, Set.of(), notes);

		assertEquals(Set.of(MIXIN + ".class"), repaired.keySet(), notes.toString());
		for (String handler : List.of("sprite", "supply")) {
			assertEquals(List.of("air" + FRAME), selectors(repaired.get(MIXIN + ".class"), handler), notes.toString());
		}
		assertTrue(notes.stream().anyMatch(n -> n.message().contains("@WrapOperation sprite targets " + STATUS
				+ ", which NeoForge split into methods of its own that it draws one at a time; air" + FRAME) && n.message().endsWith("(HUD-9)")), notes.toString());
		mod.put(MIXIN, repaired.get(MIXIN + ".class"));
		assertTrue(preflight(mod, Platform.SPLIT, true).check("test.mixins.json", config(), Refmap.EMPTY, Set.of()).stream()
				.noneMatch(f -> f.severity() != Severity.INFO), "the hooks fit the split method");
	}

	@Test
	void aHookIntoAnotherMethodSharingNothingDoesNotHoldTheOthersBack() throws Exception {
		assertEquals(List.of("air" + FRAME), moved(Platform.SPLIT, true, cw -> {
			wrapBubble(cw, "sprite", null);
			head(cw, "other", "<init>", null);
		}));
	}

	@Test
	void aHookOfVanillasWholeMethodInAnotherPartHoldsTheOthersBackWhicheverComesFirst() throws Exception {
		// The food's hook moves to the health layer (SPLIT-2, whose lambda only hands its parameter on).
		for (boolean first : new boolean[] {true, false}) {
			assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
				if (first) food(cw, "food");
				wrapBubble(cw, "sprite", null);
				if (!first) food(cw, "food");
			}), "food first: " + first);
		}
	}

	@Test
	void aHookKeepingStateWithOneElsewhereInVanillasWholeMethodStays() throws Exception {
		// GlitchCore's keep state with a hook at vanilla's method's start, which the platform's split method never runs.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "kept", "I", null, null).visitEnd();
			head(cw, "capture", "status", "kept");
			wrapBubble(cw, "sprite", "kept");
		}));
		// So does one without a field of the mixin's: the mod's hooks of vanilla's method apply together or not at all.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			head(cw, "start", "status", null);
			wrapBubble(cw, "sprite", null);
		}));
		// State kept with a hook of a method the game never runs isn't set.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "kept", "I", null, null).visitEnd();
			head(cw, "capture", "decorations", "kept");
			wrapBubble(cw, "sprite", "kept");
		}));
	}

	@Test
	void aHandlerTakingALocalOrReturningFromTheMethodStays() throws Exception {
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> modifyAir(cw, "sprite", true)));
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "sprite", "(" + CALLBACK_INFO + ")V", null, null);
			AnnotationVisitor ann = mv.visitAnnotation(INJECT, false);
			injector(ann, "status", BLIT);
			ann.visit("cancellable", true);
			ann.visitEnd();
			code(mv, null);
		}));
	}

	@Test
	void aMethodThatIsAPartTwiceOrRunsOtherwiseThanOnceAFrameKeepsItsHooks() throws Exception {
		Consumer<ClassWriter> wrap = cw -> wrapBubble(cw, "sprite", null);
		for (Platform platform : List.of(Platform.BUBBLE_TWICE, Platform.DRAWN_TWICE, Platform.STILL_RUN, Platform.OTHER_SPRITE, Platform.LOOPED)) {
			assertEquals(List.of(), moved(platform, true, wrap), platform.name());
		}
		assertEquals(List.of(), moved(Platform.SPLIT, false, wrap), "without vanilla's classes");
	}

	/** The selectors the repaired mixin's {@code sprite} handler moved to, or none where it stayed. */
	private static List<Object> moved(Platform platform, boolean vanilla, Consumer<ClassWriter> body) throws Exception {
		Map<String, byte[]> mod = new HashMap<>(Map.of(MIXIN, mixin(body)));
		Map<String, byte[]> repaired = preflight(mod, platform, vanilla).repairs("test.mixins.json", config(), Refmap.EMPTY, Set.of(), new ArrayList<>());
		byte[] changed = repaired.get(MIXIN + ".class");
		List<Object> selectors = changed == null ? List.of() : selectors(changed, "sprite");
		return selectors.equals(List.of(STATUS)) || selectors.equals(List.of("status")) ? List.of() : selectors;
	}

	private static List<Object> selectors(byte[] mixin, String handler) {
		ClassNode node = new ClassNode();
		new ClassReader(mixin).accept(node, 0);
		MethodNode method = node.methods.stream().filter(m -> m.name.equals(handler)).findFirst().orElseThrow();
		@SuppressWarnings("unchecked")
		List<Object> selectors = (List<Object>) Annotations.value(Annotations.all(method).get(0), "method");
		return selectors;
	}

	private static MixinPreflight preflight(Map<String, byte[]> mod, Platform platform, boolean vanilla) {
		Map<String, byte[]> game = Map.of(HUD, hud(false, platform));
		Map<String, byte[]> original = vanilla ? Map.of(HUD, hud(true, platform)) : Map.of();
		return new MixinPreflight(new ClassIndex(game::get), InstalledClasses.NONE, mod::get, ClassBytesSource.EMPTY, false, true, original::get,
				"NeoForge");
	}

	private static MixinConfigFile config() throws Exception {
		return MixinConfigFile.parse("{\"required\":true,\"package\":\"com.example.mixin\",\"mixins\":[\"Bubbles\"]}");
	}

	// --- The game's class ------------------------------------------------------------------------------------------------

	/**
	 * Vanilla's HUD draws the player's status in one method: the air bubble where the air is short, then the food. The
	 * platform's calls a method for each, which its constructor's lambdas call, and no longer runs the one method.
	 */
	private static byte[] hud(boolean vanilla, Platform platform) {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, HUD, null, "java/lang/Object", null);
		MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		init.visitCode();
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
		if (!vanilla) {
			for (String lambda : List.of("lambda$new$0", "lambda$new$1")) {
				init.visitVarInsn(Opcodes.ALOAD, 0);
				init.visitInvokeDynamicInsn("accept", "(L" + HUD + ";)Ljava/util/function/Consumer;",
						new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory", "()V", false),
						Type.getType("(Ljava/lang/Object;)V"), new Handle(Opcodes.H_INVOKEVIRTUAL, HUD, lambda, FRAME, false), Type.getType(FRAME));
				init.visitInsn(Opcodes.POP);
			}
		}
		init.visitInsn(Opcodes.RETURN);
		init.visitMaxs(0, 0);
		init.visitEnd();
		calls(cw, "decorations", Opcodes.ACC_PRIVATE, "status");
		if (platform == Platform.STILL_RUN && !vanilla) calls(cw, "render", Opcodes.ACC_PUBLIC, "decorations");
		if (vanilla) {
			MethodVisitor status = method(cw, Opcodes.ACC_PRIVATE, "status");
			status.visitLabel(air(status, false, platform));
			food(status);
			done(status);
			return finish(cw);
		}
		calls(cw, "status", Opcodes.ACC_PRIVATE, "health", "air");
		MethodVisitor health = method(cw, Opcodes.ACC_PRIVATE, "health");
		if (platform == Platform.BUBBLE_TWICE) bubble(health, "SPRITE", 1);
		food(health);
		done(health);
		MethodVisitor air = method(cw, Opcodes.ACC_PRIVATE, "air");
		air.visitLabel(air(air, true, platform));
		done(air);
		calls(cw, "lambda$new$0", Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, platform == Platform.DRAWN_TWICE ? "air" : "health");
		// NeoForge's air layer is drawn only while the player can be hurt: more than handing its parameter on.
		MethodVisitor layer = method(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, "lambda$new$1");
		Label hidden = new Label();
		layer.visitVarInsn(Opcodes.ALOAD, 0);
		layer.visitFieldInsn(Opcodes.GETFIELD, HUD, "hurts", "Z");
		layer.visitJumpInsn(Opcodes.IFEQ, hidden);
		layer.visitVarInsn(Opcodes.ALOAD, 0);
		layer.visitVarInsn(Opcodes.ALOAD, 1);
		layer.visitMethodInsn(Opcodes.INVOKEVIRTUAL, HUD, "air", FRAME, false);
		layer.visitLabel(hidden);
		done(layer);
		return finish(cw);
	}

	private static byte[] finish(ClassWriter cw) {
		cw.visitEnd();
		return cw.toByteArray();
	}

	private static MethodVisitor method(ClassWriter cw, int access, String name) {
		MethodVisitor mv = cw.visitMethod(access, name, FRAME, null, null);
		mv.visitCode();
		return mv;
	}

	private static void done(MethodVisitor mv) {
		mv.visitInsn(Opcodes.RETURN);
		mv.visitMaxs(0, 0);
		mv.visitEnd();
	}

	/** A method only calling each of {@code called}, handing on its parameter. */
	private static void calls(ClassWriter cw, String name, int access, String... called) {
		MethodVisitor mv = method(cw, access, name);
		for (String method : called) {
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitVarInsn(Opcodes.ALOAD, 1);
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, HUD, method, FRAME, false);
		}
		done(mv);
	}

	/** The air supply and, where it is short, the bubble at vanilla's or the platform's y; returns the label after it. */
	private static Label air(MethodVisitor mv, boolean split, Platform platform) {
		mv.visitVarInsn(Opcodes.ALOAD, 0);
		mv.visitFieldInsn(Opcodes.GETFIELD, HUD, "player", "Ljava/lang/Object;");
		mv.visitVarInsn(Opcodes.ASTORE, 2);
		mv.visitVarInsn(Opcodes.ALOAD, 2);
		mv.visitMethodInsn(Opcodes.INVOKESTATIC, HUD, "max", "(Ljava/lang/Object;)I", false);
		mv.visitVarInsn(Opcodes.ISTORE, 3);
		mv.visitVarInsn(Opcodes.ALOAD, 2);
		mv.visitMethodInsn(Opcodes.INVOKESTATIC, HUD, "air", "(Ljava/lang/Object;)I", false);
		mv.visitVarInsn(Opcodes.ILOAD, 3);
		mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Math", "min", "(II)I", false);
		mv.visitVarInsn(Opcodes.ISTORE, 4);
		Label end = new Label();
		mv.visitVarInsn(Opcodes.ILOAD, 4);
		mv.visitVarInsn(Opcodes.ILOAD, 3);
		mv.visitJumpInsn(Opcodes.IF_ICMPGE, end);
		mv.visitVarInsn(Opcodes.ALOAD, 0);
		mv.visitFieldInsn(Opcodes.GETFIELD, HUD, split ? "rightHeight" : "base", "I");
		mv.visitVarInsn(Opcodes.ISTORE, 5);
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blend", "()V", false);
		Label again = new Label();
		if (split && platform == Platform.LOOPED) mv.visitLabel(again);
		bubble(mv, split && platform == Platform.OTHER_SPRITE ? "OTHER" : "SPRITE", 5);
		if (split && platform == Platform.LOOPED) {
			mv.visitVarInsn(Opcodes.ILOAD, 5);
			mv.visitJumpInsn(Opcodes.IFNE, again);
		}
		return end;
	}

	private static void bubble(MethodVisitor mv, String sprite, int y) {
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitFieldInsn(Opcodes.GETSTATIC, HUD, sprite, "Ljava/lang/Object;");
		mv.visitVarInsn(Opcodes.ILOAD, y);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blit", "(Ljava/lang/Object;I)V", false);
	}

	private static void food(MethodVisitor mv) {
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "food", "()V", false);
	}

	// --- The mod's mixin -------------------------------------------------------------------------------------------------

	private static byte[] mixin(Consumer<ClassWriter> body) {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, MIXIN, null, "java/lang/Object", null);
		AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
		AnnotationVisitor values = mixin.visitArray("value");
		values.visit(null, Type.getObjectType(HUD));
		values.visitEnd();
		mixin.visitEnd();
		body.accept(cw);
		return finish(cw);
	}

	private static void injector(AnnotationVisitor ann, String method, String target) {
		AnnotationVisitor methods = ann.visitArray("method");
		methods.visit(null, method);
		methods.visitEnd();
		AnnotationVisitor ats = ann.visitArray("at");
		at(ats, null, target);
		ats.visitEnd();
	}

	private static void at(AnnotationVisitor into, String name, String target) {
		AnnotationVisitor at = into.visitAnnotation(name, "Lorg/spongepowered/asm/mixin/injection/At;");
		at.visit("value", target == null ? "HEAD" : "INVOKE");
		if (target != null) at.visit("target", target);
		at.visitEnd();
	}

	/** Apoli's shape: a wrapper of the bubble after the air supply is read, keeping a value in {@code field} or none. */
	private static void wrapBubble(ClassWriter cw, String handler, String field) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, handler, WRAP_DESC, null, null);
		AnnotationVisitor ann = mv.visitAnnotation(WRAP_OPERATION, false);
		injector(ann, STATUS, BLIT);
		AnnotationVisitor slices = ann.visitArray("slice");
		AnnotationVisitor slice = slices.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/Slice;");
		at(slice, "from", AIR);
		slice.visitEnd();
		slices.visitEnd();
		ann.visitEnd();
		code(mv, field);
	}

	/** Puzzles Lib's shape: a modifier of the air supply, taking the method's parameter, or a captured local. */
	private static void modifyAir(ClassWriter cw, String handler, boolean local) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, handler, local ? "(II)I" : "(IL" + GRAPHICS + ";)I", null, null);
		AnnotationVisitor ann = mv.visitAnnotation(MODIFY_VALUE, false);
		injector(ann, "status", AIR);
		ann.visitEnd();
		if (local) mv.visitParameterAnnotation(1, "Lcom/llamalad7/mixinextras/sugar/Local;", false).visitEnd();
		mv.visitCode();
		mv.visitVarInsn(Opcodes.ILOAD, 1);
		mv.visitInsn(Opcodes.IRETURN);
		mv.visitMaxs(0, 0);
		mv.visitEnd();
	}

	private static void food(ClassWriter cw, String handler) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, handler, "(" + CALLBACK_INFO + ")V", null, null);
		AnnotationVisitor ann = mv.visitAnnotation(INJECT, false);
		injector(ann, "status", "L" + GRAPHICS + ";food()V");
		ann.visitEnd();
		code(mv, null);
	}

	private static void head(ClassWriter cw, String handler, String method, String field) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, handler, "(" + CALLBACK_INFO + ")V", null, null);
		AnnotationVisitor ann = mv.visitAnnotation(INJECT, false);
		injector(ann, method, null);
		ann.visitEnd();
		code(mv, field);
	}

	private static void code(MethodVisitor mv, String field) {
		mv.visitCode();
		if (field != null) {
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitInsn(Opcodes.ICONST_1);
			mv.visitFieldInsn(Opcodes.PUTFIELD, MIXIN, field, "I");
		}
		mv.visitInsn(Opcodes.RETURN);
		mv.visitMaxs(0, 0);
		mv.visitEnd();
	}
}
