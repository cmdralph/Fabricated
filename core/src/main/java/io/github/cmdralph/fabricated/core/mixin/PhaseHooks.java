package io.github.cmdralph.fabricated.core.mixin;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.mixin.InjectionPoints.Range;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding.Severity;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * The injectors of one mixin that set a state in an object outside it, one constant after another, where the one that set
 * it last is left out (IRIS-3): without it the method would end with the state vanilla's code left changed again. Iris's
 * {@code fabric.MixinLevelRenderer} sets the particle engine's phase at the head of {@code renderLevel}, before the
 * entities and at its redirect of the engine's {@code render} call, which NeoForge 21.1 replaced; the other two alone left
 * the phase at {@code OPAQUE} while NeoForge drew the particles, so the translucent ones were never drawn. The others go
 * too, so that the field keeps the value the mod gives it where nothing sets it.
 * <p>
 * An injector left out needlessly is lost to the mod, so all of this must hold, and otherwise nothing changes:
 * <ul>
 * <li>the setter is a method of an interface in the mod's jar, taking one argument and returning nothing, which a mixin of
 * the same config adds to a game class, and whose code only stores the argument in a field of that mixin;</li>
 * <li>in vanilla's code the points of the one left out come after those of every other injector of the mixin calling the
 * setter in that method (by descriptor, where their selectors give one);</li>
 * <li>each of the others still applying passes a constant, on the same chain of fields and casts as that one, and the last
 * of them another constant than it;</li>
 * <li>no other mixin of the mod calls the setter;</li>
 * <li>every one of them can go, or none does: it is an {@code @Inject} the mod requires, can be left out alone, takes no
 * other code of the mixin with it, and does nothing else to be missed: it writes no field or array, and calls no method
 * returning nothing, or whose result it drops, but the setter, the method at whose call the one left out injects, on the
 * class holding the state, and the profiler. Iris's early pass makes that call too, drawing the particles early, and names
 * a profiler section. A call whose result it uses is taken for a question.</li>
 * </ul>
 */
final class PhaseHooks extends PreflightPart {
	private static final String PROFILER = "net/minecraft/util/profiling/ProfilerFiller";

	PhaseHooks(PreflightClasses classes) {
		super(classes);
	}

	/** A constant an injector passes: an enum's, or null. A number or a string is its own boxed value. */
	private record Constant(String owner, String name) {
		@Override
		public String toString() {
			return name;
		}
	}

	/** What an injector does with one setter: the constant it passes and the object it sets it on, each null where unsure. */
	private record Use(Object value, String receiver) {
	}

	/** Where an injector's points are in vanilla's method, first and last. */
	private record Points(int first, int last) {
	}

	/** An injector handler: the method of vanilla's it names (or null), and what it passes each setter. */
	private record Hook(MethodNode handler, AnnotationNode injector, MethodNode method, Points points, Map<String, Use> setters) {
	}

	/**
	 * Leaves out the injectors of the mixin that the findings from {@code from} on leave a setter's value changed by.
	 *
	 * @param internal the mixin (internal name)
	 * @param mixins   the config's mixins (internal names), among which the one adding the setter is looked for
	 */
	void leaveOut(Context ctx, int from, String internal, List<String> mixins) {
		// A plugin may keep any of them from applying.
		if (ctx.hasPlugin()) return;
		Set<String> leftOut = new LinkedHashSet<>();
		for (PreflightFinding f : ctx.out().subList(from, ctx.out().size())) {
			if (f.severity() == Severity.LEFT_OUT && ctx.mixinDotted().equals(f.mixin()) && f.handler() != null) leftOut.add(f.handler());
		}
		if (leftOut.isEmpty()) return;
		ClassNode mixin = modClasses.readNode(internal, ClassReader.SKIP_FRAMES);
		List<String> targets = mixin == null ? List.of() : gameTargets(mixin);
		ClassNode vanilla = targets.size() == 1 ? vanillaClass(targets.get(0)) : null;
		if (vanilla == null) return;
		Map<String, Hook> hooks = hooks(mixin, vanilla, ctx);
		for (String gone : List.copyOf(leftOut)) {
			Hook left = hooks.get(gone);
			if (left == null || left.method() == null || left.points() == null) continue;
			left.setters().forEach((setter, use) -> {
				if (use.value() == null || use.receiver() == null) return;
				Map<String, Hook> partners = new LinkedHashMap<>();
				for (Map.Entry<String, Hook> other : hooks.entrySet()) {
					Hook hook = other.getValue();
					// One whose method pre-flight can't tell may set it in this one.
					if (hook == left || !hook.setters().containsKey(setter) || hook.method() != null && hook.method() != left.method()) continue;
					// Where one may set it after the left-out one, what that one set wasn't the last.
					if (hook.points() == null || hook.points().last() >= left.points().first()) return;
					if (!leftOut.contains(other.getKey())) partners.put(other.getKey(), hook);
				}
				if (partners.isEmpty() || !endsElsewhere(use, setter, partners.values())) return;
				String holder = gameClassGiven(setter, mixins);
				if (holder == null || setElsewhere(setter, internal, mixins)) return;
				leaveOut(ctx, mixin, gone, left, setter, holder, partners, leftOut);
			});
		}
	}

