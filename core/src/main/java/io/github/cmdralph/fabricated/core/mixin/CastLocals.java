package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;

import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Where the value vanilla keeps in a local is, at an injection point, only in a local of the platform's method that holds
 * it cast to a subtype (LOCAL-6): a build recompiled from decompiled code tests {@code foo() instanceof C c} on the value
 * itself, where vanilla's keeps it in a local of its type too, and reuses its slot.
 *
 * <p>The value is vanilla's local's there when the local's table entry there follows a store straight from a call each
 * method makes once, on parameters neither stores into, and every path of vanilla's method to the point goes through
 * that store with no other into the local's slot since; when the platform's method stores the call's result, casts it
 * from that slot before anything else is stored there, and keeps the cast in a local; and when every path to the
 * injection point goes through that cast, with no other store into the cast's local since. A new result of the call
 * needs no check of its own: a path taking one round the cast would let the first result round it too.
 */
final class CastLocals {
	private CastLocals() {
	}

	/**
	 * The subtype of {@code type} whose local, the only one of it at every one of {@code points}, holds the value vanilla's
	 * local of {@code type} holds at every one of {@code vanillaPoints}; null where that can't be shown, or the platform's
	 * method has a local of {@code type} of its own there, which the mod's {@code @Local} takes.
	 *
	 * @param patched the platform's method, read with its frames
	 * @param points  the instructions of {@code patched} the injector applies at
	 */
	static Type heldAs(MethodNode vanilla, List<Integer> vanillaPoints, ClassNode owner, MethodNode patched, List<Integer> points,
			Type type, PreflightClasses classes) {
		if (patched.localVariables.stream().anyMatch(lv -> lv.desc.equals(type.getDescriptor()))
				|| List.of(Type.getArgumentTypes(patched.desc)).contains(type)) return null;
		MethodInsnNode call = vanillasCall(vanilla, vanillaPoints, type);
		if (call == null) return null;
		int made = onlyCall(patched, call);
		if (made < 0 || !operandsMatch(vanilla, vanilla.instructions.indexOf(call), patched, made)) return null;
		Set<LabelNode> targets = jumpTargets(patched);
		int store = next(patched, made, targets);
		if (store < 0 || patched.instructions.get(store).getOpcode() != Opcodes.ASTORE) return null;
		int slot = ((VarInsnNode) patched.instructions.get(store)).var;
		GeneratedLocals generated = new GeneratedLocals(owner, patched, classes::info);
		// Where Mixin finds the value itself, in a slot the table doesn't name, the hook applies as it is.
		for (int point : points) {
			if (MixinPreflight.localsOfTypeAt(type, point, generated) != 0) return null;
		}
		for (int i = 0; i < patched.instructions.size(); i++) {
			if (!(patched.instructions.get(i) instanceof TypeInsnNode cast) || cast.getOpcode() != Opcodes.CHECKCAST) continue;
			Type held = Type.getObjectType(cast.desc);
			if (!classes.isSubtype(cast.desc, type.getInternalName())) continue;
			int load = previous(patched, i, targets);
			int kept = next(patched, i, targets);
			if (load < 0 || kept < 0 || !(patched.instructions.get(load) instanceof VarInsnNode from) || from.getOpcode() != Opcodes.ALOAD
					|| from.var != slot || patched.instructions.get(kept).getOpcode() != Opcodes.ASTORE) continue;
			int local = ((VarInsnNode) patched.instructions.get(kept)).var;
			if (!everyPath(patched, load, store, at -> stores(patched.instructions.get(at), slot))) continue;
			boolean at = true;
			for (int point : points) {
				at &= onlyLocalAt(patched, point, held.getDescriptor()) == local
						&& MixinPreflight.tableLocalAt(held, -1, point, classes.keepsLocalsPastScope, generated) == 1
						&& everyPath(patched, point, kept, other -> stores(patched.instructions.get(other), local));
			}
			if (at) return held;
		}
		return null;
	}

