package io.github.cmdralph.fabricated.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.bytecode.InstalledClasses;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** LOCAL-6: a {@code @Local} of a value the platform's method keeps at the point only cast to a subtype. */
class CastLocalsTest {
	private static final String TARGET = "net/minecraft/CampfireBlock";
	private static final String LEVEL = "net/minecraft/Level";
	private static final String ENTITY = "net/minecraft/BlockEntity";
	private static final String CAMPFIRE = "net/minecraft/CampfireEntity";
	private static final String OTHER = "net/minecraft/Other";
	private static final String MIXIN = "com/example/mixin/Ledger";
	private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
	private static final String LOCAL_REF = "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef;";

	/**
	 * The campfire's use method. Vanilla's keeps the block entity in slot 3 and the campfire cast from it in slot 4, and
	 * the held item in slot 5. The platform's, recompiled from decompiled code, keeps the block entity in slot 5 only until
	 * it stores the held item there, the campfire in slot 3, and names no block entity in its local variable table.
	 */
	private static final class Shape {
		boolean platform;
		/** A path to the point that doesn't go through the cast. */
		boolean skips;
		/** The block entity's slot takes another value before it is cast. */
		boolean reassignsValue;
		/** The campfire's slot takes another value after the cast. */
		boolean reassignsCast;
		/** A second call getting a block entity. */
		boolean secondCall;
		/** The call takes an argument the method stores into first. */
		boolean changesArgument;
		/** The call's result goes through another method before it is stored. */
		boolean wraps;
		/** The cast is to a type that is no block entity. */
		boolean castsElsewhere;
		/** The held item goes into a slot of its own, so the block entity's stays. */
		boolean keepsSlot;
		/** Vanilla stores into the block entity's local a second time. */
		boolean vanillaReassigns;
		/** Vanilla has a second block entity local in scope at the point. */
		boolean vanillaHasTwo;

