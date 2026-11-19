package io.github.cmdralph.fabricated.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricated.core.testutil.BytesClassLoader;

/**
 * The vanilla methods Fabricated's mixins restore, opened once Mixin has merged them (CORPUS-117): a Fabric mod's class
 * calling one directly, as Fabric API 0.77's transitive access widener lets every mod call {@code ItemProperties}'
 * overloads taking a clamped property function, links, which it didn't while the method kept the private access its
 * mixin must declare. Run on the JVM, which checks the call's access as it links it.
 */
class RestoredMethodsTest {
	private static final String OWNER = "test/Properties";
	private static final String CALLER = "test/Caller";
	private static final String FABRICATED_MIXIN = "io.github.cmdralph.fabricated.forge.mixin.PropertiesMixin";

	@Test
	void aRestoredMethodFabricatedsMixinMergedIsPublicSoAnotherClassCallsIt() throws Exception {
		ClassNode properties = properties();
		List<String> opened = RestoredMethods.open(properties);

		ClassLoader loader = new BytesClassLoader(Map.of(OWNER, bytes(properties), CALLER, bytes(caller())));
		Class<?> owner = loader.loadClass("test.Properties");
		assertEquals(42, loader.loadClass("test.Caller").getMethod("call", int.class).invoke(null, 41), "the direct call links and runs");
		assertEquals(List.of("m_1_(I)I", "m_4_(I)I"), opened, "Fabricated's restored methods, static and instance");
		assertEquals(List.of(), RestoredMethods.open(properties), "once");

		int restoredStatic = owner.getDeclaredMethod("m_1_", int.class).getModifiers();
		assertTrue(Modifier.isPublic(restoredStatic) && Modifier.isStatic(restoredStatic));
		int restoredInstance = owner.getDeclaredMethod("m_4_", int.class).getModifiers();
		assertTrue(Modifier.isPublic(restoredInstance) && Modifier.isFinal(restoredInstance), "a private instance method stays unoverridable, as Fabric's widener keeps it");
		assertTrue(Modifier.isPrivate(owner.getDeclaredMethod("m_2_", int.class).getModifiers()), "the game's own private method keeps its access");
		assertTrue(Modifier.isPrivate(owner.getDeclaredMethod("m_3_", int.class).getModifiers()), "another mod's merged method keeps its access");
		assertTrue(Modifier.isPrivate(owner.getDeclaredMethod("fabricated$helper", int.class).getModifiers()), "a method of Fabricated's own name keeps its access");
	}

	/**
	 * {@code Properties} with a private static {@code m_1_} and a private instance {@code m_4_} Fabricated's mixin merged
	 * (each adding one to its argument), the game's own private {@code m_2_}, another mod's merged {@code m_3_} and
	 * Fabricated's merged {@code fabricated$helper}, all private.
	 */
	private static ClassNode properties() {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, OWNER, null, "java/lang/Object", null);
		MethodNode init = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		init.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		init.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
		init.instructions.add(new InsnNode(Opcodes.RETURN));
		init.maxStack = 1;
		init.maxLocals = 1;
		node.methods.add(init);
		node.methods.add(addOne(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "m_1_", FABRICATED_MIXIN));
		node.methods.add(addOne(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "m_2_", null));
		node.methods.add(addOne(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "m_3_", "com.example.mod.mixin.PropertiesMixin"));
		node.methods.add(addOne(Opcodes.ACC_PRIVATE, "m_4_", FABRICATED_MIXIN));
		node.methods.add(addOne(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "fabricated$helper", FABRICATED_MIXIN));
		return node;
	}

	/** {@code int name(int x) { return x + 1; }}, with Mixin's mark of a method {@code mixin} merged (none for null). */
	private static MethodNode addOne(int access, String name, String mixin) {
		MethodNode method = new MethodNode(access, name, "(I)I", null, null);
		int x = (access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		method.instructions.add(new VarInsnNode(Opcodes.ILOAD, x));
		method.instructions.add(new InsnNode(Opcodes.ICONST_1));
		method.instructions.add(new InsnNode(Opcodes.IADD));
		method.instructions.add(new InsnNode(Opcodes.IRETURN));
		method.maxStack = 2;
		method.maxLocals = x + 1;
		if (mixin != null) {
			AnnotationNode mark = new AnnotationNode(MixinNames.MIXIN_MERGED);
			mark.values = new ArrayList<>(List.of("mixin", mixin, "priority", 500));
			method.visibleAnnotations = new ArrayList<>(List.of(mark));
		}
		return method;
	}

	/** {@code Caller.call(int x)}: {@code Properties.m_1_(x)}, a Fabric mod's own call of the restored method. */
	private static ClassNode caller() {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, CALLER, null, "java/lang/Object", null);
		MethodNode call = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call", "(I)I", null, null);
		call.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
		call.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, OWNER, "m_1_", "(I)I", false));
		call.instructions.add(new InsnNode(Opcodes.IRETURN));
		call.maxStack = 1;
		call.maxLocals = 1;
		node.methods.add(call);
		return node;
	}

	private static byte[] bytes(ClassNode node) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}
}