	/** Leaves out all the partners of {@code gone}, or, where one must stay, none. */
	private void leaveOut(Context ctx, ClassNode mixin, String gone, Hook left, String setter, String holder, Map<String, Hook> partners,
			Set<String> leftOut) {
		String name = setter.substring(0, setter.indexOf('(')).replace('/', '.');
		Set<String> together = new HashSet<>(partners.keySet());
		together.addAll(leftOut);
		List<MemberRef> called = calledAtPoints(left.injector(), holder, ctx);
		Predicate<MethodInsnNode> harmless = call -> setter.equals(call.owner + "." + call.name + call.desc) || call.owner.equals(PROFILER)
				|| call.owner.equals(holder) && called.stream().anyMatch(ref -> ref.matchesMethod(call.name, call.desc));
		for (Map.Entry<String, Hook> partner : partners.entrySet()) {
			String why = staysBecause(ctx, mixin, partner.getKey(), partner.getValue(), harmless, together);
			if (why == null) continue;
			ctx.info("The injector of " + gone + ", which can't apply, was the last in " + left.method().name + " to set " + name
					+ "; those setting it before stay, as they did before, since that of " + partner.getKey() + " can't be left out: " + why + " (IRIS-3)");
			return;
		}
		Object ended = left.setters().get(setter).value();
		for (Map.Entry<String, Hook> partner : partners.entrySet()) {
			ctx.out().add(new PreflightFinding(Severity.LEFT_OUT, ctx.configName(), ctx.mixinDotted(), "The injector of " + partner.getKey()
					+ " goes with that of " + gone + ", which can't apply: that one was the last in " + left.method().name + " to set " + name
					+ ", a setter this mod adds to " + holder.replace('/', '.') + ", so without it what this one sets ("
					+ partner.getValue().setters().get(setter).value() + ") would stay where " + ended + " followed (IRIS-3)", "", partner.getKey()));
			leftOut.add(partner.getKey());
		}
	}

	/** The methods of {@code holder} at whose calls the injector's points are, which vanilla's method calls with or without the mod. */
	private static List<MemberRef> calledAtPoints(AnnotationNode injector, String holder, Context ctx) {
		return Annotations.list(Annotations.value(injector, "at")).stream().filter(at -> InjectionPoints.pointOf(at).equals("INVOKE"))
				.map(at -> Annotations.value(at, "target")).filter(String.class::isInstance).map(target -> MemberRef.parse(ctx.resolve((String) target)))
				.filter(ref -> !ref.fuzzy() && holder.equals(ref.owner())).toList();
	}

	/** Why a partner can't go, or null when it can. */
	private String staysBecause(Context ctx, ClassNode mixin, String key, Hook hook, Predicate<MethodInsnNode> harmless, Set<String> together) {
		if (!hook.injector().desc.equals(MixinNames.INJECT)) return "it is not an @Inject";
		if (ctx.require(hook.handler(), hook.injector()) <= 0) return "the mod doesn't require it";
		if (!ctx.stateless().contains(key) && !ctx.selfContained()) return "leaving it out would disable the mod";
		MixinPreflight.StateGroup group = ctx.stateGroups().get(key);
		if (ctx.addsFields() && (group == null || !together.containsAll(group.handlers()))) return "it keeps state with other code of this mixin";
		return onlySets(mixin, hook.handler(), harmless, new HashSet<>()) ? null : "it does more than set the value";
	}

	/**
	 * Whether the partners, without the injector that set the value last with {@code use}, end with another value: each sets
	 * it on the same object with one constant, and the last of them another than that one did.
	 */
	private static boolean endsElsewhere(Use use, String setter, Collection<Hook> partners) {
		int latest = partners.stream().mapToInt(p -> p.points().last()).max().orElseThrow();
		return partners.stream().allMatch(partner -> {
			Use theirs = partner.setters().get(setter);
			return theirs.value() != null && use.receiver().equals(theirs.receiver())
					&& (partner.points().last() < latest || !theirs.value().equals(use.value()));
		});
	}

