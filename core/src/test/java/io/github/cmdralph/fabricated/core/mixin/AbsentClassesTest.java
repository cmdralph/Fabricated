package io.github.cmdralph.fabricated.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;

/** CORPUS-132: the classes of a mixin Mixin and the class writer may look up, and the stand-in for one that isn't there. */
class AbsentClassesTest {
	private static final String MIXIN = "mod/mixin/PipelineMixin";

	private static ClassNode mixin(AbstractInsnNode... code) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_ABSTRACT, MIXIN, null, "java/lang/Object", null);
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "handler", "()V", null, null);
		for (AbstractInsnNode insn : code) method.instructions.add(insn);
		node.methods.add(method);
		return node;
	}

	private static Set<String> named(AbstractInsnNode... code) {
		return AbsentClasses.namedBy(mixin(code));
	}

	@Test
	void theOwnersOfTheFieldsAndMethodsItsCodeNames() {
		// As in the advanced corpus clients on Forge 65 and 66: a field of Iris' API, read behind a check that Iris is installed.
		assertEquals(Set.of("net/irisshaders/iris/api/v0/IrisProgram"), named(new FieldInsnNode(Opcodes.GETSTATIC,
				"net/irisshaders/iris/api/v0/IrisProgram", "BASIC", "Lnet/irisshaders/iris/api/v0/IrisProgram;")));
		assertEquals(Set.of("opt/Api"), named(new FieldInsnNode(Opcodes.PUTFIELD, "opt/Api", "uses", "I")));
		assertEquals(Set.of("opt/Api", "opt/Holder"), named(new FieldInsnNode(Opcodes.GETSTATIC, "opt/Holder", "api", "Lopt/Api;")));
		for (int opcode : new int[] {Opcodes.INVOKESTATIC, Opcodes.INVOKEVIRTUAL, Opcodes.INVOKESPECIAL, Opcodes.INVOKEINTERFACE}) {
			assertEquals(Set.of("opt/Api", "opt/Argument", "opt/Result"), named(new MethodInsnNode(opcode, "opt/Api", "use",
					"(I[Lopt/Argument;)Lopt/Result;", opcode == Opcodes.INVOKEINTERFACE)));
		}
	}

	@Test
	void theTypesItsCodeNames() {
		assertEquals(Set.of("opt/Cast"), named(new TypeInsnNode(Opcodes.CHECKCAST, "opt/Cast")));
		assertEquals(Set.of("opt/Cast"), named(new TypeInsnNode(Opcodes.INSTANCEOF, "[[Lopt/Cast;")));
		assertEquals(Set.of("opt/Made"), named(new TypeInsnNode(Opcodes.ANEWARRAY, "opt/Made")));
		assertEquals(Set.of("opt/Made"), named(new MultiANewArrayInsnNode("[[Lopt/Made;", 2)));
		assertEquals(Set.of("opt/Constant"), named(new LdcInsnNode(Type.getObjectType("opt/Constant"))));
		assertEquals(Set.of("opt/Argument", "opt/Result"), named(new LdcInsnNode(Type.getMethodType("(Lopt/Argument;)Lopt/Result;"))));
	}

	@Test
	void theTypesAndMethodsItsLambdasName() {
		Handle metafactory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory", "()V", false);
		Handle reference = new Handle(Opcodes.H_INVOKEVIRTUAL, "opt/Api", "describe", "()Lopt/Text;", false);
		assertEquals(Set.of("java/lang/invoke/LambdaMetafactory", "java/util/function/Function", "opt/Api", "opt/Captured", "opt/Text"),
				named(new InvokeDynamicInsnNode("apply", "(Lopt/Captured;)Ljava/util/function/Function;", metafactory,
						Type.getMethodType("(Lopt/Api;)V"), reference)));
		assertEquals(Set.of("opt/Api", "opt/Argument", "opt/Constant", "opt/Text"), named(new LdcInsnNode(
				new ConstantDynamic("c", "Lopt/Constant;", reference, 1, Type.getObjectType("opt/Argument")))));
	}

	@Test
	void theExceptionsItsCodeCatches() {
		ClassNode node = mixin(new InsnNode(Opcodes.RETURN));
		LabelNode start = new LabelNode(), end = new LabelNode();
		node.methods.get(0).tryCatchBlocks.add(new TryCatchBlockNode(start, end, end, "opt/Failure"));
		node.methods.get(0).tryCatchBlocks.add(new TryCatchBlockNode(start, end, end, null)); // a finally
		assertEquals(Set.of("opt/Failure"), AbsentClasses.namedBy(node));
	}

	@Test
	void whatFabricHasIsNoOptionalMods() {
		for (String lacking : List.of("net/minecraft/class_1", "net/minecraft/client/Gone", "com/mojang/blaze3d/Gone",
				"net/fabricmc/loader/impl/Gone", "net/fabricmc/fabric/api/Gone")) {
			assertTrue(AbsentClasses.onFabric(lacking, true), lacking);
		}
		for (String optional : List.of("net/irisshaders/iris/api/v0/IrisProgram", "net/minecraftforge/Gone", "com/mojangles/Api")) {
			assertFalse(AbsentClasses.onFabric(optional, true), optional);
		}
		// Fabric's dedicated server has no client classes either; those Intermediary's names are left of are the client's (LINK-1).
		for (String clients : List.of("net/minecraft/client/Minecraft", "com/mojang/blaze3d/vertex/PoseStack", "net/minecraft/class_310")) {
			assertFalse(AbsentClasses.onFabric(clients, false), clients);
		}
		assertTrue(AbsentClasses.onFabric("net/minecraft/world/Gone", false));
		assertTrue(AbsentClasses.onFabric("com/mojang/brigadier/Gone", false));
		assertTrue(AbsentClasses.onFabric("net/fabricmc/loader/impl/Gone", false));
	}

	@Test
	void theTypesOfItsOwnMembers() {
		ClassNode node = mixin(new InsnNode(Opcodes.RETURN));
		node.fields.add(new FieldNode(0, "programs", "[Lopt/Field;", null, null));
		node.fields.add(new FieldNode(0, "count", "[I", null, null));
		node.methods.add(new MethodNode(Opcodes.ACC_ABSTRACT, "shadow", "(JLopt/Argument;)Lopt/Result;", null, null));
		assertEquals(Set.of("opt/Argument", "opt/Field", "opt/Result"), AbsentClasses.namedBy(node));
	}

	@Test
	void notWhatMixinLooksUpNothingOf() {
		ClassNode node = mixin(new LdcInsnNode("opt/NotAClass"), new LdcInsnNode(1L), new InsnNode(Opcodes.RETURN));
		MethodNode method = node.methods.get(0);
		LabelNode start = new LabelNode(), end = new LabelNode();
		method.instructions.insert(start);
		method.instructions.add(end);
		method.localVariables = new ArrayList<>(List.of(new LocalVariableNode("local", "Lopt/Local;", null, start, end, 0)));
		method.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode("Lopt/Annotation;")));
		method.signature = "()Lopt/Generic;";
		method.exceptions = new ArrayList<>(List.of("opt/Thrown"));
		assertEquals(Set.of(), AbsentClasses.namedBy(node));
	}

	@Test
	void itsStandInIsAPlainClassOfThatName() {
		ClassWriter writer = new ClassWriter(0);
		AbsentClasses.placeholder("opt/Api").accept(writer);
		ClassReader read = new ClassReader(writer.toByteArray());
		assertEquals("opt/Api", read.getClassName());
		assertEquals("java/lang/Object", read.getSuperName());
		assertTrue((read.getAccess() & Opcodes.ACC_PUBLIC) != 0 && (read.getAccess() & Opcodes.ACC_INTERFACE) == 0);
	}
}