	/**
	 * The call whose result vanilla stores, once, into the only local of {@code type} in scope at every point, the same one
	 * at each; null otherwise.
	 */
	private static MethodInsnNode vanillasCall(MethodNode vanilla, List<Integer> points, Type type) {
		if (vanilla.localVariables == null) return null;
		LocalVariableNode local = null;
		for (int point : points) {
			List<LocalVariableNode> here = vanilla.localVariables.stream()
					.filter(lv -> lv.desc.equals(type.getDescriptor()) && PreflightAsm.inScope(vanilla, lv, point)).toList();
			if (here.size() != 1 || local != null && local != here.get(0)) return null;
			local = here.get(0);
		}
		if (local == null) return null;
		int slot = local.index;
		int store = LocalRepairs.storeBefore(vanilla, local);
		if (store < 0 || !(vanilla.instructions.get(store) instanceof VarInsnNode var) || var.getOpcode() != Opcodes.ASTORE || var.var != slot) return null;
		for (int point : points) {
			// Another branch may have stored the local, its range in the table ending before the point's starts.
			if (!everyPath(vanilla, point, store, at -> stores(vanilla.instructions.get(at), slot))) return null;
		}
		int made = previous(vanilla, store, jumpTargets(vanilla));
		if (made < 0 || !(vanilla.instructions.get(made) instanceof MethodInsnNode call)) return null;
		return onlyCall(vanilla, call) == made ? call : null;
	}

	/** Where the method makes the call, when it makes it exactly once; -1 otherwise. */
	private static int onlyCall(MethodNode method, MethodInsnNode call) {
		int found = -1;
		for (int i = 0; i < method.instructions.size(); i++) {
			if (!(method.instructions.get(i) instanceof MethodInsnNode other) || other.getOpcode() != call.getOpcode()
					|| !other.owner.equals(call.owner) || !other.name.equals(call.name) || !other.desc.equals(call.desc)) continue;
			if (found >= 0) return -1;
			found = i;
		}
		return found;
	}

	/**
	 * Whether both calls take what they take from the same parameters, loaded right before them, which neither method
	 * stores into: the same values, then, in both.
	 */
	private static boolean operandsMatch(MethodNode vanilla, int vanillaCall, MethodNode patched, int patchedCall) {
		MethodInsnNode call = (MethodInsnNode) patched.instructions.get(patchedCall);
		int operands = Type.getArgumentTypes(call.desc).length + (call.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1);
		Set<LabelNode> vanillaTargets = jumpTargets(vanilla);
		Set<LabelNode> patchedTargets = jumpTargets(patched);
		for (int i = 0; i < operands; i++) {
			vanillaCall = previous(vanilla, vanillaCall, vanillaTargets);
			patchedCall = previous(patched, patchedCall, patchedTargets);
			if (vanillaCall < 0 || patchedCall < 0 || !(vanilla.instructions.get(vanillaCall) instanceof VarInsnNode a)
					|| !(patched.instructions.get(patchedCall) instanceof VarInsnNode b) || a.var != b.var
					|| !unchangedParameter(vanilla, a.var) || !unchangedParameter(patched, b.var)) return false;
		}
		return true;
	}

	/** Whether nothing stores into the slot: one loaded all the same is a parameter's, or {@code this}. */
	private static boolean unchangedParameter(MethodNode method, int slot) {
		for (AbstractInsnNode insn : method.instructions) {
			if (stores(insn, slot)) return false;
		}
		return true;
	}

	/** Whether the instruction stores into the slot: a store to it, an increment, or a long or double that covers it. */
	private static boolean stores(AbstractInsnNode insn, int slot) {
		if (insn instanceof IincInsnNode inc) return inc.var == slot;
		if (!(insn instanceof VarInsnNode var) || var.getOpcode() < Opcodes.ISTORE) return false;
		return var.var == slot || var.var == slot - 1 && (var.getOpcode() == Opcodes.LSTORE || var.getOpcode() == Opcodes.DSTORE);
	}

	/** The slot of the only local of the type the table has in scope at the instruction; -1 for none or several. */
	private static int onlyLocalAt(MethodNode method, int index, String desc) {
		int found = -1;
		for (LocalVariableNode lv : method.localVariables) {
			if (!lv.desc.equals(desc) || !PreflightAsm.inScope(method, lv, index)) continue;
			if (found >= 0 && found != lv.index) return -1;
			found = lv.index;
		}
		return found;
	}

	/** The instruction right after this one; -1 where there is none or a jump can land between them. */
	private static int next(MethodNode method, int index, Set<LabelNode> targets) {
		for (AbstractInsnNode insn = method.instructions.get(index).getNext(); insn != null; insn = insn.getNext()) {
			if (insn.getOpcode() >= 0) return method.instructions.indexOf(insn);
			if (targets.contains(insn)) return -1;
		}
		return -1;
	}

