package io.github.cmdralph.fabricated.core.mixin;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;

/**
 * A class mixin's {@code @Shadow} of a field the platform gave another type or replaced, pointed at the bridge
 * Fabricated's in-game mod adds to the field's class for it (CORPUS-123), as a mod's own reads and writes of the field
 * are ({@code PrivateFieldReads}): Forge 43 keeps a biome source's possible biomes as a supplier, where TerraBlender
 * 2.0's mixin shadows, reads and replaces vanilla's set; Forge 43 and 47 keep the particle engine's providers by their
 * type's id, where Friends and Foes' mixin puts its particles' providers into vanilla's map by raw id. Mixin finds no
 * such field, so the mixin was left out (TerraBlender disabled, Friends and Foes' particles missing).
 *
 * <p>The repair drops the shadow and has each of the mixin's reads of the field call the bridge's getter
 * ({@link MixinNames#BRIDGE_GETTER}), and each write its setter ({@link MixinNames#BRIDGE_SETTER}); Mixin merges the
 * mixin's methods into the class the bridge is in, so the calls land there. It is sound because of what a bridge is:
 * its getter gives what vanilla's field holds, as vanilla's type, from the platform's own state, and its setter, where
 * it has one, makes the platform's state hold what it is handed, so that the getter gives that object back. A bridge
 * with a setter is so the field itself, read and written: every read and write of the mixin's means what it meant on
 * vanilla's field, whatever the mixin then does with what it read. A bridge without one may give a stand-in for the
 * platform's value instead (the providers by raw id, a view of Forge's map by id): true to vanilla's field at each use,
 * as its accessors' callers have it (CORPUS-37), but not across a change between two uses (raw ids remapped, which the
 * view's keys follow and vanilla's map's don't). So there, the repair takes only reads whose value is used at once, as
 * the receiver of an element's lookup or change, a count or a membership test, and refuses a mixin that stores what it
 * read, passes it on, returns it or asks it for a view (a key set, an iterator), which could keep it
 * across such a change: Fabric API's registry sync hands the providers to its tracker, which re-keys them by raw id
 * when the ids are remapped, and would re-key the view's keys, which have already followed. A write there has no
 * setter to call, and is refused too. What's refused stays left out, as before, the report saying why ({@link #refusal}).
 */
final class RetypedShadows {
	/** The repair made: the bridge methods the mixin's reads and writes call, and how many of each it changed. */
	record Bridged(String getter, String setter, int reads, int writes) {
	}

	private RetypedShadows() {
	}

