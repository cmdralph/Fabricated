package io.github.cmdralph.fabricated.core.mixin;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The state of the mod's that a hook uses and may write, followed into the methods of the mod it calls (HUD-9): a hook
 * moved into a method the game runs must not need what only a hook left in a method nothing runs would have set, nor set
 * what only that one would have undone.
 */
final class HookState extends PreflightPart {
	/** Types a hook can't keep the mod's state in, so reading one is no way of writing it: immutable ones, and the client. */
	private static final Set<String> IMMUTABLE = Set.of("Ljava/lang/String;", "Ljava/lang/Boolean;", "Ljava/lang/Integer;", "Ljava/lang/Long;",
			"Ljava/lang/Float;", "Ljava/lang/Double;", "Lorg/slf4j/Logger;", "Lorg/apache/logging/log4j/Logger;",
			"Lnet/minecraft/resources/ResourceLocation;", "Lnet/minecraft/resources/Identifier;", "Lnet/minecraft/client/Minecraft;");

	/** The mod's fields, by class and name, that code uses and may write, and whether a call of it couldn't be followed. */
	static final class Used {
		private final Set<String> accessed = new HashSet<>();
		private final Set<String> written = new HashSet<>();
		private final Set<String> followed = new HashSet<>();
		private boolean unknown;

		private void record(String field, boolean writes) {
			accessed.add(field);
			if (writes) written.add(field);
		}

		/**
		 * Whether this and {@code other} may share state that one writes: a field both use and either may write, or either
		 * can't be followed where the other has state.
		 */
		boolean shares(Used other) {
			return !Collections.disjoint(accessed, other.written) || !Collections.disjoint(written, other.accessed)
					|| unknown && (other.unknown || !other.accessed.isEmpty()) || other.unknown && !accessed.isEmpty();
		}
	}

	private final Map<String, Optional<ClassNode>> read = new HashMap<>();

	HookState(PreflightClasses classes) {
		super(classes);
	}

	/**
	 * Adds what a method of {@code owner}'s uses, and what the methods it calls do, to {@code used}. {@code mod} names the
	 * mod's classes, among which the implementations of its interfaces and abstract methods are looked for.
	 */
	void follow(ClassNode owner, MethodNode method, Set<String> mod, Used used) {
		if (!used.followed.add(owner.name + "." + method.name + method.desc)) return;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode field) {
				boolean stores = field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC;
				// A constructor filling the object it makes changes nothing another hook had.
				boolean builds = stores && method.name.equals("<init>") && field.owner.equals(owner.name);
				// A reference read only to read a field of it goes nowhere it could be changed.
				field(field.owner, field.name, field.desc, !builds && (stores || mayChange(field.desc) && !leadsOn(field)), used);
			} else if (insn instanceof MethodInsnNode call) {
				call(call.owner, call.name, call.desc, mod, used);
			} else if (insn instanceof InvokeDynamicInsnNode indy) {
				for (Object argument : indy.bsmArgs) {
					if (!(argument instanceof Handle h)) continue;
					if (h.getTag() <= Opcodes.H_PUTSTATIC) {
						field(h.getOwner(), h.getName(), h.getDesc(), true, used);
					} else {
						call(h.getOwner(), h.getName(), h.getDesc(), mod, used);
					}
				}
			}
		}
	}

	private static boolean mayChange(String desc) {
		return (desc.startsWith("L") || desc.startsWith("[")) && !IMMUTABLE.contains(desc);
	}

	/** Whether the value an instruction leaves is next only read a field of. */
	private static boolean leadsOn(AbstractInsnNode insn) {
		AbstractInsnNode next = insn.getNext();
		while (next != null && next.getOpcode() < 0) next = next.getNext();
		return next != null && next.getOpcode() == Opcodes.GETFIELD;
	}

	private ClassNode modClass(String internalName) {
		if (internalName == null) return null;
		return read.computeIfAbsent(internalName, n -> Optional.ofNullable(modClasses.readNode(n, ClassReader.SKIP_FRAMES))).orElse(null);
	}

	/**
	 * Records a use of a field of the mod's: not the game's or Java's, nor one {@code @Shadow} names, nor an enum's constant.
	 * A class that is neither and can't be read may be the mod's too, so its field counts.
	 */
	private void field(String owner, String name, String desc, boolean writes, Used used) {
		ClassNode in = modClass(owner);
		if (in == null) {
			if (owner != null && !owner.startsWith("java/") && !PreflightAsm.isGameClass(owner)) used.record(owner + "." + name, writes);
			return;
		}
		for (FieldNode field : in.fields) {
			if (!field.name.equals(name) || !field.desc.equals(desc)) continue;
			if ((field.access & Opcodes.ACC_ENUM) != 0 || has(field.visibleAnnotations == null ? field.invisibleAnnotations : field.visibleAnnotations,
					MixinNames.SHADOW)) return;
			used.record(in.name + "." + name, writes);
			return;
		}
		field(in.superName, name, desc, writes, used);
		for (String itf : in.interfaces) field(itf, name, desc, writes, used);
	}

	private static boolean has(List<AnnotationNode> annotations, String desc) {
		return Annotations.find(annotations, null, desc) != null;
	}

	/**
	 * Follows a call into the mod's code: the method the class or a superclass of the mod's declares, and for an interface
	 * or an abstract method each implementation the mod has. One of the game's (shadowed, or reached through an accessor or
	 * invoker) is none of the mod's state.
	 */
	private void call(String owner, String name, String desc, Set<String> mod, Used used) {
		ClassNode named = modClass(owner);
		if (named == null) return;
		ClassNode in = named;
		MethodNode callee = null;
		while (in != null && (callee = PreflightAsm.declared(in, name, desc)) == null) in = modClass(in.superName);
		if (callee != null && (Annotations.find(callee, MixinNames.SHADOW) != null || Annotations.find(callee, MixinNames.ACCESSOR) != null
				|| Annotations.find(callee, MixinNames.INVOKER) != null)) return;
		boolean open = (named.access & Opcodes.ACC_INTERFACE) != 0 || callee != null && (callee.access & Opcodes.ACC_ABSTRACT) != 0;
		boolean found = false;
		if (callee != null && (callee.access & Opcodes.ACC_ABSTRACT) == 0) {
			follow(in, callee, mod, used);
			found = true;
		}
		if (!open) return;
		for (String candidate : mod) {
			ClassNode node = modClass(candidate);
			if (node == null || node == named || !extendsOrImplements(node, owner)) continue;
			MethodNode implementation = PreflightAsm.declared(node, name, desc);
			if (implementation != null && (implementation.access & Opcodes.ACC_ABSTRACT) == 0) {
				follow(node, implementation, mod, used);
				found = true;
			}
		}
		if (!found) used.unknown = true;
	}

	private boolean extendsOrImplements(ClassNode node, String type) {
		if (node == null) return false;
		if (type.equals(node.superName) || node.interfaces.contains(type)) return true;
		return extendsOrImplements(modClass(node.superName), type) || node.interfaces.stream().anyMatch(i -> extendsOrImplements(modClass(i), type));
	}
}
