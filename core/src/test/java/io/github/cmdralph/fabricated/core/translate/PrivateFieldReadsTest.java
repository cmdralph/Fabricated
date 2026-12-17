package io.github.cmdralph.fabricated.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.testutil.TestSources;
import io.github.cmdralph.fabricated.core.testutil.BytesClassLoader;

class PrivateFieldReadsTest {
	private static final String BIOME = "net/minecraft/world/level/biome/Biome";
	private static final String CLIMATE = "Lnet/minecraft/world/level/biome/Biome$ClimateSettings;";
	private static final String STRUCTURE = "net/minecraft/world/level/levelgen/structure/Structure";
	private static final String SETTINGS = "Lnet/minecraft/world/level/levelgen/structure/Structure$StructureSettings;";
	private static final String MIX = "net/minecraft/world/item/alchemy/PotionBrewing$Mix";
	private static final String HOLDER = "Lnet/minecraft/core/Holder$Reference;";
	private static final String BIOME_SOURCE = "net/minecraft/world/level/biome/BiomeSource";
	private static final String MULTI_NOISE = "net/minecraft/world/level/biome/MultiNoiseBiomeSource";

	private final Map<String, byte[]> game = new HashMap<>();

	private static byte[] write(ClassNode node) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		node.accept(writer);
		return writer.toByteArray();
	}

	/** A game class with a private field and, when {@code getter} isn't null, the getter returning it. */
	private void gameClass(String name, String superName, String field, String desc, String getter) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
		if (field != null) node.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, field, desc, null, null));
		if (getter != null) {
			MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC, getter, "()" + desc, null, null);
			m.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
			m.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, name, field, desc));
			m.instructions.add(new InsnNode(Opcodes.ARETURN));
			node.methods.add(m);
		}
		game.put(name, write(node));
	}

	/** A mod class with a static method {@code read(owner)} returning {@code owner.field}, and one writing it. */
	private static ClassNode modClass(String name, String superName, String owner, String field, String desc) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
		MethodNode read = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "(L" + owner + ";)" + desc, null, null);
		read.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		read.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, owner, field, desc));
		read.instructions.add(new InsnNode(Opcodes.ARETURN));
		node.methods.add(read);
		MethodNode write = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "write", "(L" + owner + ";" + desc + ")V", null, null);
		write.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		write.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
		write.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, owner, field, desc));
		write.instructions.add(new InsnNode(Opcodes.RETURN));
		node.methods.add(write);
		return node;
	}

	private static List<String> calls(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, 0);
		List<String> calls = new ArrayList<>();
		for (MethodNode m : node.methods) {
			for (AbstractInsnNode insn : m.instructions) {
				if (insn instanceof FieldInsnNode f) calls.add(m.name + ": " + (f.getOpcode() == Opcodes.GETFIELD ? "get " : "put ") + f.owner + "." + f.name);
				if (insn instanceof MethodInsnNode c) calls.add(m.name + ": call " + c.owner + "." + c.name + c.desc);
			}
		}
		return calls;
	}

	private PrivateFieldReads reads() {
		Map<String, String> privateFields = Map.of(BIOME + " climateSettings", "getModifiedClimateSettings", STRUCTURE + " settings",
				"getModifiedStructureSettings", "net/minecraft/world/level/block/FlowerPotBlock potted", "getPotted");
		return PrivateFieldReads.of(new ClassIndex(name -> game.get(name)), privateFields, Map.of(MIX + " f_43532_", "fabricated$get$f_43532_"));
	}

	/** Forge 47's brewing mix: a holder in {@code from}, and the in-game mod's bridge to vanilla's type when {@code bridged}. */
	private void brewingMix(boolean bridged) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MIX, null, "java/lang/Object", null);
		node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "f_43532_", HOLDER, null, null));
		if (bridged) {
			MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC, "fabricated$get$f_43532_", "()Ljava/lang/Object;", null, null);
			m.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
			m.instructions.add(new InsnNode(Opcodes.ARETURN));
			node.methods.add(m);
		}
		game.put(MIX, write(node));
	}

	@Test
	void aModsReadOfAFieldThePlatformRetypedCallsFabricatedsBridge() throws Exception {
		brewingMix(true);
		Map<String, byte[]> mod = new TreeMap<>();
		mod.put("mod/Plugin.class", write(modClass("mod/Plugin", "java/lang/Object", MIX, "f_43532_", "Ljava/lang/Object;")));
		// A read by the platform's type is the platform's field, as it is.
		mod.put("mod/Holders.class", write(modClass("mod/Holders", "java/lang/Object", MIX, "f_43532_", HOLDER)));
		byte[] holders = mod.get("mod/Holders.class");

		List<String> notes = reads().apply(mod, mod.keySet(), name -> null);

		// As REI's default plugin reads the mix's from (CORPUS-107); the write is left as it was.
		assertEquals(List.of("read: call " + MIX + ".fabricated$get$f_43532_()Ljava/lang/Object;", "write: put " + MIX + ".f_43532_"),
				calls(mod.get("mod/Plugin.class")));
		assertTrue(holders == mod.get("mod/Holders.class"), "a read by the platform's type is left as it is");
		assertEquals(List.of("1 class(es) read net.minecraft.world.item.alchemy.PotionBrewing$Mix.f_43532_, which the platform gave another"
				+ " type; they read it as vanilla's type through Fabricated's fabricated$get$f_43532_(): mod.Plugin"), notes);
	}

	/**
	 * Forge 43's biome source, whose possible biomes are a supplier of Forge's, with the in-game mod's bridge getter and
	 * setter of vanilla's set, and a subclass of it (the multi-noise source).
	 */
	private void biomeSources() {
		biomeSources(Opcodes.ACC_PUBLIC);
	}

	/** The game's biome sources, the bridge's setter with {@code setterAccess}. */
	private void biomeSources(int setterAccess) {
		ClassNode source = new ClassNode();
		source.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, BIOME_SOURCE, null, "java/lang/Object", null);
		source.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "lazyPossibleBiomes", "Ljava/util/function/Supplier;", null, null));
		MethodNode get = new MethodNode(Opcodes.ACC_PUBLIC, "fabricated$get$f_47891_", "()Ljava/util/Set;", null, null);
		get.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
		get.instructions.add(new InsnNode(Opcodes.ARETURN));
		source.methods.add(get);
		MethodNode set = new MethodNode(setterAccess, "fabricated$set$f_47891_", "(Ljava/util/Set;)V", null, null);
		set.instructions.add(new InsnNode(Opcodes.RETURN));
		source.methods.add(set);
		game.put(BIOME_SOURCE, write(source));
		ClassNode multiNoise = new ClassNode();
		multiNoise.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MULTI_NOISE, null, BIOME_SOURCE, null);
		game.put(MULTI_NOISE, write(multiNoise));
	}

	/** FrozenLib's write of a multi-noise source's possible biomes, through its access widener, as Wilder Wild runs it (CORPUS-125). */
	@Test
	void aModsWriteOfAFieldThePlatformRetypedCallsFabricatedsBridgeSetter() throws Exception {
		biomeSources();
		Map<String, byte[]> mod = new TreeMap<>();
		mod.put("mod/BiomeData.class", write(modClass("mod/BiomeData", "java/lang/Object", MULTI_NOISE, "f_47891_", "Ljava/util/Set;")));
		PrivateFieldReads reads = PrivateFieldReads.of(new ClassIndex(name -> game.get(name)), Map.of(),
				Map.of(BIOME_SOURCE + " f_47891_", "fabricated$get$f_47891_"));

		List<String> notes = reads.apply(mod, mod.keySet(), name -> null);

		assertEquals(List.of("read: call " + BIOME_SOURCE + ".fabricated$get$f_47891_()Ljava/util/Set;",
				"write: call " + BIOME_SOURCE + ".fabricated$set$f_47891_(Ljava/util/Set;)V"), calls(mod.get("mod/BiomeData.class")));
		assertEquals(List.of("1 class(es) read net.minecraft.world.level.biome.BiomeSource.f_47891_, which the platform gave another type; they"
				+ " read it as vanilla's type through Fabricated's fabricated$get$f_47891_(): mod.BiomeData", "1 class(es) write"
				+ " net.minecraft.world.level.biome.BiomeSource.f_47891_, which the platform gave another type; they write it as vanilla's type"
				+ " through Fabricated's fabricated$set$f_47891_(): mod.BiomeData"), notes);
	}

	/**
	 * A write and a read through the mod's own subclass of the game's class, made from another of the mod's classes, go
	 * through the bridge too, as the JVM finds the field through the subclass's superclasses: on the JVM, the write was a
	 * {@code NoSuchFieldError} before, while the same in the subclass's own code was bridged.
	 */
	@Test
	void aWriteThroughTheModsOwnSubclassFromAnotherOfItsClassesCallsTheBridge(@TempDir Path dir) throws Exception {
		Map<String, String> real = Map.of("g/Source.java", """
				package g;
				import java.util.Set;
				import java.util.function.Supplier;
				public class Source {
					private Supplier<Set<String>> lazy = () -> Set.of("plains");
					public Set<String> possible() { return lazy.get(); }
					public Set<String> fabricated$get$biomes() { return lazy.get(); }
					public void fabricated$set$biomes(Set<String> biomes) { lazy = () -> biomes; }
				}
				""");
		Map<String, String> vanilla = Map.of("g/Source.java", "package g; public class Source { public java.util.Set<String> biomes; }",
				"m/MySource.java", "package m; public class MySource extends g.Source { }",
				"m/Writer.java", """
						package m;
						import java.util.Set;
						public class Writer {
							public static Set<String> replace(MySource source) { source.biomes = Set.of("forest"); return source.biomes; }
						}
						""");
		Map<String, byte[]> gameClasses = TestSources.compile(dir.resolve("game"), real);
		Map<String, byte[]> modClasses = TestSources.compile(dir.resolve("mod"), vanilla);
		Map<String, byte[]> mod = new TreeMap<>();
		mod.put("m/MySource.class", modClasses.get("m/MySource"));
		mod.put("m/Writer.class", modClasses.get("m/Writer"));
		PrivateFieldReads reads = PrivateFieldReads.of(new ClassIndex(gameClasses::get), Map.of(), Map.of("g/Source biomes", "fabricated$get$biomes"));

		reads.apply(mod, mod.keySet(), name -> null);

		Map<String, byte[]> loaded = new HashMap<>(gameClasses);
		loaded.put("m/MySource", mod.get("m/MySource.class"));
		loaded.put("m/Writer", mod.get("m/Writer.class"));
		ClassLoader loader = new BytesClassLoader(loaded);
		Object source = loader.loadClass("m.MySource").getConstructor().newInstance();
		Object written = loader.loadClass("m.Writer").getMethod("replace", loader.loadClass("m.MySource")).invoke(null, source);
		assertEquals(java.util.Set.of("forest"), written, "read back through the getter");
		assertEquals(java.util.Set.of("forest"), source.getClass().getMethod("possible").invoke(source), "the platform's own value");
	}

	/** SEC-12: a class with many fields, using its own many times, is gone through once, where each use listed the fields again. */
	@Test
	void aClassOfManyFieldsUsingItsOwnIsGoneThroughQuickly() {
		byte[] game = classWith(cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "secret", "I", null, null).visitEnd();
			MethodVisitor getter = cw.visitMethod(Opcodes.ACC_PUBLIC, "getSecret", "()I", null, null);
			getter.visitInsn(Opcodes.ICONST_0);
			getter.visitInsn(Opcodes.IRETURN);
			getter.visitMaxs(1, 1);
		}, "g/Thing");
		byte[] own = classWith(cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "secret", "I", null, null).visitEnd();
			for (int i = 0; i < 10_000; i++) cw.visitField(Opcodes.ACC_PRIVATE, "x" + i, "I", null, null).visitEnd();
			for (int m = 0; m < 10; m++) {
				MethodVisitor method = cw.visitMethod(Opcodes.ACC_PUBLIC, "m" + m, "()V", null, null);
				for (int i = 0; i < 10_000; i++) {
					method.visitVarInsn(Opcodes.ALOAD, 0);
					method.visitInsn(Opcodes.ICONST_0);
					method.visitFieldInsn(Opcodes.PUTFIELD, "m/Many", "x9999", "I");
				}
				method.visitInsn(Opcodes.RETURN);
				method.visitMaxs(2, 1);
			}
		}, "m/Many");
		PrivateFieldReads reads = PrivateFieldReads.of(new ClassIndex(Map.of("g/Thing", game)::get), Map.of("g/Thing secret", "getSecret"), Map.of());
		Map<String, byte[]> mod = new HashMap<>(Map.of("m/Many.class", own));

		List<String> notes = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> reads.apply(mod, List.of("m/Many.class"), name -> null));

		assertEquals(List.of(), notes);
		assertSame(own, mod.get("m/Many.class"), "its own fields are left as they are");
	}

	/** SEC-12: a long name used many times, through many superclasses, was joined and hashed again at each step of each use (18 s). */
	@Test
	void aLongFieldNameUsedManyTimesThroughManySuperclassesIsGoneThroughQuickly() {
		byte[] game = classWith(cw -> {
			cw.visitField(Opcodes.ACC_PRIVATE, "secret", "I", null, null).visitEnd();
			MethodVisitor getter = cw.visitMethod(Opcodes.ACC_PUBLIC, "getSecret", "()I", null, null);
			getter.visitInsn(Opcodes.ICONST_0);
			getter.visitInsn(Opcodes.IRETURN);
			getter.visitMaxs(1, 1);
		}, "g/Thing");
		String longName = "a".repeat(60_000);
		Map<String, byte[]> mod = new TreeMap<>();
		for (int c = 0; c < 64; c++) {
			boolean first = c == 0;
			mod.put("m/C" + c + ".class", classWith(cw -> {
				if (!first) return;
				cw.visitField(Opcodes.ACC_PRIVATE, "secret", "I", null, null).visitEnd();
				for (int m = 0; m < 10; m++) {
					MethodVisitor method = cw.visitMethod(Opcodes.ACC_PUBLIC, "m" + m, "()V", null, null);
					for (int i = 0; i < 13_000; i++) {
						method.visitVarInsn(Opcodes.ALOAD, 0);
						method.visitFieldInsn(Opcodes.GETFIELD, "m/C0", longName, "I");
						method.visitInsn(Opcodes.POP);
					}
					method.visitInsn(Opcodes.RETURN);
					method.visitMaxs(1, 1);
				}
			}, "m/C" + c, c == 63 ? "java/lang/Object" : "m/C" + (c + 1)));
		}
		PrivateFieldReads reads = PrivateFieldReads.of(new ClassIndex(Map.of("g/Thing", game)::get), Map.of("g/Thing secret", "getSecret"), Map.of());

		assertEquals(List.of(), assertTimeoutPreemptively(Duration.ofSeconds(10), () -> reads.apply(mod, List.copyOf(mod.keySet()), name -> null)));
	}

	private static byte[] classWith(Consumer<ClassWriter> members, String name) {
		return classWith(members, name, "java/lang/Object");
	}

	private static byte[] classWith(Consumer<ClassWriter> members, String name, String superName) {
		ClassWriter cw = new ClassWriter(0);
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
		members.accept(cw);
		cw.visitEnd();
		return cw.toByteArray();
	}

	/** A setter the mod's class couldn't call as its write calls it, private or static, is no bridge setter: the write stays the field's. */
	@Test
	void aBridgeSetterThatIsntAPublicInstanceMethodLeavesTheWrite() throws Exception {
		for (int access : new int[] {Opcodes.ACC_PRIVATE, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC}) {
			biomeSources(access);
			Map<String, byte[]> mod = new TreeMap<>();
			mod.put("mod/BiomeData.class", write(modClass("mod/BiomeData", "java/lang/Object", MULTI_NOISE, "f_47891_", "Ljava/util/Set;")));
			PrivateFieldReads reads = PrivateFieldReads.of(new ClassIndex(name -> game.get(name)), Map.of(),
					Map.of(BIOME_SOURCE + " f_47891_", "fabricated$get$f_47891_"));
			reads.apply(mod, mod.keySet(), name -> null);
			assertEquals(List.of("read: call " + BIOME_SOURCE + ".fabricated$get$f_47891_()Ljava/util/Set;", "write: put " + MULTI_NOISE + ".f_47891_"),
					calls(mod.get("mod/BiomeData.class")), "setter access " + access);
		}
	}

	@Test
	void aBridgedFieldIsReadAsItIsWithoutTheBridge() throws Exception {
		// As where the in-game mod has no bridge for the field (its mixins unreadable): the read stays the field's.
		brewingMix(false);
		Map<String, byte[]> mod = new TreeMap<>();
		mod.put("mod/Plugin.class", write(modClass("mod/Plugin", "java/lang/Object", MIX, "f_43532_", "Ljava/lang/Object;")));
		assertTrue(reads().isEmpty());
		assertEquals(List.of(), reads().apply(mod, mod.keySet(), name -> null));
	}

	@Test
	void aModsReadOfAFieldThePlatformKeepsPrivateCallsItsGetter() throws Exception {
		gameClass(BIOME, "java/lang/Object", "climateSettings", CLIMATE, "getModifiedClimateSettings");
		Map<String, byte[]> mod = new TreeMap<>();
		mod.put("mod/Seasons.class", write(modClass("mod/Seasons", "java/lang/Object", BIOME, "climateSettings", CLIMATE)));
		mod.put("mod/Unrelated.class", write(modClass("mod/Unrelated", "java/lang/Object", "mod/Other", "climateSettings", CLIMATE)));
		byte[] unrelated = mod.get("mod/Unrelated.class");

		List<String> notes = reads().apply(mod, mod.keySet(), name -> null);

		// The read calls the getter; the write is left as it was, and so is a field of the same name elsewhere.
		assertEquals(List.of("read: call " + BIOME + ".getModifiedClimateSettings()" + CLIMATE, "write: put " + BIOME + ".climateSettings"),
				calls(mod.get("mod/Seasons.class")));
		assertTrue(unrelated == mod.get("mod/Unrelated.class"), "a class reading no such field is left as it is");
		assertEquals(List.of("1 class(es) read net.minecraft.world.level.biome.Biome.climateSettings, which the platform keeps private; they read it"
				+ " through its getModifiedClimateSettings(), as the game's own code does: mod.Seasons"), notes);
	}

	@Test
	void onlyWhereTheGameHasTheGetter() throws Exception {
		// As 26.3 alone replacing Biome.attributes: a field without its getter stays a field the mod can widen.
		gameClass("net/minecraft/world/level/block/FlowerPotBlock", "java/lang/Object", "potted", "Lnet/minecraft/world/level/block/Block;", null);
		Map<String, byte[]> mod = new TreeMap<>();
		mod.put("mod/Pots.class", write(modClass("mod/Pots", "java/lang/Object", "net/minecraft/world/level/block/FlowerPotBlock", "potted",
				"Lnet/minecraft/world/level/block/Block;")));
		assertTrue(reads().isEmpty());
		assertEquals(List.of(), reads().apply(mod, mod.keySet(), name -> null));
	}

	@Test
	void aReadThroughASubclassOrTheModsOwnSubclassIsFound() throws Exception {
		gameClass(STRUCTURE, "java/lang/Object", "settings", SETTINGS, "getModifiedStructureSettings");
		gameClass("net/minecraft/world/level/levelgen/structure/structures/JigsawStructure", STRUCTURE, null, null, null);
		Map<String, byte[]> mod = new TreeMap<>();
		mod.put("mod/A.class", write(modClass("mod/A", "java/lang/Object", "net/minecraft/world/level/levelgen/structure/structures/JigsawStructure",
				"settings", SETTINGS)));
		// The mod's own structure, reading the field it inherits through itself.
		mod.put("mod/MyStructure.class", write(modClass("mod/MyStructure", STRUCTURE, "mod/MyStructure", "settings", SETTINGS)));
		reads().apply(mod, mod.keySet(), name -> null);
		assertEquals("read: call " + STRUCTURE + ".getModifiedStructureSettings()" + SETTINGS, calls(mod.get("mod/A.class")).getFirst());
		assertEquals("read: call " + STRUCTURE + ".getModifiedStructureSettings()" + SETTINGS, calls(mod.get("mod/MyStructure.class")).getFirst());
	}

	@Test
	void aMixinIntoTheFieldsClassIsLeftAlone() throws Exception {
		gameClass(BIOME, "java/lang/Object", "climateSettings", CLIMATE, "getModifiedClimateSettings");
		ClassNode mixin = modClass("mod/mixin/BiomeMixin", "java/lang/Object", BIOME, "climateSettings", CLIMATE);
		AnnotationNode annotation = new AnnotationNode(Annotations.MIXIN);
		annotation.values = new ArrayList<>(List.of("value", new ArrayList<>(List.of(Type.getObjectType(BIOME)))));
		mixin.invisibleAnnotations = new ArrayList<>(List.of(annotation));
		Map<String, byte[]> mod = new TreeMap<>();
		byte[] before = write(mixin);
		mod.put("mod/mixin/BiomeMixin.class", before);
		assertEquals(List.of(), reads().apply(mod, mod.keySet(), name -> null));
		assertTrue(before == mod.get("mod/mixin/BiomeMixin.class"));
	}
}