	/**
	 * Points the mixin's reads and writes of the shadowed field at the bridge and drops the shadow, where every target
	 * lacks the field as the mixin declares it and has the bridge, and the rule above allows it; returns what it changed,
	 * or null and changes nothing.
	 *
	 * @param name the field's name, as the mixin's refmap resolves it
	 * @param desc the field's descriptor, as the mixin's refmap resolves it
	 */
	static Bridged repair(ClassNode mixin, FieldNode field, String name, String desc, List<ClassNode> targets) {
		Plan plan = plan(mixin, field, name, desc, targets);
		if (plan == null || plan.refused() != null) return null;
		int reads = 0;
		int writes = 0;
		for (MethodNode method : mixin.methods) {
			for (AbstractInsnNode insn : method.instructions.toArray()) {
				if (!isUse(insn, mixin, field)) continue;
				boolean read = insn.getOpcode() == Opcodes.GETFIELD;
				method.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKEVIRTUAL, mixin.name, read ? plan.getter() : plan.setter(),
						read ? "()" + desc : "(" + desc + ")V", false));
				if (read) reads++;
				else writes++;
			}
		}
		mixin.fields.remove(field);
		return new Bridged(plan.getter(), writes > 0 ? plan.setter() : null, reads, writes);
	}

	/**
	 * Why the mixin's shadow of the field isn't pointed at the bridge, where every target lacks the field as the mixin
	 * declares it and has a bridge of it; null where there's no bridge, or the repair would take it.
	 */
	static String refusal(ClassNode mixin, FieldNode field, String name, String desc, List<ClassNode> targets) {
		Plan plan = plan(mixin, field, name, desc, targets);
		return plan == null ? null : plan.refused();
	}

	/** The bridge's methods, and why the repair refuses the mixin, or null where it doesn't; null where there's no bridge. */
	private record Plan(String getter, String setter, String refused) {
	}

	private static Plan plan(ClassNode mixin, FieldNode field, String name, String desc, List<ClassNode> targets) {
		if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || (field.access & Opcodes.ACC_STATIC) != 0 || targets.isEmpty()
				|| Annotations.find(field, MixinNames.SHADOW) == null) {
			return null;
		}
		String getter = MixinNames.BRIDGE_GETTER + name;
		String setter = MixinNames.BRIDGE_SETTER + name;
		boolean settable = true;
		for (ClassNode target : targets) {
			if (target.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(desc))) return null;
			if (!publicInstance(target, getter, "()" + desc)) return null;
			settable &= publicInstance(target, setter, "(" + desc + ")V");
		}
		String bridge = targets.get(0).name.replace('/', '.') + "." + getter;
		if (mixin.nestMembers != null && !mixin.nestMembers.isEmpty()) {
			return new Plan(getter, setter, "the mixin's nested classes " + String.join(", ", mixin.nestMembers).replace('/', '.')
					+ " may use the field too, which Fabricated doesn't follow, so its bridge (" + bridge + ") doesn't serve the shadow");
		}
		for (MethodNode method : mixin.methods) {
			Set<LabelNode> joins = null;
			for (AbstractInsnNode insn : method.instructions) {
				if (!isUse(insn, mixin, field)) continue;
				if (insn.getOpcode() == Opcodes.PUTFIELD) {
					if (!settable) {
						return new Plan(getter, setter, "Fabricated's bridge of it (" + bridge + ") gets what vanilla's field holds and sets nothing, and the"
								+ " mixin writes the field in " + method.name + method.desc);
					}
					continue;
				}
				if (settable) continue;
				if (joins == null) joins = joins(method);
				String escape = escape(insn, joins);
				if (escape != null) {
					return new Plan(getter, setter, "Fabricated's bridge of it (" + bridge + ") gives a stand-in for the platform's value, true to"
							+ " vanilla's field at each use, and the mixin " + escape + " in " + method.name + method.desc + ", which could keep it"
							+ " past a change of what the stand-in follows (the ids it is keyed by)");
				}
			}
		}
		return new Plan(getter, setter, null);
	}

	private static boolean isUse(AbstractInsnNode insn, ClassNode mixin, FieldNode field) {
		return insn instanceof FieldInsnNode f && (f.getOpcode() == Opcodes.GETFIELD || f.getOpcode() == Opcodes.PUTFIELD) && f.owner.equals(mixin.name)
				&& f.name.equals(field.name) && f.desc.equals(field.desc);
	}

	private static boolean publicInstance(ClassNode target, String name, String desc) {
		MethodNode m = PreflightAsm.declared(target, name, desc);
		return m != null && (m.access & Opcodes.ACC_PUBLIC) != 0 && (m.access & Opcodes.ACC_STATIC) == 0;
	}

	/**
	 * What the code does with the value a read puts on the stack, where it doesn't use it at once as the receiver of a
	 * call: followed instruction by instruction, counting the values put above it, up to the one taking it off. Anything
	 * this can't follow (a jump, a label something jumps to, a copy, an instruction whose count of values it doesn't
	 * know) counts as keeping it. Null where a call's receiver is all it is.
	 */
	/**
	 * The calls on a stand-in that use it at once: an element's lookup or change, its count, a membership test. What
	 * they return is an element, a count or an answer, never a view of the stand-in (a key set, its values, an iterator),
	 * which could be kept across a change of what the stand-in follows as the stand-in itself could.
	 */
	private static final Set<String> AT_ONCE = Set.of("get", "getOrDefault", "put", "putIfAbsent", "remove", "replace", "containsKey",
			"containsValue", "contains", "size", "isEmpty", "add");

	private static String escape(AbstractInsnNode read, Set<LabelNode> joins) {
		int above = 0;
		for (AbstractInsnNode insn = read.getNext(); insn != null; insn = insn.getNext()) {
			if (insn.getOpcode() < 0) {
				if (insn instanceof LabelNode label && joins.contains(label)) return "reads it where its code branches";
				continue;
			}
			if (insn instanceof MethodInsnNode call && call.getOpcode() != Opcodes.INVOKESTATIC && call.getOpcode() != Opcodes.INVOKESPECIAL
					&& Type.getArgumentTypes(call.desc).length == above) {
				return AT_ONCE.contains(call.name) ? null : "calls " + call.name + " on what it reads, whose result may be a view of it";
			}
			if (insn.getOpcode() == Opcodes.DUP && above > 0) {
				above++;
				continue;
			}
			int[] effect = effect(insn);
			if (effect == null) return "uses what it reads in a way Fabricated doesn't follow";
			if (effect[0] > above) {
				if (insn instanceof MethodInsnNode call) return "passes what it reads to " + call.owner.replace('/', '.') + "." + call.name;
				if (insn instanceof InvokeDynamicInsnNode) return "captures what it reads in a lambda";
				return insn.getOpcode() == Opcodes.PUTFIELD || insn.getOpcode() == Opcodes.PUTSTATIC ? "stores what it reads in a field"
						: insn.getOpcode() >= Opcodes.ISTORE && insn.getOpcode() <= Opcodes.ASTORE ? "keeps what it reads in a local"
						: "uses what it reads otherwise than as a call's receiver";
			}
			above += effect[1] - effect[0];
		}
		return "uses what it reads in a way Fabricated doesn't follow";
	}

	/** The labels the method's code jumps to, or its exception handlers start at. */
	private static Set<LabelNode> joins(MethodNode method) {
		Set<LabelNode> joins = new HashSet<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof JumpInsnNode jump) joins.add(jump.label);
			else if (insn instanceof TableSwitchInsnNode table) {
				joins.add(table.dflt);
				joins.addAll(table.labels);
			} else if (insn instanceof LookupSwitchInsnNode lookup) {
				joins.add(lookup.dflt);
				joins.addAll(lookup.labels);
			}
		}
		for (TryCatchBlockNode block : method.tryCatchBlocks) joins.add(block.handler);
		return joins;
	}

	/** The values an instruction takes off the stack and puts on it, or null for one whose count this doesn't know. */
	private static int[] effect(AbstractInsnNode insn) {
		int op = insn.getOpcode();
		if (insn instanceof MethodInsnNode call) {
			int args = Type.getArgumentTypes(call.desc).length + (op == Opcodes.INVOKESTATIC ? 0 : 1);
			return new int[] {args, Type.getReturnType(call.desc).getSort() == Type.VOID ? 0 : 1};
		}
		if (insn instanceof InvokeDynamicInsnNode indy) {
			return new int[] {Type.getArgumentTypes(indy.desc).length, Type.getReturnType(indy.desc).getSort() == Type.VOID ? 0 : 1};
		}
		if (insn instanceof MultiANewArrayInsnNode array) return new int[] {array.dims, 1};
		if (op >= Opcodes.ACONST_NULL && op <= Opcodes.ALOAD || op == Opcodes.GETSTATIC || op == Opcodes.NEW) return new int[] {0, 1};
		if (op >= Opcodes.ISTORE && op <= Opcodes.ASTORE || op == Opcodes.POP || op == Opcodes.PUTSTATIC) return new int[] {1, 0};
		if (op >= Opcodes.IALOAD && op <= Opcodes.SALOAD) return new int[] {2, 1};
		if (op >= Opcodes.IASTORE && op <= Opcodes.SASTORE) return new int[] {3, 0};
		if (op >= Opcodes.IADD && op <= Opcodes.DREM || op >= Opcodes.ISHL && op <= Opcodes.LXOR || op >= Opcodes.LCMP && op <= Opcodes.DCMPG) return new int[] {2, 1};
		if (op >= Opcodes.INEG && op <= Opcodes.DNEG || op >= Opcodes.I2L && op <= Opcodes.I2S) return new int[] {1, 1};
		if (op == Opcodes.GETFIELD || op == Opcodes.CHECKCAST || op == Opcodes.INSTANCEOF || op == Opcodes.ARRAYLENGTH || op == Opcodes.NEWARRAY
				|| op == Opcodes.ANEWARRAY) {
			return new int[] {1, 1};
		}
		if (op == Opcodes.PUTFIELD) return new int[] {2, 0};
		if (op == Opcodes.IINC) return new int[] {0, 0};
		return null;
	}
}