	/** The instruction right before this one; -1 where there is none or a jump can land between them. */
	private static int previous(MethodNode method, int index, Set<LabelNode> targets) {
		for (AbstractInsnNode insn = method.instructions.get(index); insn.getPrevious() != null; insn = insn.getPrevious()) {
			if (targets.contains(insn)) return -1;
			AbstractInsnNode before = insn.getPrevious();
			if (before.getOpcode() >= 0) return method.instructions.indexOf(before);
			if (!(before instanceof LabelNode || before instanceof LineNumberNode)) return -1;
		}
		return -1;
	}

	private static Set<LabelNode> jumpTargets(MethodNode method) {
		Set<LabelNode> targets = new HashSet<>();
		for (AbstractInsnNode insn : method.instructions) targets.addAll(jumps(insn));
		for (TryCatchBlockNode block : method.tryCatchBlocks) targets.add(block.handler);
		return targets;
	}

	private static List<LabelNode> jumps(AbstractInsnNode insn) {
		if (insn instanceof JumpInsnNode jump) return List.of(jump.label);
		List<LabelNode> labels = new ArrayList<>();
		if (insn instanceof TableSwitchInsnNode table) {
			labels.addAll(table.labels);
			labels.add(table.dflt);
		} else if (insn instanceof LookupSwitchInsnNode lookup) {
			labels.addAll(lookup.labels);
			labels.add(lookup.dflt);
		}
		return labels;
	}

	/**
	 * Whether every path from the method's start to the instruction at {@code target} goes through the one at {@code set},
	 * with no instruction {@code undoes} names since, the one at {@code set} apart; a handler is reached from each
	 * instruction of its block, as that instruction found things.
	 */
	private static boolean everyPath(MethodNode method, int target, int set, IntPredicate undoes) {
		boolean[][] seen = new boolean[2][method.instructions.size()];
		Deque<int[]> queue = new ArrayDeque<>();
		queue.add(new int[] {0, 0});
		while (!queue.isEmpty()) {
			int[] state = queue.pop();
			int at = state[0], done = state[1];
			if (at >= method.instructions.size() || seen[done][at]) continue;
			seen[done][at] = true;
			if (at == target && done == 0) return false;
			for (TryCatchBlockNode block : method.tryCatchBlocks) {
				if (at >= method.instructions.indexOf(block.start) && at < method.instructions.indexOf(block.end)) {
					queue.add(new int[] {method.instructions.indexOf(block.handler), done});
				}
			}
			AbstractInsnNode insn = method.instructions.get(at);
			int after = at == set ? 1 : undoes.test(at) ? 0 : done;
			for (LabelNode label : jumps(insn)) queue.add(new int[] {method.instructions.indexOf(label), after});
			int opcode = insn.getOpcode();
			boolean ends = opcode == Opcodes.GOTO || opcode == Opcodes.ATHROW || opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN
					|| insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode;
			if (!ends) queue.add(new int[] {at + 1, after});
		}
		return true;
	}

	/**
	 * Gives the handler's parameter at {@code index} the type {@code held}, a subtype of the one it has, so its
	 * {@code @Local} takes the local of that type; false, changing nothing, where the handler stores into the parameter,
	 * the mixin itself calls the handler or has a method of the new descriptor already, or another class of the mod names
	 * the mixin, which may call the handler as compiled.
	 */
	static boolean retype(MethodNode handler, int index, Type held, Context ctx, PreflightClasses classes) {
		Type[] params = Type.getArgumentTypes(handler.desc);
		int slot = HandlerBridges.slotOf(handler, List.of(params), index);
		for (AbstractInsnNode insn : handler.instructions) {
			if (stores(insn, slot)) return false;
		}
		params[index] = held;
		String desc = Type.getMethodDescriptor(Type.getReturnType(handler.desc), params);
		ClassNode mixin = classes.modClasses.readNode(ctx.mixinDotted().replace('.', '/'), 0);
		if (mixin == null || classes.classNaming(mixin.name) != null) return false;
		for (MethodNode method : mixin.methods) {
			if (method.name.equals(handler.name) && method.desc.equals(desc)) return false;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call && call.owner.equals(mixin.name) && call.name.equals(handler.name)
						&& call.desc.equals(handler.desc)) return false;
				if (insn instanceof InvokeDynamicInsnNode dynamic) {
					for (Object argument : dynamic.bsmArgs) {
						if (argument instanceof Handle h && h.getOwner().equals(mixin.name) && h.getName().equals(handler.name)
								&& h.getDesc().equals(handler.desc)) return false;
					}
				}
			}
		}
		handler.desc = desc;
		if (handler.localVariables != null) {
			for (LocalVariableNode lv : handler.localVariables) {
				if (lv.index == slot) lv.desc = held.getDescriptor();
			}
		}
		return true;
	}
}