	private Map<String, Hook> hooks(ClassNode mixin, ClassNode vanilla, Context ctx) {
		Map<String, MethodNode> own = ownMethods(mixin);
		Map<String, Hook> hooks = new LinkedHashMap<>();
		for (MethodNode method : mixin.methods) {
			AnnotationNode injector = Annotations.all(method).stream().filter(a -> PreflightAsm.isInjector(a.desc)).findFirst().orElse(null);
			if (injector == null) continue;
			Map<String, Use> setters = new LinkedHashMap<>();
			collect(mixin.name, own, method, setters, new HashSet<>());
			MethodNode named = vanillaMethod(vanilla, injector, ctx);
			hooks.put(method.name + method.desc, new Hook(method, injector, named, named == null ? null : points(named, injector, ctx), setters));
		}
		return hooks;
	}

	/** The methods of the mixin that have code of its own to follow. */
	private static Map<String, MethodNode> ownMethods(ClassNode mixin) {
		Map<String, MethodNode> own = new HashMap<>();
		for (MethodNode method : mixin.methods) {
			if (Annotations.find(method, MixinNames.SHADOW) == null) own.put(method.name + method.desc, method);
		}
		return own;
	}

	/** The one method of vanilla's the injector's one selector names, or null. */
	private static MethodNode vanillaMethod(ClassNode vanilla, AnnotationNode injector, Context ctx) {
		if (!(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.size() != 1
				|| !(selectors.get(0) instanceof String raw)) return null;
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy()) return null;
		List<MethodNode> named = vanilla.methods.stream().filter(m -> ref.matchesMethod(m.name, m.desc)).toList();
		return named.size() == 1 ? named.get(0) : null;
	}

	/** Where the injector's points are in {@code method}: at its head, returns, calls and the like; null for any other. */
	private static Points points(MethodNode method, AnnotationNode injector, Context ctx) {
		if (Annotations.value(injector, "slice") != null) return null;
		IntSummaryStatistics found = new IntSummaryStatistics();
		for (AnnotationNode at : Annotations.list(Annotations.value(injector, "at"))) {
			if (Annotations.value(at, "shift") != null) return null;
			String point = InjectionPoints.pointOf(at);
			List<Integer> here;
			if (point.equals("HEAD")) {
				here = List.of(-1);
			} else if (point.equals("RETURN") || point.equals("TAIL")) {
				here = IntStream.range(0, method.instructions.size()).filter(i -> PreflightAsm.isReturn(method.instructions.get(i).getOpcode())).boxed().toList();
			} else {
				here = InjectionPoints.indexes(point, Annotations.value(at, "target") instanceof String target ? ctx.resolve(target) : null,
						InjectionPoints.ordinalOf(at), InjectionPoints.opcodeOf(at), Range.ALL, method);
			}
			if (here == null || here.isEmpty()) return null;
			here.forEach(found::accept);
		}
		return found.getCount() == 0 ? null : new Points(found.getMin(), found.getMax());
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
			AbstractInsnNode push = before(call, jumpedTo);
			Object value = push == null ? null : constant(push);
			Use use = new Use(value, value == null ? null : receiver(method, before(push, jumpedTo), jumpedTo));
			setters.merge(call.owner + "." + call.name + call.desc, use, (a, b) -> new Use(Objects.equals(a.value(), b.value()) ? a.value() : null,
					Objects.equals(a.receiver(), b.receiver()) ? a.receiver() : null));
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

	/** The instruction running just before {@code insn}, or null where code may jump in between. */
	private static AbstractInsnNode before(AbstractInsnNode insn, Set<LabelNode> jumpedTo) {
		AbstractInsnNode previous = insn.getPrevious();
		while (previous instanceof LineNumberNode || previous instanceof FrameNode || previous instanceof LabelNode) {
			if (previous instanceof LabelNode label && jumpedTo.contains(label)) return null;
			previous = previous.getPrevious();
		}
		return previous;
	}

	/** The constant {@code push} pushes, or null where it isn't one. */
	private static Object constant(AbstractInsnNode push) {
		if (push instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC && field.desc.equals("L" + field.owner + ";")) {
			return new Constant(field.owner, field.name);
		}
		int opcode = push.getOpcode();
		if (push instanceof IntInsnNode number && opcode != Opcodes.NEWARRAY) return number.operand;
		if (push instanceof LdcInsnNode ldc) return ldc.cst;
		if (opcode == Opcodes.ACONST_NULL) return new Constant(null, "null");
		if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) return opcode - Opcodes.ICONST_0;
		if (opcode == Opcodes.LCONST_0 || opcode == Opcodes.LCONST_1) return (long) (opcode - Opcodes.LCONST_0);
		return null;
	}

	/** The chain of fields and casts, from {@code this} or a static field, that {@code insn} ends; null for any other. */
	private static String receiver(MethodNode method, AbstractInsnNode insn, Set<LabelNode> jumpedTo) {
		StringBuilder chain = new StringBuilder();
		for (AbstractInsnNode part = insn; part != null; part = before(part, jumpedTo)) {
			if (part instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST) {
				chain.append(" (").append(cast.desc).append(')');
			} else if (part instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD) {
				chain.append(" .").append(field.owner).append('.').append(field.name);
			} else if (part instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC) {
				return chain.append(' ').append(field.owner).append('.').append(field.name).toString();
			} else if (part instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 0 && (method.access & Opcodes.ACC_STATIC) == 0) {
				return chain.append(" this").toString();
			} else {
				return null;
			}
		}
		return null;
	}

