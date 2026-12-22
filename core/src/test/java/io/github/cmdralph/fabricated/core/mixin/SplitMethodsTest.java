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

/** {@link SplitMethods}: hooks of vanilla's {@code Gui.renderPlayerHealth}, which NeoForge 21.1 split into its layers' methods (HUD-9). */
class SplitMethodsTest {
	private static final String HUD = "net/minecraft/client/gui/Gui";
	private static final String GRAPHICS = "net/minecraft/client/gui/GuiGraphics";
	private static final String FRAME = "(L" + GRAPHICS + ";)V";
	/** The parameters of the methods drawing what belongs to a frame's time. */
	private static final String TICKED = "(L" + GRAPHICS + ";Lnet/minecraft/client/DeltaTracker;)V";
	private static final String AIR_LEVEL = "renderAirLevel" + FRAME;
	private static final String STATUS = "renderPlayerHealth" + FRAME;
	private static final String MIXIN = "com/example/mixin/Bubbles";
	private static final String START = "com/example/mixin/Start";
	private static final String STATE = "com/example/State";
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
		/** The method that was split draws something itself. */
		WHOLE_DRAWS,
		/** It calls one part less, which the class doesn't declare. */
		PART_MISSING,
		/** The class has no renderHotbarAndDecorations, as NeoForge 21.11's. */
		NO_DECORATIONS,
		/** Another of the methods draws the bubble too. */
		BUBBLE_TWICE,
		/** The split method draws another sprite. */
		OTHER_SPRITE,
		/** The split method draws another sprite before the bubble. */
		EXTRA_BUBBLE,
		/** The split method draws the bubble with no statement of vanilla's beside it. */
		ALONE,
		/** Vanilla and the split method draw one of two bubbles, in the branches of a condition. */
		BRANCHES,
		/** The same, with the branches the other way round. */
		BRANCHES_SWAPPED,
		/** The same, on two conditions, the first of them another. */
		BRANCHES_COMPOUND,
		/** Vanilla and the split method draw the second bubble past a return, on another condition. */
		PAST_RETURN,
		/** Vanilla and the split method draw the bubble after a loop, with nothing else of vanilla's beside it. */
		AFTER_LOOP,
		/** The split method draws the bubble with another of the method's values. */
		OTHER_LOCAL,
		/** Vanilla draws the bubble twice. */
		VANILLA_DRAWS_TWICE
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
			assertEquals(List.of(AIR_LEVEL), selectors(repaired.get(MIXIN + ".class"), handler), notes.toString());
		}
		assertTrue(notes.stream().anyMatch(n -> n.message().contains("@WrapOperation sprite targets " + STATUS
				+ ", which NeoForge split into methods of its own that it draws one at a time; " + AIR_LEVEL) && n.message().endsWith("(HUD-9)")), notes.toString());
		mod.put(MIXIN, repaired.get(MIXIN + ".class"));
		assertTrue(preflight(mod, Platform.SPLIT, true).check("test.mixins.json", config(), Refmap.EMPTY, Set.of()).stream()
				.noneMatch(f -> f.severity() != Severity.INFO), "the hooks fit the split method");
	}

	@Test
	void aHookIntoAnotherMethodSharingNothingDoesNotHoldTheOthersBack() throws Exception {
		assertEquals(List.of(AIR_LEVEL), moved(Platform.SPLIT, true, cw -> {
			wrapBubble(cw, "sprite", null);
			head(cw, "other", "<init>", null);
		}));
	}

	@Test
	void aHookOfVanillasWholeMethodInAnotherPartHoldsTheOthersBackWhicheverComesFirst() throws Exception {
		// The food's hook moves to the food layer (SPLIT-2, whose lambda only hands its parameter on).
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
			head(cw, "capture", "renderPlayerHealth", "kept");
			wrapBubble(cw, "sprite", "kept");
		}));
		// So does one without a field of the mixin's: the mod's hooks of vanilla's method apply together or not at all.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			head(cw, "start", "renderPlayerHealth", null);
			wrapBubble(cw, "sprite", null);
		}));
		// State kept with a hook of a method the game never runs isn't set.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "kept", "I", null, null).visitEnd();
			head(cw, "capture", "renderHotbarAndDecorations", "kept");
			wrapBubble(cw, "sprite", "kept");
		}));
	}

	@Test
	void aHandlerTakingALocalOrReturningFromTheMethodStays() throws Exception {
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> modifyAir(cw, "sprite", true)));
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "sprite", "(" + CALLBACK_INFO + ")V", null, null);
			AnnotationVisitor ann = mv.visitAnnotation(INJECT, false);
			injector(ann, "renderPlayerHealth", BLIT);
			ann.visit("cancellable", true);
			ann.visitEnd();
			code(mv, (String) null);
		}));
	}

	@Test
	void anotherShapeOfTheClassKeepsItsHooks() throws Exception {
		Consumer<ClassWriter> wrap = cw -> wrapBubble(cw, "sprite", null);
		for (Platform platform : List.of(Platform.WHOLE_DRAWS, Platform.PART_MISSING, Platform.NO_DECORATIONS)) {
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
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> start(cw, "renderPlayerHealth", writes))), wrap));
		// So does a hook of the same mixin in another method nothing runs.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			start(cw, "renderHotbarAndDecorations", writes);
			wrap.accept(cw);
		}));
		// Set or read by a method of the mixin's that the hook calls.
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> {
			code(cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "begin", "()V", null, null), writes);
			start(cw, "renderPlayerHealth", mv -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, START, "begin", "()V", false));
		})), wrap));
		// The hook left behind only reads it: what the moved one sets would never be undone.
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> start(cw, "renderPlayerHealth", reads))), cw -> wrap(cw, "sprite", null, writes)));
		// Neither writes it.
		assertEquals(List.of(AIR_LEVEL), movedWith(Map.of(START, mixin(START, cw -> start(cw, "renderPlayerHealth", reads))), wrap));
		// Set where the game runs, or another field: nothing the hook needs is left behind.
		assertEquals(List.of(AIR_LEVEL), movedWith(Map.of(START, mixin(START, cw -> start(cw, "<init>", writes))), wrap));
		assertEquals(List.of(AIR_LEVEL), movedWith(Map.of(START, mixin(START, cw -> start(cw, "renderPlayerHealth",
				mv -> staticField(mv, Opcodes.PUTSTATIC, "other")))), wrap));
	}

	@Test
	void aHookReadingStateSetInAnObjectOrALambdaStays() throws Exception {
		// The mixin's own array, filled at the start of a method nothing runs: neither hook sets the field itself.
		Consumer<MethodVisitor> array = mv -> {
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "rows", "[I");
			mv.visitInsn(Opcodes.ICONST_0);
		};
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "rows", "[I", null, null).visitEnd();
			start(cw, "renderHotbarAndDecorations", mv -> {
				array.accept(mv);
				mv.visitInsn(Opcodes.ICONST_1);
				mv.visitInsn(Opcodes.IASTORE);
			});
			wrap(cw, "sprite", null, mv -> {
				array.accept(mv);
				mv.visitInsn(Opcodes.IALOAD);
				mv.visitInsn(Opcodes.POP);
			});
		}));
		// A ThreadLocal of the mod's, set in the same mixin or another.
		Consumer<MethodVisitor> sets = mv -> {
			held(mv, STATE, "Ljava/lang/ThreadLocal;");
			mv.visitInsn(Opcodes.ACONST_NULL);
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ThreadLocal", "set", "(Ljava/lang/Object;)V", false);
		};
		Consumer<MethodVisitor> gets = mv -> {
			held(mv, STATE, "Ljava/lang/ThreadLocal;");
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ThreadLocal", "get", "()Ljava/lang/Object;", false);
			mv.visitInsn(Opcodes.POP);
		};
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			start(cw, "renderHotbarAndDecorations", sets);
			wrap(cw, "sprite", null, gets);
		}));
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> start(cw, "renderPlayerHealth", sets))), cw -> wrap(cw, "sprite", null, gets)));
		// A field set in the handler's lambda, or read in a lambda of a method the handler calls.
		Consumer<MethodVisitor> reads = mv -> staticField(mv, Opcodes.GETSTATIC, "drawing");
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			lambda(cw, "lambda$start$0", mv -> staticField(mv, Opcodes.PUTSTATIC, "drawing"));
			start(cw, "renderHotbarAndDecorations", mv -> runs(mv, "lambda$start$0"));
			wrap(cw, "sprite", null, reads);
		}));
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			lambda(cw, "lambda$draw$0", reads);
			lambda(cw, "draw", mv -> runs(mv, "lambda$draw$0"));
			start(cw, "renderHotbarAndDecorations", mv -> staticField(mv, Opcodes.PUTSTATIC, "drawing"));
			wrap(cw, "sprite", null, mv -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, MIXIN, "draw", "()V", false));
		}));
		// A string can't change, and a field of the JDK's is none of the mod's state.
		for (String[] field : new String[][] {{STATE, "Ljava/lang/String;"}, {"java/util/Locale", "Ljava/util/Locale;"}}) {
			Consumer<MethodVisitor> uses = mv -> {
				held(mv, field[0], field[1]);
				mv.visitInsn(Opcodes.POP);
			};
			assertEquals(List.of(AIR_LEVEL), moved(Platform.SPLIT, true, cw -> {
				start(cw, "renderHotbarAndDecorations", uses);
				wrap(cw, "sprite", null, uses);
			}), field[1]);
		}
	}

	@Test
	void aHookReadingStateThatAHookThatCannotApplySetsStays() throws Exception {
		Consumer<ClassWriter> reads = cw -> wrap(cw, "sprite", null, mv -> staticField(mv, Opcodes.GETSTATIC, "drawing"));
		for (String call : List.of("gone", "food")) {
			assertEquals(call.equals("gone") ? List.of() : List.of(AIR_LEVEL), movedWith(Map.of(START, mixin(START, cw -> inject(cw, "layers",
					List.of("renderFoodLevel"), List.of("L" + GRAPHICS + ";" + call + "()V"), mv -> staticField(mv, Opcodes.PUTSTATIC, "drawing"),
					ann -> { }, false))), reads), call);
		}
	}

	@Test
	void aHookSharingStateWithOneThatStaysForAnotherStaysToo() throws Exception {
		// The other mixin's wrapper would move, but for what the hook at the start sets; this one needs what it sets.
		byte[] other = mixin(START, cw -> {
			wrap(cw, "wrapper", null, mv -> staticField(mv, Opcodes.PUTSTATIC, "drawing"));
			start(cw, "renderHotbarAndDecorations", mv -> { });
		});
		Consumer<ClassWriter> reads = cw -> wrap(cw, "sprite", null, mv -> staticField(mv, Opcodes.GETSTATIC, "drawing"));
		assertEquals(List.of(AIR_LEVEL), movedWith(Map.of(START, other), reads));
		byte[] stays = mixin(START, cw -> {
			wrap(cw, "wrapper", null, mv -> {
				staticField(mv, Opcodes.PUTSTATIC, "drawing");
				staticField(mv, Opcodes.GETSTATIC, "other");
			});
			start(cw, "renderHotbarAndDecorations", mv -> staticField(mv, Opcodes.PUTSTATIC, "other"));
		});
		assertEquals(List.of(), movedWith(Map.of(START, stays), reads));
	}

	@Test
	void aHookTheModAlreadyHasInTheSplitMethodHoldsTheOtherBack() throws Exception {
		// The mod's own hook for the platform, without a group: moving vanilla's one there would apply both at the call.
		assertEquals(List.of(), moved(Platform.SPLIT, true, cw -> {
			wrapBubble(cw, "sprite", null);
			wrap(cw, "spriteNeo", AIR_LEVEL, mv -> { });
		}));
		// However it names the call: vanilla's hook is sliced or has an ordinal, the platform's neither.
		assertEquals(List.of(), moved(Platform.BRANCHES, true, cw -> {
			ordinal(cw, "sprite", 0);
			wrap(cw, "spriteNeo", AIR_LEVEL, mv -> { });
		}));
		// In another mixin of the mod too.
		assertEquals(List.of(), movedWith(Map.of(START, mixin(START, cw -> wrap(cw, "spriteNeo", AIR_LEVEL, mv -> { }))),
				cw -> wrapBubble(cw, "sprite", null)));
		// The other of the two bubbles is another call.
		assertEquals(List.of(AIR_LEVEL), moved(Platform.BRANCHES, true, cw -> {
			ordinal(cw, "sprite", 0);
			ordinal(cw, "spriteNeo", AIR_LEVEL, 1);
		}));
		// A hook of the split method at another point is another hook.
		assertEquals(List.of(AIR_LEVEL), moved(Platform.SPLIT, true, cw -> {
			wrapBubble(cw, "sprite", null);
			start(cw, "renderAirLevel", mv -> { });
		}));
	}

	@Test
	void aStatementReachedOtherwiseThanInVanillasCodeKeepsItsHooks() throws Exception {
		// Each branch of a condition is known by the condition leading to it: Apoli's two sprites.
		for (int ordinal = 0; ordinal < 2; ordinal++) {
			int nth = ordinal;
			assertEquals(List.of(AIR_LEVEL), moved(Platform.BRANCHES, true, cw -> ordinal(cw, "sprite", nth)), "ordinal " + nth);
			assertEquals(List.of(), moved(Platform.BRANCHES_SWAPPED, true, cw -> ordinal(cw, "sprite", nth)), "swapped, ordinal " + nth);
		}
		// Past a goto or a return the conditions leading to it all count.
		for (Platform platform : List.of(Platform.BRANCHES_COMPOUND, Platform.PAST_RETURN)) {
			assertEquals(List.of(), moved(platform, true, cw -> ordinal(cw, "sprite", 1)), platform.name());
		}
		// What follows a loop is known by the loop's condition: vanilla's disableBlend call.
		assertEquals(List.of(AIR_LEVEL), moved(Platform.AFTER_LOOP, true, cw -> wrapBubble(cw, "sprite", null)));
	}

	@Test
	void theStatementMustBeVanillas() throws Exception {
		assertEquals(List.of(), moved(Platform.EXTRA_BUBBLE, true, cw -> ordinal(cw, "sprite", 0)), "the point picks another call there");
		assertEquals(List.of(), moved(Platform.VANILLA_DRAWS_TWICE, true, cw -> ordinal(cw, "sprite", 0)), "twice in vanilla's");
		for (Platform platform : List.of(Platform.ALONE, Platform.BUBBLE_TWICE, Platform.OTHER_SPRITE, Platform.OTHER_LOCAL)) {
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
		assertEquals(List.of(AIR_LEVEL), moved(Platform.SPLIT, true, cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "height", "I", null, null).visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", false).visitEnd();
			start(cw, "renderHotbarAndDecorations", mv -> {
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
		MixinConfigFile config = others.containsKey(START)
				? MixinConfigFile.parse("{\"required\":true,\"package\":\"com.example.mixin\",\"mixins\":[\"Start\",\"Bubbles\"]}") : config();
		Map<String, byte[]> repaired = preflight(mod, platform, vanilla).repairs("test.mixins.json", config, Refmap.EMPTY, Set.of(), new ArrayList<>());
		byte[] changed = repaired.get(MIXIN + ".class");
		List<Object> selectors = changed == null ? List.of() : selectors(changed, "sprite");
		return selectors.equals(List.of(STATUS)) || selectors.equals(List.of("renderPlayerHealth")) ? List.of() : selectors;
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
	 * A stand-in for the game's Gui. Vanilla's draws the player's status in one method: the air bubble where the air is
	 * short, then the food. The platform's calls a method for each, which its constructor's lambdas call, and no longer runs
	 * the one method.
	 */
	private static byte[] hud(boolean vanilla, Platform platform) {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, HUD, null, "java/lang/Object", null);
		MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		init.visitCode();
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
		List<String> parts = platform == Platform.PART_MISSING ? List.of("renderHealthLevel", "renderFoodLevel", "renderAirLevel")
				: List.of("renderHealthLevel", "renderArmorLevel", "renderFoodLevel", "renderAirLevel");
		for (int i = 0; !vanilla && i < parts.size(); i++) {
			init.visitVarInsn(Opcodes.ALOAD, 0);
			init.visitInvokeDynamicInsn("accept", "(L" + HUD + ";)Ljava/util/function/Consumer;",
					new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory", "()V", false),
					Type.getType("(Ljava/lang/Object;)V"), new Handle(Opcodes.H_INVOKEVIRTUAL, HUD, "lambda$new$" + i, FRAME, false), Type.getType(FRAME));
			init.visitInsn(Opcodes.POP);
		}
		done(init);
		if (vanilla || platform != Platform.NO_DECORATIONS) {
			ticked(cw, "renderHotbarAndDecorations", "maybeRenderPlayerHealth", TICKED);
			ticked(cw, "maybeRenderPlayerHealth", "renderPlayerHealth", FRAME);
		}
		done(method(cw, Opcodes.ACC_PRIVATE, "renderSelectedItemName"));
		MethodVisitor rows = cw.visitMethod(Opcodes.ACC_PRIVATE, "getVisibleVehicleHeartRows", "(I)I", null, null);
		rows.visitCode();
		rows.visitVarInsn(Opcodes.ILOAD, 1);
		rows.visitInsn(Opcodes.IRETURN);
		rows.visitMaxs(0, 0);
		rows.visitEnd();
		if (vanilla) {
			MethodVisitor status = method(cw, Opcodes.ACC_PRIVATE, "renderPlayerHealth");
			status.visitLabel(air(status, false, platform));
			food(status);
			done(status);
			return finish(cw);
		}
		MethodVisitor whole = method(cw, Opcodes.ACC_PRIVATE, "renderPlayerHealth");
		parts.forEach(part -> call(whole, part, FRAME, 1));
		if (platform == Platform.WHOLE_DRAWS) {
			whole.visitVarInsn(Opcodes.ALOAD, 1);
			whole.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "drawn", "()V", false);
		}
		done(whole);
		for (int i = 0; i < parts.size(); i++) {
			MethodVisitor part = method(cw, Opcodes.ACC_PRIVATE, parts.get(i));
			switch (parts.get(i)) {
				case "renderHealthLevel" -> {
					if (platform == Platform.BUBBLE_TWICE) bubble(part, "SPRITE", 1);
				}
				case "renderFoodLevel" -> food(part);
				case "renderAirLevel" -> part.visitLabel(air(part, true, platform));
				default -> { }
			}
			done(part);
			MethodVisitor layer = method(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, "lambda$new$" + i);
			Label hidden = new Label();
			// NeoForge's air layer is drawn only while the player can be hurt: more than handing its parameter on.
			if (parts.get(i).equals("renderAirLevel")) {
				layer.visitVarInsn(Opcodes.ALOAD, 0);
				layer.visitFieldInsn(Opcodes.GETFIELD, HUD, "hurts", "Z");
				layer.visitJumpInsn(Opcodes.IFEQ, hidden);
			}
			call(layer, parts.get(i), FRAME, 1);
			layer.visitLabel(hidden);
			done(layer);
		}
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

	/** A method of the HUD's taking the frame's time too that only calls {@code called}, handing on its parameters. */
	private static void ticked(ClassWriter cw, String name, String called, String desc) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, name, TICKED, null, null);
		mv.visitCode();
		call(mv, called, desc, Type.getArgumentTypes(desc).length);
		done(mv);
	}

	/** A call of a method of the HUD's with the first {@code parameters} of the caller's. */
	private static void call(MethodVisitor mv, String name, String desc, int parameters) {
		for (int slot = 0; slot <= parameters; slot++) mv.visitVarInsn(Opcodes.ALOAD, slot);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, HUD, name, desc, false);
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
		if (platform == Platform.PAST_RETURN) {
			Label none = new Label();
			Label drawn = new Label();
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitFieldInsn(Opcodes.GETFIELD, HUD, split ? "shown" : "hurts", "Z");
			mv.visitJumpInsn(Opcodes.IFEQ, none);
			bubble(mv, "SPRITE", 5);
			mv.visitJumpInsn(Opcodes.GOTO, drawn);
			mv.visitLabel(none);
			mv.visitInsn(Opcodes.RETURN);
			mv.visitLabel(drawn);
			bubble(mv, "BURSTING", 5);
			return end;
		}
		if (platform.name().startsWith("BRANCHES")) {
			boolean swapped = split && platform == Platform.BRANCHES_SWAPPED;
			Label other = new Label();
			Label drawn = new Label();
			Label first = new Label();
			if (platform == Platform.BRANCHES_COMPOUND) {
				mv.visitVarInsn(Opcodes.ALOAD, 0);
				mv.visitFieldInsn(Opcodes.GETFIELD, HUD, split ? "shown" : "hurts", "Z");
				mv.visitJumpInsn(Opcodes.IFNE, first);
			}
			mv.visitVarInsn(Opcodes.ILOAD, 4);
			mv.visitJumpInsn(Opcodes.IFEQ, other);
			mv.visitLabel(first);
			bubble(mv, swapped ? "BURSTING" : "SPRITE", 5);
			mv.visitJumpInsn(Opcodes.GOTO, drawn);
			mv.visitLabel(other);
			bubble(mv, swapped ? "SPRITE" : "BURSTING", 5);
			mv.visitLabel(drawn);
			return end;
		}
		if (platform == Platform.AFTER_LOOP) {
			Label next = new Label();
			Label out = new Label();
			mv.visitInsn(Opcodes.ICONST_0);
			mv.visitVarInsn(Opcodes.ISTORE, 6);
			mv.visitLabel(next);
			mv.visitVarInsn(Opcodes.ILOAD, 6);
			mv.visitVarInsn(Opcodes.ILOAD, 4);
			mv.visitJumpInsn(Opcodes.IF_ICMPGE, out);
			mv.visitIincInsn(6, 1);
			mv.visitJumpInsn(Opcodes.GOTO, next);
			mv.visitLabel(out);
			bubble(mv, "SPRITE", 5);
			return end;
		}
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, split && platform == Platform.ALONE ? "other" : "blend", "()V", false);
		if (split && platform == Platform.OTHER_LOCAL) {
			mv.visitVarInsn(Opcodes.ALOAD, 2);
			mv.visitFieldInsn(Opcodes.GETSTATIC, HUD, "SPRITE", "Ljava/lang/Object;");
			mv.visitVarInsn(Opcodes.ILOAD, 5);
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blit", "(Ljava/lang/Object;I)V", false);
		} else {
			bubble(mv, split && platform == Platform.OTHER_SPRITE ? "OTHER" : "SPRITE", 5);
		}
		if (!split && platform == Platform.VANILLA_DRAWS_TWICE) {
			mv.visitVarInsn(Opcodes.ALOAD, 1);
			mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blend", "()V", false);
			bubble(mv, "SPRITE", 5);
		}
		return end;
	}

	private static void bubble(MethodVisitor mv, String sprite, int y) {
		mv.visitVarInsn(Opcodes.ALOAD, 1);
		mv.visitFieldInsn(Opcodes.GETSTATIC, HUD, sprite, "Ljava/lang/Object;");
		mv.visitVarInsn(Opcodes.ILOAD, y);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS, "blit", "(Ljava/lang/Object;I)V", false);
	}

	/** A read or a write of a flag of the mod's, kept outside its mixins. */
	private static void staticField(MethodVisitor mv, int opcode, String name) {
		if (opcode == Opcodes.PUTSTATIC) mv.visitInsn(Opcodes.ICONST_1);
		mv.visitFieldInsn(opcode, STATE, name, "I");
		if (opcode == Opcodes.GETSTATIC) mv.visitInsn(Opcodes.POP);
	}

	/** Reads a static field holding an object. */
	private static void held(MethodVisitor mv, String owner, String desc) {
		mv.visitFieldInsn(Opcodes.GETSTATIC, owner, "HELD", desc);
	}

	/** A static method of the mixin's own, as a lambda's body is. */
	private static void lambda(ClassWriter cw, String name, Consumer<MethodVisitor> body) {
		code(cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, name, "()V", null, null), body);
	}

	/** Makes a Runnable of a {@link #lambda} and runs it. */
	private static void runs(MethodVisitor mv, String lambda) {
		mv.visitInvokeDynamicInsn("run", "()Ljava/lang/Runnable;",
				new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory", "()V", false),
				Type.getType("()V"), new Handle(Opcodes.H_INVOKESTATIC, MIXIN, lambda, "()V", false), Type.getType("()V"));
		mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/lang/Runnable", "run", "()V", true);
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
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null);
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
		ordinal(cw, handler, STATUS, nth);
	}

	private static void ordinal(ClassWriter cw, String handler, String method, int nth) {
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, handler, WRAP_DESC, null, null);
		AnnotationVisitor ann = mv.visitAnnotation(WRAP_OPERATION, false);
		AnnotationVisitor methods = ann.visitArray("method");
		methods.visit(null, method);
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
		injector(ann, "renderPlayerHealth", AIR);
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
		injector(ann, "renderPlayerHealth", "L" + GRAPHICS + ";food()V");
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
