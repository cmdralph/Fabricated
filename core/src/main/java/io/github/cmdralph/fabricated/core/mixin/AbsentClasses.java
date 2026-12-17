package io.github.cmdralph.fabricated.core.mixin;

import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricated.core.bytecode.LinkageChecker;

/**
 * The classes a mixin's members name, and what stands in for one that isn't there (CORPUS-132). A Fabric mod's mixin
 * may use a class of an optional mod behind a check that the mod is installed, as code using Iris' API does.
 * SpongePowered's Mixin, which Forge runs, and Fabric's before 0.17.0, which NeoForge 21.1 and 21.11 run, look up
 * the owner of every field and method the mixin's code names as they merge it into its target ({@code
 * MixinPreProcessorStandard.transformField} and {@code transformMethod}), and for a mixin that has nested classes,
 * extends a mixin, or goes into a class with a superclass mixins target, the types in its descriptors too ({@code
 * MixinTargetContext.transformDescriptor}), and stop the game on a class they can't find; from 0.17.0 Fabric's looks
 * up mixins alone. Fabricated's Mixin extension ({@code AbsentClassMetadata}, in the in-game mod) gives Mixin a
 * {@link #placeholder} of each such class before it merges the mixin. Only Mixin's own metadata has it: no class
 * loader finds the class, so a mod looking for it still finds none, and code naming it fails as on Fabric if it
 * runs.
 *
 * <p>The platforms' class writers (ModLauncher's and FML's {@code TransformerClassWriter}) look the class up once
 * more, where a local or a stack entry holds a value of it, or of a class extending or implementing it, on one path
 * and something else on another, and stop the game where Fabric's Mixin, finding none, calls what the two have in
 * common an {@code Object}. The extension has the writer know the class as one extending {@code Object}, which gives
 * the same. One case is left: where an absent interface's value meets that of a class implementing it, the writer
 * names the interface, and the JVM looks it up as it loads the class.
 */
public final class AbsentClasses {
	private AbsentClasses() {
	}

	/**
	 * The classes (internal names, sorted) the running Mixin may look up as it merges the mixin, and the class writer as it
	 * writes it: the owners of the fields and methods its code and its lambdas name, and the types of its fields', methods'
	 * and code's descriptors, casts, checks, allocations, class constants and caught exceptions; an array's element
	 * class. Its debug tables aren't read (LVT-1 is theirs), nor its annotations and generic signatures, which Mixin looks up
	 * no class of.
	 */
	public static Set<String> namedBy(ClassNode mixin) {
		Set<String> names = new TreeSet<>();
		for (FieldNode field : mixin.fields) add(Type.getType(field.desc), names);
		for (MethodNode method : mixin.methods) {
			add(Type.getMethodType(method.desc), names);
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode field) {
					member(field.owner, field.desc, names);
				} else if (insn instanceof MethodInsnNode call) {
					member(call.owner, call.desc, names);
				} else if (insn instanceof TypeInsnNode type) {
					add(Type.getObjectType(type.desc), names);
				} else if (insn instanceof MultiANewArrayInsnNode array) {
					add(Type.getType(array.desc), names);
				} else if (insn instanceof LdcInsnNode ldc) {
					constant(ldc.cst, names);
				} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
					add(Type.getType(dynamic.desc), names);
					constant(dynamic.bsm, names);
					for (Object argument : dynamic.bsmArgs) constant(argument, names);
				}
			}
			for (TryCatchBlockNode caught : method.tryCatchBlocks) {
				if (caught.type != null) names.add(caught.type);
			}
		}
		return names;
	}

	/** What Mixin's metadata is made from for a class that isn't there: a public class of that name, extending Object, with no members. */
	public static ClassNode placeholder(String internalName) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, internalName, null, "java/lang/Object", null);
		return node;
	}

	/**
	 * Whether Fabric has the class where the running platform may not: one of the game (but for its client's on a
	 * dedicated server, which lacks them on Fabric too), its libraries from Mojang, Fabric Loader or Fabric API. A mixin
	 * naming one that isn't there needs what the platform lacks, so a Mixin that looks it up stops on it as before, and
	 * Fabricated leaves that mixin out from the next launch on (APPLY-1). Were it applied, its code would fail each time
	 * it runs.
	 */
	public static boolean onFabric(String internalName, boolean clientSide) {
		return internalName.startsWith("net/fabricmc/") || (internalName.startsWith("net/minecraft/") || internalName.startsWith("com/mojang/"))
				&& (clientSide || !LinkageChecker.isClientName(internalName));
	}

	private static void member(String owner, String desc, Set<String> names) {
		add(Type.getObjectType(owner), names);
		add(Type.getType(desc), names);
	}

	private static void constant(Object value, Set<String> names) {
		if (value instanceof Type type) {
			add(type, names);
		} else if (value instanceof Handle handle) {
			member(handle.getOwner(), handle.getDesc(), names);
		} else if (value instanceof ConstantDynamic dynamic) {
			add(Type.getType(dynamic.getDescriptor()), names);
			constant(dynamic.getBootstrapMethod(), names);
			for (int i = 0; i < dynamic.getBootstrapMethodArgumentCount(); i++) constant(dynamic.getBootstrapMethodArgument(i), names);
		}
	}

	private static void add(Type type, Set<String> names) {
		switch (type.getSort()) {
			case Type.METHOD -> {
				add(type.getReturnType(), names);
				for (Type argument : type.getArgumentTypes()) add(argument, names);
			}
			case Type.ARRAY -> add(type.getElementType(), names);
			case Type.OBJECT -> names.add(type.getInternalName());
			default -> {
			}
		}
	}
}