	/**
	 * Whether {@code method} does nothing to be missed besides setting the value, itself and through the mixin's own methods:
	 * it writes no field or array, and calls no method returning nothing, or whose result it drops, but the {@code harmless}.
	 */
	private static boolean onlySets(ClassNode mixin, MethodNode method, Predicate<MethodInsnNode> harmless, Set<MethodNode> seen) {
		if (method.instructions == null || !seen.add(method)) return true;
		Map<String, MethodNode> own = ownMethods(mixin);
		for (AbstractInsnNode insn : method.instructions) {
			int opcode = insn.getOpcode();
			if (opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC || opcode >= Opcodes.IASTORE && opcode <= Opcodes.SASTORE) return false;
			if (insn instanceof InvokeDynamicInsnNode indy) {
				for (Object arg : indy.bsmArgs) {
					MethodNode lambda = arg instanceof Handle handle && handle.getOwner().equals(mixin.name) ? own.get(handle.getName() + handle.getDesc()) : null;
					if (lambda != null && !onlySets(mixin, lambda, harmless, seen)) return false;
				}
			}
			if (!(insn instanceof MethodInsnNode call)) continue;
			MethodNode callee = call.owner.equals(mixin.name) ? own.get(call.name + call.desc) : null;
			if (callee != null) {
				if (!onlySets(mixin, callee, harmless, seen)) return false;
			} else if (Type.getReturnType(call.desc).getSort() == Type.VOID) {
				if (!harmless.test(call)) return false;
			} else if (call.getNext() != null && (call.getNext().getOpcode() == Opcodes.POP || call.getNext().getOpcode() == Opcodes.POP2)) {
				return false; // called for what it does, not what it returns
			}
		}
		return true;
	}

	/** The game classes a mixin names in its {@code @Mixin}. */
	static List<String> gameTargets(ClassNode mixin) {
		AnnotationNode annotation = Annotations.find(mixin.invisibleAnnotations, mixin.visibleAnnotations, Annotations.MIXIN);
		if (annotation == null) return List.of();
		Stream<String> types = Annotations.value(annotation, "value") instanceof List<?> values
				? values.stream().filter(v -> v instanceof Type).map(v -> ((Type) v).getInternalName()) : Stream.empty();
		Stream<String> named = Annotations.value(annotation, "targets") instanceof List<?> values
				? values.stream().map(v -> String.valueOf(v).replace('.', '/')) : Stream.empty();
		return Stream.concat(types, named).filter(PreflightAsm::isGameClass).toList();
	}

	/**
	 * The game class a mixin of the config adds the setter {@code key} (owner, name and descriptor) to, where the owner is
	 * an interface of the mod's and the mixin's method only stores its argument in a field of its own, or null.
	 */
	private String gameClassGiven(String key, List<String> mixins) {
		int dot = key.indexOf('.');
		String owner = key.substring(0, dot);
		ClassNode declared = PreflightAsm.isGameClass(owner) ? null : modClasses.readNode(owner, ClassReader.SKIP_CODE);
		if (declared == null || (declared.access & Opcodes.ACC_INTERFACE) == 0) return null;
		for (String name : mixins) {
			ClassNode node = modClasses.readNode(name, ClassReader.SKIP_FRAMES);
			if (node == null || !node.interfaces.contains(owner)) continue;
			boolean stores = node.methods.stream().anyMatch(m -> key.substring(dot + 1).equals(m.name + m.desc) && storesArgument(node.name, m));
			List<String> targets = stores ? gameTargets(node) : List.of();
			if (!targets.isEmpty()) return targets.get(0);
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

	/** Whether a mixin of the mod other than {@code internal} calls the setter {@code key}. */
	private boolean setElsewhere(String key, String internal, List<String> mixins) {
		for (String name : Stream.concat(mixins.stream(), classes.ownClasses.stream()).collect(Collectors.toSet())) {
			if (name.equals(internal)) continue;
			ClassNode header = modClasses.readNode(name, ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);
			if (header == null || Annotations.find(header.invisibleAnnotations, header.visibleAnnotations, Annotations.MIXIN) == null) continue;
			for (MethodNode method : modClasses.readNode(name, ClassReader.SKIP_FRAMES).methods) {
				for (AbstractInsnNode insn : method.instructions) {
					if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEINTERFACE && key.equals(call.owner + "." + call.name + call.desc)) {
						return true;
					}
				}
			}
		}
		return false;
	}
}
