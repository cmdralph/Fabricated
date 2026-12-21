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
	private static final String START = "com/example/mixin/Start";
	private static final String STATE = "com/example/State";
	private static final String DUCK = "com/example/Duck";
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
		LOOPED,
		/** The split method draws another sprite before the bubble. */
		EXTRA_BUBBLE,
		/** The split method draws the bubble with no statement of vanilla's beside it. */
		ALONE,
		/** The split method draws the bubble on no condition, after the statement before it. */
		GUARDED_BEFORE,
		/** Vanilla and the split method draw one of two bubbles, in the branches of a condition. */
		BRANCHES,
		/** The same, with the branches the other way round. */
		BRANCHES_SWAPPED,
		/** The split method draws the bubble with another of the method's values. */
		OTHER_LOCAL,
		/** Vanilla calls its method twice. */
		VANILLA_CALLS_TWICE,
		/** Vanilla calls its method in a loop. */
		VANILLA_CALLS_IN_LOOP,
		/** Vanilla draws the bubble twice. */
		VANILLA_DRAWS_TWICE,
		/** Vanilla declares the split method too. */
		VANILLA_HAS_PART,
		/** The split method is public. */
		PUBLIC_PART,
		/** The constructor hands out the split method's lambda twice. */
		LAMBDA_TWICE,
		/** A class nested in the game's runs the method that was split, through a private method of its own. */
		NESTED_RUN,
		/** A class nested in the game's can't be read. */
		NEST_UNREAD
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
			code(mv, (String) null);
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

	@Test
	void aHookReadingStateThatOnlyAHookLeftBehindSetsStays() throws Exception {
		Consumer<MethodVisitor> reads = mv -> staticField(mv, Opcodes.GETSTATIC, "drawing");
		Consumer<MethodVisitor> writes = mv -> staticField(mv, Opcodes.PUTSTATIC, "drawing");
		Consumer<ClassWriter> wrap = cw -> wrap(cw, "sprite", null, reads);
		// Another mixin of the mod sets it at the start of vanilla's method, which nothing runs.
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> start(cw, "status", writes))), wrap));
		// So does a hook of the same mixin in another method nothing runs.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			start(cw, "decorations", writes);
			wrap.accept(cw);
		}));
		// Read through a method of the mod's.
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> start(cw, "status", writes))),
				cw -> wrap(cw, "sprite", null, mv -> call(mv, Opcodes.INVOKESTATIC, STATE, "isDrawing", "()Z"))));
		// A class that can't be read, as one in a jar inside the mod's, may hold its state.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			start(cw, "decorations", mv -> {
				mv.visitInsn(Opcodes.ICONST_1);
				mv.visitFieldInsn(Opcodes.PUTSTATIC, "com/example/Elsewhere", "drawing", "I");
			});
			wrap(cw, "sprite", null, mv -> {
				mv.visitFieldInsn(Opcodes.GETSTATIC, "com/example/Elsewhere", "drawing", "I");
				mv.visitInsn(Opcodes.POP);
			});
		}));
		// The hook left behind only reads it: what the moved one sets would never be undone.
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> start(cw, "status", reads))), cw -> wrap(cw, "sprite", null, writes)));
		// Neither writes it.
		assertEquals(List.of("air" + FRAME), movedWith(Map.of(START, mixin(START, cw -> start(cw, "status", reads))), wrap));
		// Set where the game runs, or another field: nothing the hook needs is left behind.
		assertEquals(List.of("air" + FRAME), movedWith(Map.of(START, mixin(START, cw -> start(cw, "<init>", writes))), wrap));
		assertEquals(List.of("air" + FRAME), movedWith(Map.of(START, mixin(START, cw -> start(cw, "status",
				mv -> staticField(mv, Opcodes.PUTSTATIC, "other")))), wrap));
	}

	@Test
	void stateThroughAnInterfaceOfTheModsIsFollowedIntoItsMixinsOrHoldsTheHookBack() throws Exception {
		Consumer<MethodVisitor> get = mv -> call(mv, Opcodes.INVOKEINTERFACE, DUCK, "get", "()I");
		// The other mixin adds a field its hook sets and its duck method reads.
		byte[] duck = mixin(START, cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "kept", "I", null, null).visitEnd();
			MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "get", "()I", null, null);
			mv.visitCode();
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitFieldInsn(Opcodes.GETFIELD, START, "kept", "I");
			mv.visitInsn(Opcodes.IRETURN);
			mv.visitMaxs(0, 0);
			mv.visitEnd();
			start(cw, "status", hook -> {
				hook.visitVarInsn(Opcodes.ALOAD, 0);
				hook.visitInsn(Opcodes.ICONST_1);
				hook.visitFieldInsn(Opcodes.PUTFIELD, START, "kept", "I");
			});
		});
		assertEquals(List.of(), movedWith(Map.of(START, duck), cw -> wrap(cw, "sprite", null, get)));
		// A call that can't be followed may set what the hook reads, or read what another sets.
		byte[] unknown = mixin(START, cw -> start(cw, "status", get));
		assertEquals(List.of(), movedWith(Map.of(START, unknown), cw -> wrap(cw, "sprite", null, mv -> staticField(mv, Opcodes.GETSTATIC, "drawing"))));
		byte[] writer = mixin(START, cw -> start(cw, "status", mv -> staticField(mv, Opcodes.PUTSTATIC, "other")));
		assertEquals(List.of(), movedWith(Map.of(START, writer), cw -> wrap(cw, "sprite", null, get)));
		// A hook reading no state of the mod's needs none.
		assertEquals(List.of("air" + FRAME), movedWith(Map.of(START, unknown), cw -> wrapBubble(cw, "sprite", null)));
		// Neither the game's values the mixins shadow nor a logger is state the mod keeps.
		Consumer<MethodVisitor> game = mv -> {
			staticField(mv, Opcodes.GETSTATIC, "LOGGER", "Lorg/slf4j/Logger;");
			mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/client/Hud", "SPRITE", "Ljava/lang/Object;");
		};
		assertEquals(List.of("air" + FRAME), movedWith(Map.of(START, mixin(START, cw -> start(cw, "status", game))), cw -> wrap(cw, "sprite", null, game)));
		Consumer<MethodVisitor> client = mv -> staticField(mv, Opcodes.GETSTATIC, "client", "Lnet/minecraft/client/Minecraft;");
		assertEquals(List.of("air" + FRAME), movedWith(Map.of(START, mixin(START, cw -> start(cw, "status", client))), cw -> wrap(cw, "sprite", null, client)));
	}

	@Test
	void aHookTheModAlreadyHasInTheSplitMethodHoldsTheOtherBack() throws Exception {
		// The mod's own hook for the platform, without a group: moving vanilla's one there would apply both at the call.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			wrapBubble(cw, "sprite", null);
			wrap(cw, "spriteNeo", "air" + FRAME, mv -> { });
		}));
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> wrap(cw, "spriteNeo", "air" + FRAME, mv -> { }))),
				cw -> wrapBubble(cw, "sprite", null)));
		// A hook of the split method at another point is another hook.
		assertEquals(List.of("air" + FRAME), moved(Platform.SPLIT, true, cw -> {
			wrapBubble(cw, "sprite", null);
			start(cw, "air", mv -> { });
		}));
	}

	@Test
	void aStatementReachedOtherwiseThanInVanillasCodeKeepsItsHooks() throws Exception {
		assertEquals(List.of(), moved(Platform.GUARDED_BEFORE, true, cw -> wrapBubble(cw, "sprite", null)));
		// Each branch of a condition is known by the condition leading to it: Apoli's two sprites.
		for (int ordinal = 0; ordinal < 2; ordinal++) {
			int nth = ordinal;
			assertEquals(List.of("air" + FRAME), moved(Platform.BRANCHES, true, cw -> ordinal(cw, "sprite", nth)), "ordinal " + nth);
			assertEquals(List.of(), moved(Platform.BRANCHES_SWAPPED, true, cw -> ordinal(cw, "sprite", nth)), "swapped, ordinal " + nth);
		}
	}

	@Test
	void aMethodThatAClassNestedInTheGamesRunsKeepsItsHooks() throws Exception {
		assertEquals(List.of(), moved(Platform.NESTED_RUN, true, cw -> wrapBubble(cw, "sprite", null)));
		assertEquals(List.of(), moved(Platform.NEST_UNREAD, true, cw -> wrapBubble(cw, "sprite", null)));
	}

	@Test
	void theStatementMustBeVanillasAndRunAsOften() throws Exception {
		assertEquals(List.of(), moved(Platform.EXTRA_BUBBLE, true, cw -> ordinal(cw, "sprite", 0)), "the point picks another call there");
		assertEquals(List.of(), moved(Platform.VANILLA_DRAWS_TWICE, true, cw -> ordinal(cw, "sprite", 0)), "twice in vanilla's");
		for (Platform platform : List.of(Platform.ALONE, Platform.OTHER_LOCAL, Platform.VANILLA_CALLS_TWICE, Platform.VANILLA_CALLS_IN_LOOP,
				Platform.VANILLA_HAS_PART, Platform.PUBLIC_PART, Platform.LAMBDA_TWICE)) {
			assertEquals(List.of(), moved(platform, true, cw -> wrapBubble(cw, "sprite", null)), platform.name());
		}
	}

	@Test
	void anAlternativeALocalCaptureOrAHookOfTwoPlacesStays() throws Exception {
		// A @Group's alternative, none of the group applying where it is.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			inject(cw, "sprite", List.of(STATUS), List.of(BLIT), mv -> { }, ann -> { }, true);
			inject(cw, "other", List.of("<init>"), List.of("L" + GRAPHICS + ";gone()V"), mv -> { }, ann -> { }, true);
		}));
		// A capture of locals, which the split method's code may hold otherwise.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> inject(cw, "sprite", List.of(STATUS), List.of(BLIT), mv -> { },
				ann -> ann.visitEnum("locals", "Lorg/spongepowered/asm/mixin/injection/callback/LocalCapture;", "CAPTURE_FAILHARD"), false)));
		// Two selectors, and two points in two of the split methods.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> inject(cw, "sprite", List.of(STATUS, "gone" + FRAME), List.of(BLIT), mv -> { },
				ann -> { }, false)));
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> inject(cw, "sprite", List.of(STATUS), List.of(BLIT, "L" + GRAPHICS + ";food()V"),
				mv -> { }, ann -> { }, false)));
		// A game value the mixin shadows is none of the mod's state.
		assertEquals(List.of("air" + FRAME), moved(Platform.SPLIT, true, cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "height", "I", null, null).visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", false).visitEnd();
			start(cw, "decorations", mv -> {
				mv.visitVarInsn(Opcodes.ALOAD, 0);
				mv.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "height", "I");
				mv.visitInsn(Opcodes.POP);
			});
			wrap(cw, "sprite", null, mv -> {
				mv.visitVarInsn(Opcodes.ALOAD, 0);
				mv.visitInsn(Opcodes.ICONST_1);
				mv.visitFieldInsn(Opcodes.PUTFIELD, MIXIN, "height", "I");
			});
		}));
		// State kept with a hook that is left out where it is, its point gone: it reads what the moved one sets.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "kept", "I", null, null).visitEnd();
			inject(cw, "capture", List.of("<init>"), List.of("L" + GRAPHICS + ";gone()V"), mv -> {
				mv.visitVarInsn(Opcodes.ALOAD, 0);
				mv.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "kept", "I");
				mv.visitInsn(Opcodes.POP);
			}, ann -> { }, false);
			wrap(cw, "sprite", null, mv -> {
				mv.visitVarInsn(Opcodes.ALOAD, 0);
				mv.visitInsn(Opcodes.ICONST_1);
				mv.visitFieldInsn(Opcodes.PUTFIELD, MIXIN, "kept", "I");
			});
		}));
	}

	/** The selectors the repaired mixin's {@code sprite} handler moved to, or none where it stayed. */
	private static List<Object> moved(Platform platform, boolean vanilla, Consumer<ClassWriter> body) throws Exception {
		return moved(platform, vanilla, Map.of(), body);
	}

	/** {@link #moved} on the split platform, with other mixins of the mod. */
	private static List<Object> movedWith(Map<String, byte[]> others, Consumer<ClassWriter> body) throws Exception {
		return moved(Platform.SPLIT, true, others, body);
	}

	private static List<Object> moved(Platform platform, boolean vanilla, Map<String, byte[]> others, Consumer<ClassWriter> body) throws Exception {
		Map<String, byte[]> mod = new HashMap<>(others);
		mod.put(MIXIN, mixin(body));
		mod.put(STATE, state());
		mod.put(DUCK, duck());
		MixinConfigFile config = others.containsKey(START)
				? MixinConfigFile.parse("{\"required\":true,\"package\":\"com.example.mixin\",\"mixins\":[\"Start\",\"Bubbles\"]}") : config();
		Map<String, byte[]> repaired = preflight(mod, platform, vanilla).repairs("test.mixins.json", config, Refmap.EMPTY, Set.of(), new ArrayList<>());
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
		Map<String, byte[]> game = platform == Platform.NESTED_RUN ? Map.of(HUD, hud(false, platform), HUD + "$1", nested()) : Map.of(HUD, hud(false, platform));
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
		if (platform == Platform.NESTED_RUN && !vanilla) cw.visitNestMember(HUD + "$1");
		if (platform == Platform.NEST_UNREAD && !vanilla) cw.visitNestMember(HUD + "$2");
		MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		init.visitCode();
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
		if (!vanilla) {
			for (String lambda : platform == Platform.LAMBDA_TWICE ? List.of("lambda$new$0", "lambda$new$1", "lambda$new$1")
					: List.of("lambda$new$0", "lambda$new$1")) {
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
		if (vanilla && platform == Platform.VANILLA_CALLS_TWICE) {
			calls(cw, "decorations", Opcodes.ACC_PRIVATE, "status", "status");
		} else if (vanilla && platform == Platform.VANILLA_CALLS_IN_LOOP) {
			MethodVisitor mv = method(cw, Opcodes.ACC_PRIVATE, "decorations");
			Label again = new Label();
			mv.visitLabel(again);
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitVarInsn(Opcodes.ALOAD, 1);
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, HUD, "status", FRAME, false);
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitFieldInsn(Opcodes.GETFIELD, HUD, "hurts", "Z");
			mv.visitJumpInsn(Opcodes.IFNE, again);
			done(mv);
		} else {
			calls(cw, "decorations", Opcodes.ACC_PRIVATE, "status");
		}
		if (vanilla && platform == Platform.VANILLA_HAS_PART) done(method(cw, Opcodes.ACC_PRIVATE, "air"));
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
		MethodVisitor air = method(cw, platform == Platform.PUBLIC_PART ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE, "air");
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
		if (split && platform == Platform.EXTRA_BUBBLE) {
			mv.visitVarInsn(Opcodes.ALOAD, 1);
			mv.visitFieldInsn(Opcodes.GETSTATIC, HUD, "OTHER", "Ljava/lang/Object;");
			mv.visitInsn(Opcodes.ICONST_0);
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blit", "(Ljava/lang/Object;I)V", false);
		}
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
		if (platform == Platform.BRANCHES || platform == Platform.BRANCHES_SWAPPED) {
			boolean swapped = split && platform == Platform.BRANCHES_SWAPPED;
			Label other = new Label();
			Label drawn = new Label();
			mv.visitVarInsn(Opcodes.ILOAD, 4);
			mv.visitJumpInsn(Opcodes.IFEQ, other);
			bubble(mv, swapped ? "BURSTING" : "SPRITE", 5);
			mv.visitJumpInsn(Opcodes.GOTO, drawn);
			mv.visitLabel(other);
			bubble(mv, swapped ? "SPRITE" : "BURSTING", 5);
			mv.visitLabel(drawn);
			return end;
		}
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, split && platform == Platform.ALONE ? "other" : "blend", "()V", false);
		boolean guarded = split && platform == Platform.GUARDED_BEFORE;
		if (guarded) mv.visitLabel(end);
		Label again = new Label();
		if (split && platform == Platform.LOOPED) mv.visitLabel(again);
		if (split && platform == Platform.OTHER_LOCAL) {
			mv.visitVarInsn(Opcodes.ALOAD, 2);
			mv.visitFieldInsn(Opcodes.GETSTATIC, HUD, "SPRITE", "Ljava/lang/Object;");
			mv.visitVarInsn(Opcodes.ILOAD, 5);
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blit", "(Ljava/lang/Object;I)V", false);
		} else {
			bubble(mv, split && platform == Platform.OTHER_SPRITE ? "OTHER" : "SPRITE", 5);
		}
		if (split && platform == Platform.LOOPED) {
			mv.visitVarInsn(Opcodes.ILOAD, 5);
			mv.visitJumpInsn(Opcodes.IFNE, again);
		}
		if (!split && platform == Platform.VANILLA_DRAWS_TWICE) {
			mv.visitVarInsn(Opcodes.ALOAD, 1);
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blend", "()V", false);
			bubble(mv, "SPRITE", 5);
		}
		return guarded ? new Label() : end;
	}

	private static void bubble(MethodVisitor mv, String sprite, int y) {
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitFieldInsn(Opcodes.GETSTATIC, HUD, sprite, "Ljava/lang/Object;");
		mv.visitVarInsn(Opcodes.ILOAD, y);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blit", "(Ljava/lang/Object;I)V", false);
	}

	/** An anonymous class of the HUD's, whose public draw() runs the method that was split through a private method. */
	private static byte[] nested() {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V17, 0, HUD + "$1", null, "java/lang/Object", null);
		cw.visitNestHost(HUD);
		String desc = "(L" + HUD + ";L" + GRAPHICS + ";)V";
		MethodVisitor draw = cw.visitMethod(Opcodes.ACC_PUBLIC, "draw", desc, null, null);
		draw.visitCode();
		draw.visitVarInsn(Opcodes.ALOAD, 0);
		draw.visitVarInsn(Opcodes.ALOAD, 1);
		draw.visitVarInsn(Opcodes.ALOAD, 2);
		draw.visitMethodInsn(Opcodes.INVOKEVIRTUAL, HUD + "$1", "go", desc, false);
		done(draw);
		MethodVisitor go = cw.visitMethod(Opcodes.ACC_PRIVATE, "go", desc, null, null);
		go.visitCode();
		go.visitVarInsn(Opcodes.ALOAD, 1);
		go.visitVarInsn(Opcodes.ALOAD, 2);
		go.visitMethodInsn(Opcodes.INVOKEVIRTUAL, HUD, "status", FRAME, false);
		done(go);
		return finish(cw);
	}

	// --- The mod's other classes -----------------------------------------------------------------------------------------

	/** The mod's state: a flag one hook sets and another reads, and a method reading it. */
	private static byte[] state() {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, STATE, null, "java/lang/Object", null);
		for (String field : List.of("drawing", "other")) cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, field, "I", null, null).visitEnd();
		cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "LOGGER", "Lorg/slf4j/Logger;", null, null).visitEnd();
		cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "client", "Lnet/minecraft/client/Minecraft;", null, null).visitEnd();
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "isDrawing", "()Z", null, null);
		mv.visitCode();
		mv.visitFieldInsn(Opcodes.GETSTATIC, STATE, "drawing", "I");
		mv.visitInsn(Opcodes.IRETURN);
		mv.visitMaxs(0, 0);
		mv.visitEnd();
		return finish(cw);
	}

	private static byte[] duck() {
		ClassWriter cw = new ClassWriter(0);
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, DUCK, null, "java/lang/Object", null);
		cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "get", "()I", null, null).visitEnd();
		return finish(cw);
	}

	private static void staticField(MethodVisitor mv, int opcode, String name) {
		staticField(mv, opcode, name, "I");
	}

	private static void staticField(MethodVisitor mv, int opcode, String name, String desc) {
		if (opcode == Opcodes.PUTSTATIC) mv.visitInsn(Opcodes.ICONST_1);
		mv.visitFieldInsn(opcode, STATE, name, desc);
		if (opcode == Opcodes.GETSTATIC) mv.visitInsn(Opcodes.POP);
	}

	private static void call(MethodVisitor mv, int opcode, String owner, String name, String desc) {
		if (opcode != Opcodes.INVOKESTATIC) mv.visitVarInsn(Opcodes.ALOAD, 0);
		mv.visitMethodInsn(opcode, owner, name, desc, opcode == Opcodes.INVOKEINTERFACE);
		mv.visitInsn(Opcodes.POP);
	}

	private static void food(MethodVisitor mv) {
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "food", "()V", false);
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "saturation", "()V", false);
	}

	// --- The mod's mixin -------------------------------------------------------------------------------------------------

	private static byte[] mixin(Consumer<ClassWriter> body) {
		return mixin(MIXIN, body);
	}

	private static byte[] mixin(String name, Consumer<ClassWriter> body) {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object",
				name.equals(START) ? new String[] {DUCK} : null);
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

	/** A wrapper of the bubble in {@code method} (vanilla's, sliced as Apoli's, or the split one), running {@code body}. */
	private static void wrap(ClassWriter cw, String handler, String method, Consumer<MethodVisitor> body) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, handler, WRAP_DESC, null, null);
		AnnotationVisitor ann = mv.visitAnnotation(WRAP_OPERATION, false);
		injector(ann, method == null ? STATUS : method, BLIT);
		ann.visitEnd();
		code(mv, body);
	}

	/** A wrapper of vanilla's {@code nth} bubble. */
	private static void ordinal(ClassWriter cw, String handler, int nth) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, handler, WRAP_DESC, null, null);
		AnnotationVisitor ann = mv.visitAnnotation(WRAP_OPERATION, false);
		AnnotationVisitor methods = ann.visitArray("method");
		methods.visit(null, STATUS);
		methods.visitEnd();
		AnnotationVisitor ats = ann.visitArray("at");
		AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
		at.visit("value", "INVOKE");
		at.visit("target", BLIT);
		at.visit("ordinal", nth);
		at.visitEnd();
		ats.visitEnd();
		ann.visitEnd();
		code(mv, body -> { });
	}

	/** An {@code @Inject} at the start of {@code method}, running {@code body}. */
	private static void start(ClassWriter cw, String method, Consumer<MethodVisitor> body) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "start", "(" + CALLBACK_INFO + ")V", null, null);
		AnnotationVisitor ann = mv.visitAnnotation(INJECT, false);
		injector(ann, method, null);
		ann.visitEnd();
		code(mv, body);
	}

	/** An {@code @Inject} of {@code selectors} at {@code calls} (none: their start), as {@code extra} adds to it. */
	private static void inject(ClassWriter cw, String handler, List<String> selectors, List<String> calls, Consumer<MethodVisitor> body,
			Consumer<AnnotationVisitor> extra, boolean grouped) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, handler, "(" + CALLBACK_INFO + ")V", null, null);
		if (grouped) {
			AnnotationVisitor group = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Group;", false);
			group.visit("name", "alternatives");
			group.visitEnd();
		}
		AnnotationVisitor ann = mv.visitAnnotation(INJECT, false);
		AnnotationVisitor methods = ann.visitArray("method");
		selectors.forEach(selector -> methods.visit(null, selector));
		methods.visitEnd();
		AnnotationVisitor ats = ann.visitArray("at");
		if (calls.isEmpty()) at(ats, null, null);
		calls.forEach(call -> at(ats, null, call));
		ats.visitEnd();
		extra.accept(ann);
		ann.visitEnd();
		code(mv, body);
	}

	private static void code(MethodVisitor mv, Consumer<MethodVisitor> body) {
		mv.visitCode();
		body.accept(mv);
		mv.visitInsn(Opcodes.RETURN);
		mv.visitMaxs(0, 0);
		mv.visitEnd();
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
		code(mv, (String) null);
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
