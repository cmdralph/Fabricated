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
import org.objectweb.asm.Handle;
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
		/** One branch stores another value into the block entity's local, the other the call's: javac's table has two ranges. */
		boolean branches;
		/** A jump lands between the call and its store, bringing another value. */
		boolean choosesValue;
		/** A jump lands between the load and the cast, or between the cast and its store, bringing another value. */
		boolean choosesCast, choosesCastResult;
		/** The call is made on the other parameter. */
		boolean asksOther;
		/** The cast is of another value. */
		boolean castsAnother;
		/** The value is cast and used once before the cast that is kept. */
		boolean castsInPassing;
		/** An exception handler leads to the point without the cast. */
		boolean catches;
		/** A switch with a way to the point round the cast. */
		boolean switchesByTable, switchesByKey;
		/** At the point another campfire local is in scope instead of the cast's. */
		boolean otherCampfire;
		/** The local variable table declares the cast's local wider than the cast. */
		boolean declaredWider;
		/** A second campfire the local variable table doesn't name. */
		boolean unnamedCampfire;

		byte[] target() {
			ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
			cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, TARGET, null, "java/lang/Object", null);
			MethodVisitor use = cw.visitMethod(Opcodes.ACC_PUBLIC, "use", "(L" + LEVEL + ";L" + LEVEL + ";)V", null, null);
			Label start = new Label(), entityStart = new Label(), campfireStart = new Label(), itemStart = new Label(),
					secondStart = new Label(), skipped = new Label(), end = new Label(), done = new Label(), otherStore = new Label(),
					join = new Label(), tryStart = new Label(), tryEnd = new Label(), handler = new Label(), merge = new Label(),
					campfireEnd = new Label(), otherStart = new Label(), nameStart = new Label();
			int entity = platform ? 5 : 3, campfire = platform ? 3 : 4, item = platform && !keepsSlot ? 5 : platform ? 6 : 5;
			String cast = castsElsewhere ? OTHER : CAMPFIRE;
			use.visitCode();
			use.visitLabel(start);
			if (changesArgument) {
				use.visitVarInsn(Opcodes.ALOAD, 2);
				use.visitVarInsn(Opcodes.ASTORE, 1);
			}
			Label branchStart = new Label(), elseBranch = new Label();
			if (branches || choosesValue) {
				use.visitVarInsn(Opcodes.ALOAD, 1);
				use.visitVarInsn(Opcodes.ALOAD, 2);
				use.visitJumpInsn(Opcodes.IF_ACMPNE, elseBranch);
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "neighbour", "()L" + ENTITY + ";", false);
				if (branches) {
					use.visitVarInsn(Opcodes.ASTORE, entity);
					use.visitLabel(branchStart);
					use.visitJumpInsn(Opcodes.GOTO, join);
				} else {
					use.visitJumpInsn(Opcodes.GOTO, otherStore);
				}
				use.visitLabel(elseBranch);
			}
			use.visitVarInsn(Opcodes.ALOAD, asksOther ? 2 : 1);
			use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LEVEL, "getBlockEntity", "()L" + ENTITY + ";", false);
			if (wraps) use.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "wrap", "(L" + ENTITY + ";)L" + ENTITY + ";", false);
			use.visitLabel(otherStore);
			use.visitVarInsn(Opcodes.ASTORE, entity);
			use.visitLabel(join);
			use.visitLabel(entityStart);
			if (catches) {
				use.visitTryCatchBlock(tryStart, tryEnd, handler, null);
				use.visitLabel(tryStart);
				use.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "tick", "()V", false);
				use.visitLabel(tryEnd);
			}
			if (switchesByTable || switchesByKey) {
				Label on = new Label();
				use.visitInsn(Opcodes.ICONST_0);
				if (switchesByTable) use.visitTableSwitchInsn(0, 0, merge, on);
				else use.visitLookupSwitchInsn(merge, new int[] {0}, new Label[] {on});
				use.visitLabel(on);
			}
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
			if (castsInPassing) {
				use.visitVarInsn(Opcodes.ALOAD, entity);
				use.visitTypeInsn(Opcodes.CHECKCAST, cast);
				use.visitInsn(Opcodes.POP);
			}
			Label beforeCast = new Label(), afterCast = new Label(), pick = new Label();
			if (choosesCast || choosesCastResult) {
				use.visitVarInsn(Opcodes.ALOAD, 1);
				use.visitVarInsn(Opcodes.ALOAD, 2);
				use.visitJumpInsn(Opcodes.IF_ACMPNE, pick);
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "other", "()L" + cast + ";", false);
				use.visitJumpInsn(Opcodes.GOTO, choosesCast ? beforeCast : afterCast);
				use.visitLabel(pick);
			}
			if (castsAnother) {
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "neighbour", "()L" + ENTITY + ";", false);
				use.visitVarInsn(Opcodes.ASTORE, 7);
			}
			use.visitVarInsn(Opcodes.ALOAD, castsAnother ? 7 : entity);
			use.visitLabel(beforeCast);
			use.visitTypeInsn(Opcodes.CHECKCAST, cast);
			use.visitLabel(afterCast);
			use.visitVarInsn(Opcodes.ASTORE, campfire);
			use.visitLabel(campfireStart);
			if (unnamedCampfire) {
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "other", "()L" + cast + ";", false);
				use.visitVarInsn(Opcodes.ASTORE, 8);
			}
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
			use.visitLabel(merge);
			if (otherCampfire) {
				use.visitLabel(campfireEnd);
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "other", "()L" + cast + ";", false);
				use.visitVarInsn(Opcodes.ASTORE, 8);
				use.visitLabel(otherStart);
			}
			if (castsAnother) {
				// The other value's slot is reused, as the block entity's is, so Mixin finds no block entity in it.
				use.visitVarInsn(Opcodes.ALOAD, 0);
				use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "item", "()Ljava/lang/String;", false);
				use.visitVarInsn(Opcodes.ASTORE, 7);
				use.visitLabel(nameStart);
			}
			use.visitVarInsn(Opcodes.ALOAD, 0);
			use.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TARGET, "item", "()Ljava/lang/String;", false);
			use.visitVarInsn(Opcodes.ASTORE, item);
			use.visitLabel(itemStart);
			use.visitLabel(skipped);
			use.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "award", "()V", false);
			use.visitLabel(end);
			use.visitInsn(Opcodes.RETURN);
			if (catches) {
				use.visitLabel(handler);
				use.visitInsn(Opcodes.POP);
				use.visitJumpInsn(Opcodes.GOTO, merge);
			}
			use.visitLabel(done);
			use.visitLocalVariable("this", "L" + TARGET + ";", null, start, done, 0);
			use.visitLocalVariable("level", "L" + LEVEL + ";", null, start, done, 1);
			use.visitLocalVariable("other", "L" + LEVEL + ";", null, start, done, 2);
			if (branches && !platform) use.visitLocalVariable("entity", "L" + ENTITY + ";", null, branchStart, elseBranch, entity);
			if (!platform) use.visitLocalVariable("entity", "L" + ENTITY + ";", null, entityStart, done, entity);
			if (vanillaHasTwo && !platform) use.visitLocalVariable("neighbour", "L" + ENTITY + ";", null, secondStart, done, 6);
			use.visitLocalVariable("campfire", declaredWider ? "Ljava/lang/Object;" : "L" + cast + ";", null, campfireStart,
					otherCampfire && !declaredWider ? campfireEnd : end, campfire);
			if (castsAnother) use.visitLocalVariable("name", "Ljava/lang/String;", null, nameStart, end, 7);
			if (otherCampfire) use.visitLocalVariable("second", "L" + cast + ";", null, otherStart, end, 8);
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
	private static byte[] mixin(String parameter, String shift, Consumer<MethodVisitor> body, Consumer<ClassWriter> more) {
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
		more.accept(cw);
		cw.visitEnd();
		return cw.toByteArray();
	}

	private static byte[] mixin() {
		return mixin("L" + ENTITY + ";", null, mv -> { }, cw -> { });
	}

	/** A class of the mod with a method that calls the handler as the mod compiled it. */
	private static byte[] caller(String name) {
		ClassWriter cw = new ClassWriter(0);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
		MethodVisitor call = cw.visitMethod(Opcodes.ACC_STATIC, "call", "(L" + MIXIN + ";" + CALLBACK + "L" + ENTITY + ";)V", null, null);
		call.visitCode();
		call.visitVarInsn(Opcodes.ALOAD, 0);
		call.visitVarInsn(Opcodes.ALOAD, 1);
		call.visitVarInsn(Opcodes.ALOAD, 2);
		call.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MIXIN, "logCampfire", "(" + CALLBACK + "L" + ENTITY + ";)V", false);
		call.visitInsn(Opcodes.RETURN);
		call.visitMaxs(3, 3);
		call.visitEnd();
		cw.visitEnd();
		return cw.toByteArray();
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
		return repaired(vanilla, patched, Map.of(MIXIN, mixin), notes);
	}

	private static byte[] repaired(byte[] vanilla, byte[] patched, Map<String, byte[]> mod, List<PreflightFinding> notes) throws Exception {
		Map<String, byte[]> vanillaClasses = vanilla == null ? Map.of() : Map.of(TARGET, vanilla);
		return new MixinPreflight(game(patched), InstalledClasses.NONE, mod::get, name -> null, false, true, vanillaClasses::get)
				.ownClasses(mod.keySet())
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
		assertLeftAlone(s -> s.changesArgument = s.platform);
		assertLeftAlone(s -> s.changesArgument = !s.platform);
		assertLeftAlone(s -> s.castsElsewhere = true);
	}

	@Test
	void theCastLocalIsNotTakenWhereVanillaMayHaveStoredItsLocalElsewhere() throws Exception {
		// The second branch's store starts a range of its own, and only that one is in scope at the point.
		assertLeftAlone(s -> s.branches = !s.platform);
		assertLeftAlone(s -> s.choosesValue = !s.platform);
		assertLeftAlone(s -> s.secondCall = !s.platform);
	}

	@Test
	void theCastLocalIsNotTakenWhereItsValueMayBeAnother() throws Exception {
		assertLeftAlone(s -> s.asksOther = s.platform);
		assertLeftAlone(s -> s.choosesValue = s.platform);
		assertLeftAlone(s -> s.choosesCast = s.platform);
		assertLeftAlone(s -> s.choosesCastResult = s.platform);
		assertLeftAlone(s -> s.castsAnother = s.platform);
		assertLeftAlone(s -> s.catches = s.platform);
		assertLeftAlone(s -> s.switchesByTable = s.platform);
		assertLeftAlone(s -> s.switchesByKey = s.platform);
		assertLeftAlone(s -> s.otherCampfire = s.platform);
		// The only campfire the table declares is another one.
		assertLeftAlone(s -> s.otherCampfire = s.declaredWider = s.platform);
		assertLeftAlone(s -> s.unnamedCampfire = s.platform);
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
	void aValueCastInPassingBeforeTheCastThatIsKeptIsStillTaken() throws Exception {
		byte[] vanilla = shape(false, s -> { }).target();
		byte[] patched = shape(true, s -> s.castsInPassing = true).target();
		List<PreflightFinding> notes = new ArrayList<>();
		assertNotNull(repaired(vanilla, patched, mixin(), notes), notes.toString());
	}

	private static byte[] handlerWith(Consumer<ClassWriter> more) {
		return mixin("L" + ENTITY + ";", null, mv -> { }, more);
	}

	@Test
	void theCastLocalIsNotTakenByAHandlerAnotherClassOfTheModCalls() throws Exception {
		// A nested class calls the handler with the descriptor the mod compiled: retyping it would end in NoSuchMethodError.
		byte[] vanilla = shape(false, s -> { }).target();
		byte[] patched = shape(true, s -> { }).target();
		String nested = MIXIN + "$Caller";
		List<PreflightFinding> notes = new ArrayList<>();
		assertNull(repaired(vanilla, patched, Map.of(MIXIN, mixin(), nested, caller(nested)), notes), notes.toString());
		// A class of the mod that doesn't name the mixin changes nothing.
		assertNotNull(repaired(vanilla, patched, Map.of(MIXIN, mixin(), "com/example/Plain", type("com/example/Plain", "java/lang/Object")),
				new ArrayList<>()));
	}

	@Test
	void theCastLocalIsNotTakenByAHandlerThatMayChangeItOrBeCalled() throws Exception {
		byte[] vanilla = shape(false, s -> { }).target();
		byte[] patched = shape(true, s -> { }).target();
		// A mutable capture would write the cast's copy, not vanilla's local.
		assertNull(repaired(vanilla, patched, mixin(LOCAL_REF, null, mv -> { }, cw -> { }), new ArrayList<>()));
		// The handler stores into its parameter, which then may hold any block entity.
		assertNull(repaired(vanilla, patched, mixin("L" + ENTITY + ";", null, mv -> {
			mv.visitInsn(Opcodes.ACONST_NULL);
			mv.visitVarInsn(Opcodes.ASTORE, 2);
		}, cw -> { }), new ArrayList<>()));
		// So does a long written into the slot below, as minified code reuses slots.
		assertNull(repaired(vanilla, patched, mixin("L" + ENTITY + ";", null, mv -> {
			mv.visitInsn(Opcodes.LCONST_0);
			mv.visitVarInsn(Opcodes.LSTORE, 1);
		}, cw -> { }), new ArrayList<>()));
		// The mixin calls its handler itself, or refers to it, with the descriptor it has.
		assertNull(repaired(vanilla, patched, handlerWith(cw -> {
			MethodVisitor again = cw.visitMethod(Opcodes.ACC_PRIVATE, "again", "(" + CALLBACK + "L" + ENTITY + ";)V", null, null);
			again.visitCode();
			again.visitVarInsn(Opcodes.ALOAD, 0);
			again.visitVarInsn(Opcodes.ALOAD, 1);
			again.visitVarInsn(Opcodes.ALOAD, 2);
			again.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MIXIN, "logCampfire", "(" + CALLBACK + "L" + ENTITY + ";)V", false);
			again.visitInsn(Opcodes.RETURN);
			again.visitMaxs(3, 3);
			again.visitEnd();
		}), new ArrayList<>()));
		assertNull(repaired(vanilla, patched, handlerWith(cw -> {
			MethodVisitor refers = cw.visitMethod(Opcodes.ACC_PRIVATE, "refers", "()V", null, null);
			refers.visitCode();
			refers.visitVarInsn(Opcodes.ALOAD, 0);
			refers.visitInvokeDynamicInsn("accept", "(Ljava/lang/Object;)Ljava/util/function/BiConsumer;",
					new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory", "()Ljava/lang/invoke/CallSite;", false),
					Type.getMethodType("(Ljava/lang/Object;Ljava/lang/Object;)V"),
					new Handle(Opcodes.H_INVOKEVIRTUAL, MIXIN, "logCampfire", "(" + CALLBACK + "L" + ENTITY + ";)V", false),
					Type.getMethodType("(" + CALLBACK + "L" + ENTITY + ";)V"));
			refers.visitInsn(Opcodes.POP);
			refers.visitInsn(Opcodes.RETURN);
			refers.visitMaxs(3, 3);
			refers.visitEnd();
		}), new ArrayList<>()));
		// The mixin has a method of the descriptor the handler would get.
		assertNull(repaired(vanilla, patched, handlerWith(cw -> {
			MethodVisitor taken = cw.visitMethod(Opcodes.ACC_PRIVATE, "logCampfire", "(" + CALLBACK + "L" + CAMPFIRE + ";)V", null, null);
			taken.visitCode();
			taken.visitInsn(Opcodes.RETURN);
			taken.visitMaxs(0, 3);
			taken.visitEnd();
		}), new ArrayList<>()));
		// A shifted point is elsewhere than the call its @At names.
		assertNull(repaired(vanilla, patched, mixin("L" + ENTITY + ";", "AFTER", mv -> { }, cw -> { }), new ArrayList<>()));
	}
}