		byte[] target() {
			ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
			cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, TARGET, null, "java/lang/Object", null);
			MethodVisitor use = cw.visitMethod(Opcodes.ACC_PUBLIC, "use", "(L" + LEVEL + ";L" + LEVEL + ";)V", null, null);
			Label start = new Label(), entityStart = new Label(), campfireStart = new Label(), itemStart = new Label(),
					secondStart = new Label(), skipped = new Label(), end = new Label(), done = new Label();
			int entity = platform ? 5 : 3, campfire = platform ? 3 : 4, item = platform && !keepsSlot ? 5 : platform ? 6 : 5;
			String cast = castsElsewhere ? OTHER : CAMPFIRE;
			use.visitCode();
			use.visitLabel(start);
			if (changesArgument) {
				use.visitVarInsn(Opcodes.ALOAD, 2);
				use.visitVarInsn(Opcodes.ASTORE, 1);
			}
			use.visitVarInsn(Opcodes.ALOAD, 1);
			use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LEVEL, "getBlockEntity", "()L" + ENTITY + ";", false);
			if (wraps) use.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "wrap", "(L" + ENTITY + ";)L" + ENTITY + ";", false);
			use.visitVarInsn(Opcodes.ASTORE, entity);
			use.visitLabel(entityStart);
			if (secondCall) {
				use.visitVarInsn(Opcodes.ALOAD, 2);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LEVEL, "getBlockEntity", "()L" + ENTITY + ";", false);
				use.visitInsn(Opcodes.POP);
			}
			if (vanillaHasTwo) {
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "neighbour", "()L" + ENTITY + ";", false);
				use.visitVarInsn(Opcodes.ASTORE, 6);
				use.visitLabel(secondStart);
			}
			use.visitVarInsn(Opcodes.ALOAD, entity);
			use.visitTypeInsn(Opcodes.INSTANCEOF, cast);
			use.visitJumpInsn(Opcodes.IFEQ, skips ? skipped : end);
			if (reassignsValue) {
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "neighbour", "()L" + ENTITY + ";", false);
				use.visitVarInsn(Opcodes.ASTORE, entity);
			}
			use.visitVarInsn(Opcodes.ALOAD, entity);
			use.visitTypeInsn(Opcodes.CHECKCAST, cast);
			use.visitVarInsn(Opcodes.ASTORE, campfire);
			use.visitLabel(campfireStart);
			if (vanillaReassigns) {
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "neighbour", "()L" + ENTITY + ";", false);
				use.visitVarInsn(Opcodes.ASTORE, entity);
			}
			if (reassignsCast) {
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "other", "()L" + cast + ";", false);
				use.visitVarInsn(Opcodes.ASTORE, campfire);
			}
			use.visitVarInsn(Opcodes.ALOAD, 0);
			use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "item", "()Ljava/lang/String;", false);
			use.visitVarInsn(Opcodes.ASTORE, item);
			use.visitLabel(itemStart);
			use.visitLabel(skipped);
			use.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "award", "()V", false);
			use.visitLabel(end);
			use.visitInsn(Opcodes.RETURN);
			use.visitLabel(done);
			use.visitLocalVariable("this", "L" + TARGET + ";", null, start, done, 0);
			use.visitLocalVariable("level", "L" + LEVEL + ";", null, start, done, 1);
			use.visitLocalVariable("other", "L" + LEVEL + ";", null, start, done, 2);
			if (!platform) use.visitLocalVariable("entity", "L" + ENTITY + ";", null, entityStart, done, entity);
			if (vanillaHasTwo && !platform) use.visitLocalVariable("neighbour", "L" + ENTITY + ";", null, secondStart, done, 6);
			use.visitLocalVariable("campfire", "L" + cast + ";", null, campfireStart, end, campfire);
			use.visitLocalVariable("item", "Ljava/lang/String;", null, itemStart, end, item);
			use.visitMaxs(0, 0);
			use.visitEnd();
			cw.visitEnd();
			return cw.toByteArray();
		}
	}

	private static Shape shape(boolean platform, Consumer<Shape> change) {
		Shape shape = new Shape();
		shape.platform = platform;
		change.accept(shape);
		return shape;
	}

	private static byte[] type(String name, String superName) {
		ClassWriter cw = new ClassWriter(0);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
		cw.visitEnd();
		return cw.toByteArray();
	}

	/** Ledger's hook: {@code @Inject} at the award call, taking the block entity as a {@code @Local} of {@code parameter}. */
	private static byte[] mixin(String parameter, String shift, Consumer<MethodVisitor> body, boolean called) {
		ClassWriter cw = new ClassWriter(0);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MIXIN, null, "java/lang/Object", null);
		AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
		AnnotationVisitor values = mixin.visitArray("value");
		values.visit(null, Type.getObjectType(TARGET));
		values.visitEnd();
		mixin.visitEnd();
		String desc = "(" + CALLBACK + parameter + ")V";
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "logCampfire", desc, null, null);
		mv.visitParameterAnnotation(1, "Lcom/llamalad7/mixinextras/sugar/Local;", false).visitEnd();
		AnnotationVisitor ann = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", false);
		AnnotationVisitor methods = ann.visitArray("method");
		methods.visit(null, "use");
		methods.visitEnd();
		AnnotationVisitor ats = ann.visitArray("at");
		AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
		at.visit("value", "INVOKE");
		at.visit("target", "L" + TARGET + ";award()V");
		if (shift != null) at.visitEnum("shift", "Lorg/spongepowered/asm/mixin/injection/At$Shift;", shift);
		at.visitEnd();
		ats.visitEnd();
		ann.visitEnd();
		mv.visitCode();
		body.accept(mv);
		mv.visitInsn(Opcodes.RETURN);
		mv.visitMaxs(3, 3);
		mv.visitEnd();
		if (called) {
			MethodVisitor again = cw.visitMethod(Opcodes.ACC_PRIVATE, "again", "(" + CALLBACK + parameter + ")V", null, null);
			again.visitCode();
			again.visitVarInsn(Opcodes.ALOAD, 0);
			again.visitVarInsn(Opcodes.ALOAD, 1);
			again.visitVarInsn(Opcodes.ALOAD, 2);
			again.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MIXIN, "logCampfire", desc, false);
			again.visitInsn(Opcodes.RETURN);
			again.visitMaxs(3, 3);
			again.visitEnd();
		}
		cw.visitEnd();
		return cw.toByteArray();
	}

	private static byte[] mixin() {
		return mixin("L" + ENTITY + ";", null, mv -> { }, false);
	}

	private static ClassIndex game(byte[] target) {
		Map<String, byte[]> classes = new HashMap<>();
		classes.put(TARGET, target);
		classes.put(ENTITY, type(ENTITY, "java/lang/Object"));
		classes.put(CAMPFIRE, type(CAMPFIRE, ENTITY));
		classes.put(OTHER, type(OTHER, "java/lang/Object"));
		classes.put(LEVEL, type(LEVEL, "java/lang/Object"));
		return new ClassIndex(classes::get);
	}

	private static MixinConfigFile config() throws Exception {
		return MixinConfigFile.parse("{\"required\": true, \"package\": \"com.example.mixin\", \"mixins\": [\"Ledger\"]}");
	}

	private static List<PreflightFinding> check(byte[] patched, byte[] mixin) throws Exception {
		Map<String, byte[]> mod = Map.of(MIXIN, mixin);
		return new MixinPreflight(game(patched), InstalledClasses.NONE, mod::get, name -> null, false, true, name -> null)
				.check("test.mixins.json", config(), Refmap.EMPTY, Set.of());
	}

	/** The mixin as pre-flight's repairs rewrite it, or null where they leave it. */
	private static byte[] repaired(byte[] vanilla, byte[] patched, byte[] mixin, List<PreflightFinding> notes) throws Exception {
		Map<String, byte[]> mod = Map.of(MIXIN, mixin);
		Map<String, byte[]> vanillaClasses = vanilla == null ? Map.of() : Map.of(TARGET, vanilla);
		return new MixinPreflight(game(patched), InstalledClasses.NONE, mod::get, name -> null, false, true, vanillaClasses::get)
				.repairs("test.mixins.json", config(), Refmap.EMPTY, Set.of(), notes).get(MIXIN + ".class");
	}

	private static void assertLeftAlone(Consumer<Shape> change) throws Exception {
		byte[] vanilla = shape(false, change).target();
		byte[] patched = shape(true, change).target();
		List<PreflightFinding> notes = new ArrayList<>();
		assertNull(repaired(vanilla, patched, mixin(), notes), notes.toString());
	}

	@Test
	void aLocalOfAValueThePlatformKeepsOnlyCastTakesTheCastLocal() throws Exception {
		// LOCAL-6: Ledger's campfire hook takes @Local BlockEntity at Player.awardStat in CampfireBlock.useItemOn, where
		// NeoForge's and Forge's build has stored the held item over the block entity, keeping only the campfire cast from it.
		byte[] vanilla = shape(false, s -> { }).target();
		byte[] patched = shape(true, s -> { }).target();
		byte[] mixin = mixin();
		List<PreflightFinding> before = check(patched, mixin);
		assertTrue(before.stream().anyMatch(f -> f.message().contains("doesn't hold where its @At points are")), before.toString());

		List<PreflightFinding> notes = new ArrayList<>();
		byte[] repaired = repaired(vanilla, patched, mixin, notes);
		assertNotNull(repaired, notes.toString());
		assertTrue(notes.getFirst().message().contains("only cast to CampfireEntity"), notes.toString());
		ClassNode node = new ClassNode();
		new ClassReader(repaired).accept(node, 0);
		MethodNode handler = node.methods.stream().filter(m -> m.name.equals("logCampfire")).findFirst().orElseThrow();
		assertEquals("(" + CALLBACK + "L" + CAMPFIRE + ";)V", handler.desc);
		List<PreflightFinding> after = check(patched, repaired);
		assertTrue(after.isEmpty(), after.toString());
		// Without vanilla's code, which value the local holds can't be told.
		assertNull(repaired(null, patched, mixin, new ArrayList<>()));
	}

	@Test
	void theCastLocalIsNotTakenWhereItMayNotHoldVanillasValue() throws Exception {
		assertLeftAlone(s -> s.skips = true);
		assertLeftAlone(s -> s.reassignsValue = s.platform);
		assertLeftAlone(s -> s.reassignsCast = s.platform);
		assertLeftAlone(s -> s.vanillaReassigns = !s.platform);
		assertLeftAlone(s -> s.wraps = s.platform);
		assertLeftAlone(s -> s.changesArgument = true);
		assertLeftAlone(s -> s.castsElsewhere = true);
	}

	@Test
	void theCastLocalIsNotTakenWhereThereIsMoreThanOneCandidateValue() throws Exception {
		assertLeftAlone(s -> s.secondCall = s.platform);
		assertLeftAlone(s -> s.vanillaHasTwo = !s.platform);
	}

	@Test
	void theCastLocalIsNotTakenWhereThePlatformStillHoldsTheValue() throws Exception {
		// Mixin finds the unnamed block entity itself, so the hook applies as it is.
		byte[] patched = shape(true, s -> s.keepsSlot = true).target();
		assertTrue(check(patched, mixin()).isEmpty());
		assertNull(repaired(shape(false, s -> { }).target(), patched, mixin(), new ArrayList<>()));
	}

	@Test
	void theCastLocalIsNotTakenByAHandlerThatMayChangeItOrBeCalled() throws Exception {
		byte[] vanilla = shape(false, s -> { }).target();
		byte[] patched = shape(true, s -> { }).target();
		// A mutable capture would write the cast's copy, not vanilla's local.
		assertNull(repaired(vanilla, patched, mixin(LOCAL_REF, null, mv -> { }, false), new ArrayList<>()));
		// The handler stores into its parameter, which then may hold any block entity.
		assertNull(repaired(vanilla, patched, mixin("L" + ENTITY + ";", null, mv -> {
			mv.visitInsn(Opcodes.ACONST_NULL);
			mv.visitVarInsn(Opcodes.ASTORE, 2);
		}, false), new ArrayList<>()));
		// The mixin calls its handler itself, with the descriptor it has.
		assertNull(repaired(vanilla, patched, mixin("L" + ENTITY + ";", null, mv -> { }, true), new ArrayList<>()));
		// A shifted point is elsewhere than the call its @At names.
		assertNull(repaired(vanilla, patched, mixin("L" + ENTITY + ";", "AFTER", mv -> { }, false), new ArrayList<>()));
	}
}
