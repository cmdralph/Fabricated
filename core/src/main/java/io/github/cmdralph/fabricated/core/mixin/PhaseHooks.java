package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding.Severity;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * The injectors of one mixin that keep a state together in an object outside it (IRIS-3): each sets one constant through
 * a setter the mod adds to a game class through an interface of its own, and not all the same one. Where one of them is
 * left out, the others go too, so that the field keeps the value the mod gives it where nothing sets it. Iris's
 * {@code fabric.MixinLevelRenderer} sets the particle engine's phase at the head of {@code renderLevel}, before the
 * entities and at its redirect of the engine's {@code render} call, which NeoForge 21.1 replaced; the other two alone left
 * the phase at {@code OPAQUE} while NeoForge drew the particles, so the translucent ones were never drawn.
 * <p>
 * The rule is narrow on purpose, as an injector left out needlessly is lost to the mod:
 * <ul>
 * <li>the setter is a method of an interface in the mod's jar, taking one argument and returning nothing, which a mixin of
 * the same config adds to a game class, and whose code only stores the argument in a field of that mixin;</li>
 * <li>each injector passes it one constant (an enum constant, a number, a string or null) and no other value: one setting
 * two, or restoring what it read, brackets its own work and leaves no state behind;</li>
 * <li>the injectors name a same target method;</li>
 * <li>one of those left out and one of the others pass different values.</li>
 * </ul>
 * Each goes as its own failure would leave it out, as with a shared {@code ThreadLocal} (ITEM-2).
 */
final class PhaseHooks {
	private PhaseHooks() {
	}

	/** What an injector does with one setter: the constant it passes, or null where it passes more than one value. */
	private record Use(String value) {
	}

	/** An injector handler: its method, its annotation, the methods it names, and what it passes each setter. */
	private record Hook(MethodNode handler, AnnotationNode injector, Set<String> targets, Map<String, Use> setters) {
	}

	/**
	 * Leaves out the injectors of the mixin that the findings from {@code from} on leave a setter's value half set by.
	 *
	 * @param mixins   the config's mixins (internal names), among which the one adding the setter is looked for
	 * @param mixin    the mixin with its code, read only where one of its injectors was left out alone
	 * @param modClass a class of the mod's jar with its code, or null when the jar has none of that name
	 * @return whether any was left out
	 */
	static boolean leaveOut(Context ctx, int from, List<String> mixins, Supplier<ClassNode> mixin, Function<String, ClassNode> modClass) {
		Set<String> leftOut = new LinkedHashSet<>();
		for (PreflightFinding f : ctx.out().subList(from, ctx.out().size())) {
			if (f.severity() != Severity.LEFT_OUT || !ctx.mixinDotted().equals(f.mixin())) continue;
			if (f.handler() == null) return false;
			leftOut.add(f.handler());
		}
		if (leftOut.isEmpty()) return false;
		ClassNode code = mixin.get();
		if (code == null) return false;
		Map<String, Hook> hooks = hooks(code, ctx);
		Map<String, String> given = new HashMap<>(); // a setter judged, with the game class it is added to, or null
		Set<String> kept = new HashSet<>();
		boolean added = false;
		ArrayDeque<String> next = new ArrayDeque<>(leftOut);
		while (!next.isEmpty()) {
			String gone = next.pop();
			Hook left = hooks.get(gone);
			if (left == null) continue;
			for (Map.Entry<String, Use> setter : left.setters().entrySet()) {
				String value = setter.getValue().value();
				if (value == null) continue;
				Map<String, String> together = new LinkedHashMap<>();
				hooks.forEach((key, hook) -> {
					Use use = hook.setters().get(setter.getKey());
					if (use == null || use.value() == null || key.equals(gone)) return;
					if (hook.targets().stream().anyMatch(left.targets()::contains)) together.put(key, use.value());
				});
				if (together.values().stream().allMatch(value::equals)) continue;
				if (!given.containsKey(setter.getKey())) {
					given.put(setter.getKey(), gameClassGiven(setter.getKey(), mixins, modClass));
				}
				String target = given.get(setter.getKey());
				if (target == null) continue;
				String name = setter.getKey().substring(0, setter.getKey().indexOf('(')).replace('/', '.');
				for (Map.Entry<String, String> other : together.entrySet()) {
					String key = other.getKey();
					if (leftOut.contains(key) || kept.contains(key)) continue;
					Hook hook = hooks.get(key);
					String why = "they set " + name + ", a setter this mod adds to " + target.replace('/', '.') + ", to constants ("
							+ simple(other.getValue()) + " here, " + simple(value) + " there), so what it holds would be left half set";
					// As ITEM-2: each goes as its own failure would leave it out, under its own require.
					Severity alone = ctx.require(hook.handler(), hook.injector()) <= 0 ? Severity.WARN
							: ctx.stateless().contains(key) || ctx.hasPlugin() || ctx.selfContained() ? Severity.LEFT_OUT : Severity.FAIL;
					if (alone == Severity.FAIL) {
						kept.add(key);
						ctx.info("The injector of " + key + " stays, though that of " + gone + " can't apply and " + why
								+ ": leaving it out would disable the mod (IRIS-3)");
						continue;
					}
					boolean wholeMixin = alone == Severity.LEFT_OUT && !ctx.hasPlugin() && ctx.addsFields() && !ctx.stateGroups().containsKey(key);
					ctx.out().add(new PreflightFinding(Severity.LEFT_OUT, ctx.configName(), ctx.mixinDotted(), "The injector of " + key
							+ " goes with that of " + gone + ", which can't apply: " + why + " (IRIS-3)", "", wholeMixin ? null : key));
					if (wholeMixin) return true;
					added = true;
					leftOut.add(key);
					next.add(key);
				}
			}
		}
		return added;
	}

	/** A constant as the report names it: an enum constant by its name. */
	private static String simple(String value) {
		return value.substring(value.lastIndexOf('#') + 1);
	}

	private static Map<String, Hook> hooks(ClassNode mixin, Context ctx) {
		Map<String, MethodNode> own = new HashMap<>();
		for (MethodNode method : mixin.methods) own.put(method.name + method.desc, method);
		Map<String, Hook> hooks = new LinkedHashMap<>();
		for (MethodNode method : mixin.methods) {
			AnnotationNode injector = Annotations.all(method).stream().filter(a -> PreflightAsm.isInjector(a.desc)).findFirst().orElse(null);
			if (injector == null || !(Annotations.value(injector, "method") instanceof List<?> selectors)) continue;
			Set<String> targets = new HashSet<>();
			for (Object selector : selectors) {
				String name = selector instanceof String raw ? MemberRef.parse(ctx.resolve(raw)).name() : null;
				if (name != null) targets.add(name);
			}
			Map<String, Use> setters = new LinkedHashMap<>();
			collect(mixin.name, own, method, setters, new HashSet<>());
			hooks.put(method.name + method.desc, new Hook(method, injector, targets, setters));
		}
		return hooks;
	}

	/**
	 * What {@code method} passes each one-argument void interface method, itself or through the mixin's own methods, keyed
	 * by owner, name and descriptor.
	 */
	private static void collect(String mixin, Map<String, MethodNode> own, MethodNode method, Map<String, Use> setters, Set<MethodNode> seen) {
		if (method.instructions == null || !seen.add(method)) return;
		Set<LabelNode> jumpedTo = null;
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof MethodInsnNode call)) continue;
			if (call.owner.equals(mixin)) {
				MethodNode callee = own.get(call.name + call.desc);
				if (callee != null) collect(mixin, own, callee, setters, seen);
				continue;
			}
			if (call.getOpcode() != Opcodes.INVOKEINTERFACE || Type.getArgumentTypes(call.desc).length != 1
					|| Type.getReturnType(call.desc).getSort() != Type.VOID) continue;
			if (jumpedTo == null) jumpedTo = jumpTargets(method);
			Use use = new Use(constantBefore(call, jumpedTo));
			setters.merge(call.owner + "." + call.name + call.desc, use,
					(a, b) -> a.value() != null && a.value().equals(b.value()) ? a : new Use(null));
		}
	}

	private static Set<LabelNode> jumpTargets(MethodNode method) {
		Set<LabelNode> targets = new HashSet<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof JumpInsnNode jump) targets.add(jump.label);
			if (insn instanceof TableSwitchInsnNode table) {
				targets.addAll(table.labels);
				targets.add(table.dflt);
			}
			if (insn instanceof LookupSwitchInsnNode lookup) {
				targets.addAll(lookup.labels);
				targets.add(lookup.dflt);
			}
		}
		for (TryCatchBlockNode handler : method.tryCatchBlocks) targets.add(handler.handler);
		return targets;
	}

	/** The constant pushed as the call's argument, or null where the value may be another (computed, or chosen by a branch). */
	private static String constantBefore(MethodInsnNode call, Set<LabelNode> jumpedTo) {
		AbstractInsnNode push = call.getPrevious();
		while (push instanceof LineNumberNode || push instanceof FrameNode || push instanceof LabelNode) {
			if (push instanceof LabelNode label && jumpedTo.contains(label)) return null;
			push = push.getPrevious();
		}
		if (push instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC && field.desc.equals("L" + field.owner + ";")) {
			return field.owner + "#" + field.name;
		}
		if (push instanceof IntInsnNode number && number.getOpcode() != Opcodes.NEWARRAY) return Integer.toString(number.operand);
		if (push instanceof LdcInsnNode ldc) return ldc.cst.toString();
		if (!(push instanceof InsnNode)) return null;
		int opcode = push.getOpcode();
		if (opcode == Opcodes.ACONST_NULL) return "null";
		if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) return Integer.toString(opcode - Opcodes.ICONST_0);
		if (opcode >= Opcodes.LCONST_0 && opcode <= Opcodes.DCONST_1) return Integer.toString(opcode);
		return null;
	}

	/**
	 * The game class a mixin of the config adds the setter {@code key} (owner, name and descriptor) to, where the owner is
	 * an interface of the mod's and the mixin's method only stores its argument in a field of its own, or null.
	 */
	private static String gameClassGiven(String key, List<String> mixins, Function<String, ClassNode> modClass) {
		int dot = key.indexOf('.');
		String owner = key.substring(0, dot);
		ClassNode declared = PreflightAsm.isGameClass(owner) ? null : modClass.apply(owner);
		if (declared == null || (declared.access & Opcodes.ACC_INTERFACE) == 0) return null;
		for (String name : mixins) {
			ClassNode node = modClass.apply(name);
			if (node == null || !node.interfaces.contains(owner)) continue;
			boolean stores = node.methods.stream().anyMatch(m -> key.substring(dot + 1).equals(m.name + m.desc) && storesArgument(node.name, m));
			if (!stores) continue;
			AnnotationNode annotation = Annotations.find(node.invisibleAnnotations, node.visibleAnnotations, Annotations.MIXIN);
			if (annotation == null) continue;
			if (Annotations.value(annotation, "value") instanceof List<?> types) {
				for (Object type : types) {
					if (type instanceof Type t && PreflightAsm.isGameClass(t.getInternalName())) return t.getInternalName();
				}
			}
			if (Annotations.value(annotation, "targets") instanceof List<?> targets) {
				for (Object target : targets) {
					String internal = String.valueOf(target).replace('.', '/');
					if (PreflightAsm.isGameClass(internal)) return internal;
				}
			}
		}
		return null;
	}

	/** Whether the method's code is {@code this.field = argument} and nothing else. */
	private static boolean storesArgument(String mixin, MethodNode method) {
		if (method.instructions == null) return false;
		AbstractInsnNode[] code = Arrays.stream(method.instructions.toArray())
				.filter(i -> i.getOpcode() >= 0 && i.getOpcode() != Opcodes.CHECKCAST).toArray(AbstractInsnNode[]::new);
		return code.length == 4 && code[0] instanceof VarInsnNode self && self.var == 0 && code[1] instanceof VarInsnNode argument && argument.var == 1
				&& code[2] instanceof FieldInsnNode store && store.getOpcode() == Opcodes.PUTFIELD && store.owner.equals(mixin)
				&& code[3].getOpcode() == Opcodes.RETURN;
	}
}
