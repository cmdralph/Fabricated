package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;
import io.github.cmdralph.fabricated.core.mixin.ModHooks.Hook;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Injector repairs for a method of vanilla's that the platform split into methods of its own, each drawn alone (HUD-9):
 * NeoForge's {@code Gui.renderPlayerHealth} only calls {@code renderHealthLevel}, {@code renderArmorLevel},
 * {@code renderFoodLevel} and {@code renderAirLevel}, is itself never run, and each of those is handed to the layers
 * the constructor registers. A hook at a call or a field access that one of them makes in vanilla's place is pointed
 * at that method, its handler unchanged: the method takes vanilla's parameters. SPLIT-2 moves the hooks without a
 * slice or an ordinal where the split method's other callers only hand their parameters on; this is for the rest
 * (the air layer asks whether the player can be hurt first; Apoli's hooks are sliced). It moves only where all of
 * this is proved from the two classes:
 * <ul>
 * <li>The platform's method is nothing but one call of each of those new private methods, handing on its own parameters,
 * and no code runs it.</li>
 * <li>Vanilla calls its method once, outside any loop, and the split method has one other caller: a lambda the
 * constructor makes once (or the constructor's own reference to it), so it runs once where vanilla's part ran.</li>
 * <li>The statement holding each picked instruction is in vanilla's method once and in all the split methods once,
 * with the same locals, in as many loops, beside a statement of vanilla's code around it that no jump enters between (or
 * under the conditions jumping to it), and the point picks in the
 * split method those instructions and no other.</li>
 * <li>The handler takes no local, sugar or {@code @Share}, and every other injector of its mixin into vanilla's method
 * moves to the same split method (GlitchCore's keep state with one at the method's start).</li>
 * <li>No other injector of the mod's names the split method at the same point ({@link ModHooks}), and it shares no state
 * of the mod's that either may write with a hook of any of the mod's mixins left in code nothing runs
 * ({@link HookState}).</li>
 * </ul>
 */
final class SplitMethods extends PreflightPart {
	/** The injectors acting at an instruction, whose handlers see the instruction's values and the method's parameters. */
	private static final Set<String> AT_AN_INSTRUCTION = Set.of("Inject", "Redirect", "ModifyArg", "ModifyArgs", "WrapOperation",
			"ModifyExpressionValue", "WrapWithCondition", "ModifyReceiver");

	/** The mixin last decided ({@link #moving}), its target, and where its handlers move. */
	private ClassNode decidedMixin;
	private String decidedTarget;
	private Map<String, Move> decided;

	private final ModHooks modHooks;
	private final HookState state;

	SplitMethods(PreflightClasses classes) {
		super(classes);
		this.modHooks = new ModHooks(classes);
		this.state = new HookState(classes);
	}

	/** An injector's way from vanilla's method ({@code whole}, as the platform declares it) into a split method. */
	private record Move(MethodNode whole, MethodNode part) {
	}

	/**
	 * Points an injector at the method of the platform's split that has its points. Returns a description of the move, or
	 * nothing.
	 */
	List<String> repairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx) {
		// The split is looked for first: a mixin with no such hook costs no more than that.
		if (move(mixin, handler, injector, target, ctx) == null) return List.of();
		Move move = moving(mixin, target, ctx).get(handler.name + handler.desc);
		if (move == null) return List.of();
		@SuppressWarnings("unchecked")
		List<Object> selectors = (List<Object>) Annotations.value(injector, "method");
		selectors.set(0, move.part().name + move.part().desc);
		return List.of(move.whole().name + move.whole().desc + ", which " + loader + " split into methods of its own that it draws one at a time; "
				+ move.part().name + move.part().desc + " makes that part of vanilla's code, once a frame, and the injector is pointed there (HUD-9)");
	}

	/**
	 * Where the handlers of a mixin (name and descriptor) move, decided once, before any of them has moved: a handler
	 * keeping state with others, or one into the same method, takes them all along or stays. The mod's other mixins into the
	 * class are decided with it, as their hooks left behind may set what one of these needs.
	 */
	private Map<String, Move> moving(ClassNode mixin, ClassNode target, Context ctx) {
		if (decidedMixin == mixin && target.name.equals(decidedTarget)) return decided;
		Map<ClassNode, Context> mixins = new LinkedHashMap<>();
		mixins.put(mixin, ctx);
		modHooks.mixinsInto(target, ctx).forEach((other, named) -> {
			if (!other.name.equals(mixin.name)) mixins.put(other, named);
		});
		List<Hook> hooks = mixins.entrySet().stream().flatMap(e -> ModHooks.hooks(e.getKey(), e.getValue()).stream()).toList();
		Map<Hook, Move> moves = new HashMap<>();
		for (Hook hook : hooks) {
			Move move = PreflightAsm.hasAlternatives(hook.mixin(), hook.handler()) ? null
					: move(hook.mixin(), hook.handler(), hook.injector(), target, hook.ctx());
			if (move != null && !modHooks.hookedThere(hook, move.part(), target)) moves.put(hook, move);
		}
		for (boolean changed = true; changed;) {
			changed = false;
			for (Hook hook : hooks) {
				Move move = moves.get(hook);
				if (move != null && (heldBack(hook, move, moves, hooks, target) || needsWhatIsLeft(hook, moves, hooks, mixins, target))) {
					moves.remove(hook);
					changed = true;
				}
			}
		}
		Map<String, Move> own = new HashMap<>();
		moves.forEach((hook, move) -> {
			if (hook.mixin() == mixin) own.put(hook.handler().name + hook.handler().desc, move);
		});
		decidedMixin = mixin;
		decidedTarget = target.name;
		decided = own;
		return own;
	}

	/**
	 * Whether another injector of the hook's mixin keeps it where it is: one into vanilla's whole method, which SPLIT-2 may
	 * have moved into another of its parts, or into one of those, unless it goes the same way or is there already.
	 */
	private static boolean heldBack(Hook hook, Move move, Map<Hook, Move> moves, List<Hook> hooks, ClassNode target) {
		List<MethodNode> parts = partsOf(target, move.whole());
		return hooks.stream().anyMatch(other -> {
			if (other.mixin() != hook.mixin() || other.handler() == hook.handler()) return false;
			Move theirs = moves.get(other);
			List<MethodNode> selected = PreflightAsm.selectedMethods(other.injector(), target, other.ctx());
			// Going to the same split method, or there already (SPLIT-2 moved it): the two run together.
			if (theirs != null && theirs.part() == move.part() || selected.equals(List.of(move.part()))) return false;
			return ReplacedMethods.mayBeInto(other.injector(), move.whole(), other.ctx()) || selected.stream().anyMatch(parts::contains);
		});
	}

	/**
	 * Whether the hook shares state of the mod's with a hook left behind, which one of the two may write: one of any of its
	 * mixins into the class that isn't moved and doesn't apply in code the game runs, or their replacement of a method
	 * nothing runs.
	 */
	private boolean needsWhatIsLeft(Hook hook, Map<Hook, Move> moves, List<Hook> hooks, Map<ClassNode, Context> mixins, ClassNode target) {
		Set<String> mod = modHooks.classNames(hook.ctx());
		HookState.Used left = new HookState.Used();
		for (Hook other : hooks) {
			if (moves.containsKey(other)) continue;
			List<MethodNode> selected = PreflightAsm.selectedMethods(other.injector(), target, other.ctx());
			if (selected.isEmpty() || !ReplacedMethods.appliesWhereItIs(other.injector(), target, other.ctx())
					|| selected.stream().anyMatch(m -> neverRun(target, m, new HashSet<>()))) {
				state.follow(other.mixin(), other.handler(), mod, left);
			}
		}
		for (ClassNode mixin : mixins.keySet()) {
			for (MethodNode method : mixin.methods) {
				MethodNode replaced = Annotations.find(method, MixinNames.OVERWRITE) == null ? null
						: PreflightAsm.declared(target, method.name, method.desc);
				if (replaced != null && neverRun(target, replaced, new HashSet<>())) state.follow(mixin, method, mod, left);
			}
		}
		HookState.Used used = new HookState.Used();
		state.follow(hook.mixin(), hook.handler(), mod, used);
		return used.shares(left);
	}

	/** Where the injector's own points can move, regardless of the mixin's other injectors; null where they can't. */
	private Move move(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx) {
		if (!seesOnlyTheInstruction(mixin, handler, injector)) return null;
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		List<AnnotationNode> slices = Annotations.list(Annotations.value(injector, "slice"));
		if (ats.isEmpty() || !(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.size() != 1) return null;
		List<MethodNode> selected = PreflightAsm.selectedMethods(injector, target, ctx);
		if (selected.size() != 1) return null;
		MethodNode whole = selected.get(0);
		List<MethodNode> parts = partsOf(target, whole);
		if (parts.isEmpty()) return null;
		ClassNode vanilla = vanillaClass(target.name);
		MethodNode before = vanilla == null ? null : PreflightAsm.declared(vanilla, whole.name, whole.desc);
		if (before == null || parts.stream().anyMatch(p -> PreflightAsm.declared(vanilla, p.name, p.desc) != null)) return null;
		// Vanilla runs its method once where the platform's runs each part once: from one call, outside any loop.
		Map<String, List<Integer>> made = OverloadRepairs.callsByMethod(vanilla, before, before, this::vanillaClass);
		if (made == null || !List.copyOf(made.values()).equals(List.of(List.of(0)))) return null;
		Statements was = Statements.of(before);
		List<Statements> into = parts.stream().map(Statements::of).toList();
		if (was == null || into.contains(null)) return null;
		MethodNode part = null;
		for (AnnotationNode at : ats) {
			List<Integer> picked = picks(at, slices, before, ctx);
			if (picked == null || picked.isEmpty()) return null;
			List<Integer> counterparts = new ArrayList<>();
			for (int instruction : picked) {
				Place place = place(was, instruction, into);
				if (place == null || part != null && part != place.method()) return null;
				part = place.method();
				counterparts.add(place.instruction());
			}
			if (!counterparts.equals(picks(at, slices, part, ctx))) return null;
		}
		return drawnOnce(target, whole, part) ? new Move(whole, part) : null;
	}

	/**
	 * Whether the handler sees nothing of the method but the instruction's values and the method's parameters: an injector
	 * acting at an instruction, none that returns from the method (a cancellable {@code @Inject} would skip vanilla's whole
	 * method, not a part of it), no captured locals, sugar or other annotated parameter.
	 */
	private static boolean seesOnlyTheInstruction(ClassNode mixin, MethodNode handler, AnnotationNode injector) {
		if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || !AT_AN_INSTRUCTION.contains(PreflightAsm.simpleName(injector.desc))
				|| Annotations.value(injector, "locals") != null || Boolean.TRUE.equals(Annotations.value(injector, "cancellable"))) return false;
		for (int i = 0; i < Type.getArgumentTypes(handler.desc).length; i++) {
			if (!Annotations.ofParameter(handler, i).isEmpty()) return false;
		}
		return true;
	}

	/** The instructions a call or field point picks in {@code method}, or null for another point or one not judged. */
	private static List<Integer> picks(AnnotationNode at, List<AnnotationNode> slices, MethodNode method, Context ctx) {
		String point = InjectionPoints.pointOf(at);
		if (!point.equals("INVOKE") && !point.equals("FIELD") || !(Annotations.value(at, "target") instanceof String raw)
				|| Annotations.value(at, "by") != null || Annotations.value(at, "args") != null) return null;
		AnnotationNode slice = InjectionPoints.sliceFor(at, slices);
		InjectionPoints.Range range = slice == null ? InjectionPoints.Range.ALL : InjectionPoints.sliceRange(slice, method, ctx);
		return InjectionPoints.indexes(point, ctx.resolve(raw), InjectionPoints.ordinalOf(at), InjectionPoints.opcodeOf(at), range, method);
	}

	/**
	 * The methods {@code whole} was split into: it is private and nothing but a call of each, once, handing on its own
	 * parameters, each a private method of the same descriptor returning nothing. Empty for any other method.
	 */
	private static List<MethodNode> partsOf(ClassNode target, MethodNode whole) {
		if ((whole.access & Opcodes.ACC_PRIVATE) == 0 || Type.getReturnType(whole.desc) != Type.VOID_TYPE) return List.of();
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode insn : whole.instructions) {
			if (insn.getOpcode() >= 0) code.add(insn);
		}
		boolean isStatic = (whole.access & Opcodes.ACC_STATIC) != 0;
		List<Integer> slots = new ArrayList<>();
		List<Integer> loads = new ArrayList<>();
		if (!isStatic) {
			slots.add(0);
			loads.add(Opcodes.ALOAD);
		}
		int slot = isStatic ? 0 : 1;
		for (Type param : Type.getArgumentTypes(whole.desc)) {
			slots.add(slot);
			loads.add(param.getOpcode(Opcodes.ILOAD));
			slot += param.getSize();
		}
		List<MethodNode> parts = new ArrayList<>();
		int at = 0;
		// Each call takes its loads and itself; the return ends the method.
		while (code.size() - at > slots.size() + 1) {
			for (int k = 0; k < slots.size(); k++) {
				if (!(code.get(at + k) instanceof VarInsnNode load) || load.var != slots.get(k) || load.getOpcode() != loads.get(k)) return List.of();
			}
			at += slots.size();
			if (!(code.get(at++) instanceof MethodInsnNode call) || !call.owner.equals(target.name) || !call.desc.equals(whole.desc)
					|| call.name.equals(whole.name)) return List.of();
			MethodNode part = PreflightAsm.declared(target, call.name, call.desc);
			if (part == null || parts.contains(part) || (part.access & Opcodes.ACC_PRIVATE) == 0
					|| (part.access & Opcodes.ACC_STATIC) != (whole.access & Opcodes.ACC_STATIC)) return List.of();
			parts.add(part);
		}
		return code.size() - at == 1 && code.get(at).getOpcode() == Opcodes.RETURN ? parts : List.of();
	}

	/** A use of a method: a call of it, or a handle to it an {@code invokedynamic} passes, at an index of {@code from}. */
	private record Use(ClassNode in, MethodNode from, int index, boolean handle) {
	}

	/** The class and the classes nested with it; null where one can't be read, as that one may use any private method. */
	private List<ClassNode> nestOf(ClassNode owner) {
		ClassNode host = owner.nestHostClass == null ? owner : codeOf(owner.nestHostClass);
		if (host == null) return null;
		List<String> members = new ArrayList<>(List.of(host.name));
		if (host.nestMembers != null) members.addAll(host.nestMembers);
		List<ClassNode> nest = new ArrayList<>(List.of(owner));
		for (String member : members) {
			if (member.equals(owner.name)) continue;
			ClassNode node = codeOf(member);
			if (node == null) return null;
			nest.add(node);
		}
		return nest;
	}

	/** Every use of a private method in its class and the classes nested with it, or null where they can't all be read. */
	private List<Use> uses(ClassNode owner, MethodNode method) {
		List<ClassNode> nest = nestOf(owner);
		if (nest == null) return null;
		List<Use> uses = new ArrayList<>();
		for (ClassNode node : nest) {
			for (MethodNode from : node.methods) {
				for (int i = 0; i < from.instructions.size(); i++) {
					AbstractInsnNode insn = from.instructions.get(i);
					if (insn instanceof MethodInsnNode call && call.owner.equals(owner.name) && call.name.equals(method.name) && call.desc.equals(method.desc)) {
						uses.add(new Use(node, from, i, false));
					} else if (insn instanceof InvokeDynamicInsnNode indy) {
						for (Object argument : indy.bsmArgs) {
							if (argument instanceof Handle h && h.getOwner().equals(owner.name) && h.getName().equals(method.name)
									&& h.getDesc().equals(method.desc)) uses.add(new Use(node, from, i, true));
						}
					}
				}
			}
		}
		return uses;
	}

	/** Whether no code runs a method: private, and called only by such methods (none hands out a handle to it). */
	private boolean neverRun(ClassNode owner, MethodNode method, Set<String> seen) {
		if ((method.access & Opcodes.ACC_PRIVATE) == 0 || method.name.startsWith("<")) return false;
		if (!seen.add(owner.name + "." + method.name + method.desc)) return true;
		List<Use> uses = uses(owner, method);
		return uses != null && uses.stream().allMatch(use -> !use.handle() && neverRun(use.in(), use.from(), seen));
	}

	/**
	 * Whether {@code part} runs once where {@code whole}, which nothing runs, ran in vanilla: beside {@code whole}'s call,
	 * it has one use, the constructor's handle to it, or a call of it by a lambda the constructor hands out once.
	 */
	private boolean drawnOnce(ClassNode target, MethodNode whole, MethodNode part) {
		if (!neverRun(target, whole, new HashSet<>())) return false;
		List<Use> all = uses(target, part);
		if (all == null) return false;
		List<Use> uses = all.stream().filter(use -> use.from() != whole).toList();
		if (uses.size() != 1 || uses.get(0).in() != target || loops(uses.get(0).from(), uses.get(0).index()) != 0) return false;
		Use use = uses.get(0);
		if (use.handle()) return use.from().name.equals("<init>");
		if ((use.from().access & Opcodes.ACC_SYNTHETIC) == 0) return false;
		List<Use> made = uses(target, use.from());
		return made != null && made.size() == 1 && made.get(0).handle() && made.get(0).in() == target && made.get(0).from().name.equals("<init>")
				&& loops(made.get(0).from(), made.get(0).index()) == 0;
	}

	/** How many of a method's loops (its backward jumps) hold the instruction at {@code index}. */
	private static int loops(MethodNode method, int index) {
		int loops = 0;
		for (int i = index + 1; i < method.instructions.size(); i++) {
			if (method.instructions.get(i) instanceof JumpInsnNode jump && method.instructions.indexOf(jump.label) <= index) loops++;
		}
		return loops;
	}

	/** An instruction of a split method. */
	private record Place(MethodNode method, int instruction) {
	}

	/**
	 * Where vanilla's instruction is among the split methods: its statement is vanilla's once and theirs once, beside a
	 * statement of vanilla's code around it or under the same conditions, in as many loops. Null where it isn't.
	 */
	private static Place place(Statements was, int instruction, List<Statements> into) {
		int statement = was.holding(instruction);
		if (statement < 0 || !was.straight(statement) || was.count(was, statement) != 1) return null;
		Statements part = null;
		int found = -1;
		int count = 0;
		for (Statements candidate : into) {
			for (int i = 0; i < candidate.size(); i++) {
				if (!candidate.tokens(i).equals(was.tokens(statement))) continue;
				count++;
				part = candidate;
				found = i;
			}
		}
		if (count != 1 || !part.straight(found)) return null;
		Map<Integer, Integer> locals = new HashMap<>();
		if (!was.sameLocals(statement, part, found, locals)) return null;
		boolean around = false;
		for (int side : new int[] {-1, 1}) {
			int a = statement + side;
			int b = found + side;
			around |= a >= 0 && a < was.size() && b >= 0 && b < part.size() && !was.leaves(a) && !was.enteredBetween(a, statement)
					&& !part.enteredBetween(b, found) && alike(was, a, part, b, locals);
		}
		// A branch no code falls into is beside the conditions jumping to it.
		List<Integer> leads = was.leadingTo(statement);
		List<Integer> theirs = part.leadingTo(found);
		for (int k = 0; !around && k < leads.size() && leads.size() == theirs.size(); k++) {
			if (!alike(was, leads.get(k), part, theirs.get(k), locals)) break;
			around = k + 1 == leads.size();
		}
		int counterpart = part.instruction(found, was.offset(statement, instruction));
		return around && loops(was.method, instruction) == loops(part.method, counterpart) ? new Place(part.method, counterpart) : null;
	}

	/** Whether two statements read alike, run from their start to their end, and use their locals as {@code locals} has them. */
	private static boolean alike(Statements was, int statement, Statements part, int found, Map<Integer, Integer> locals) {
		return was.straight(statement) && part.straight(found) && was.tokens(statement).equals(part.tokens(found))
				&& was.sameLocals(statement, part, found, new HashMap<>(locals));
	}

	/** A method's statements: the runs of instructions from an empty operand stack to the next. */
	private static final class Statements {
		final MethodNode method;
		/** Each statement's real instructions, as indices into the method's. */
		private final List<List<Integer>> statements;
		private final Set<LabelNode> entered;

		private Statements(MethodNode method, List<List<Integer>> statements) {
			this.method = method;
			this.statements = statements;
			this.entered = PreflightAsm.jumpTargets(method);
		}

		/** Null where the stack's depth isn't followed: exception handlers, switches and the two-slot stack instructions. */
		static Statements of(MethodNode method) {
			if (!method.tryCatchBlocks.isEmpty()) return null;
			List<List<Integer>> statements = new ArrayList<>();
			List<Integer> current = new ArrayList<>();
			// The depth each jump leaves at its target (a conditional value's branches leave one there).
			Map<LabelNode, Integer> depths = new HashMap<>();
			int depth = 0;
			for (int i = 0; i < method.instructions.size(); i++) {
				AbstractInsnNode insn = method.instructions.get(i);
				if (insn instanceof LabelNode label) depth = depths.getOrDefault(label, depth);
				if (insn.getOpcode() < 0) continue;
				int change = change(insn);
				if (change == Integer.MIN_VALUE) return null;
				current.add(i);
				depth += change;
				if (depth < 0) return null;
				if (insn instanceof JumpInsnNode jump) depths.put(jump.label, depth);
				if (depth == 0) {
					statements.add(current);
					current = new ArrayList<>();
				}
				// Nothing runs on from here: the next instruction is reached by a jump, or starts afresh.
				if (insn.getOpcode() == Opcodes.GOTO || PreflightAsm.isReturn(insn.getOpcode()) || insn.getOpcode() == Opcodes.ATHROW) depth = 0;
			}
			if (!current.isEmpty()) statements.add(current);
			return new Statements(method, statements);
		}

		/** How an instruction changes the operand stack's depth, in values; {@code MIN_VALUE} where it isn't followed. */
		private static int change(AbstractInsnNode insn) {
			int op = insn.getOpcode();
			if (insn instanceof MethodInsnNode call) {
				return (Type.getReturnType(call.desc) == Type.VOID_TYPE ? 0 : 1) - Type.getArgumentTypes(call.desc).length
						- (op == Opcodes.INVOKESTATIC ? 0 : 1);
			}
			if (insn instanceof InvokeDynamicInsnNode indy) {
				return (Type.getReturnType(indy.desc) == Type.VOID_TYPE ? 0 : 1) - Type.getArgumentTypes(indy.desc).length;
			}
			if (insn instanceof MultiANewArrayInsnNode array) return 1 - array.dims;
			if (op >= Opcodes.ACONST_NULL && op <= Opcodes.ALOAD || op == Opcodes.GETSTATIC || op == Opcodes.NEW || op == Opcodes.DUP
					|| op == Opcodes.DUP_X1) return 1;
			if (op == Opcodes.NOP || op == Opcodes.SWAP || op == Opcodes.IINC || op >= Opcodes.INEG && op <= Opcodes.DNEG
					|| op >= Opcodes.I2L && op <= Opcodes.I2S || op == Opcodes.GOTO || op == Opcodes.RETURN || op == Opcodes.GETFIELD
					|| op == Opcodes.NEWARRAY || op == Opcodes.ANEWARRAY || op == Opcodes.ARRAYLENGTH || op == Opcodes.CHECKCAST
					|| op == Opcodes.INSTANCEOF) return 0;
			if (op >= Opcodes.ISTORE && op <= Opcodes.ASTORE || op == Opcodes.POP || op >= Opcodes.IFEQ && op <= Opcodes.IFLE
					|| op >= Opcodes.IRETURN && op <= Opcodes.ARETURN || op == Opcodes.PUTSTATIC || op == Opcodes.ATHROW
					|| op == Opcodes.IFNULL || op == Opcodes.IFNONNULL || op == Opcodes.MONITORENTER || op == Opcodes.MONITOREXIT) return -1;
			if (op >= Opcodes.IALOAD && op <= Opcodes.SALOAD || op >= Opcodes.IADD && op <= Opcodes.DREM
					|| op >= Opcodes.ISHL && op <= Opcodes.LXOR || op >= Opcodes.LCMP && op <= Opcodes.DCMPG) return -1;
			if (op >= Opcodes.IF_ICMPEQ && op <= Opcodes.IF_ACMPNE || op == Opcodes.PUTFIELD) return -2;
			if (op >= Opcodes.IASTORE && op <= Opcodes.SASTORE) return -3;
			return Integer.MIN_VALUE;
		}

		int size() {
			return statements.size();
		}

		int length(int statement) {
			return statements.get(statement).size();
		}

		/** Whether the statement is a lone jump or return, which says nothing of the code around it. */
		boolean leaves(int statement) {
			int op = method.instructions.get(instruction(statement, 0)).getOpcode();
			return length(statement) == 1 && (op == Opcodes.GOTO || PreflightAsm.isReturn(op));
		}

		int holding(int instruction) {
			for (int i = 0; i < size(); i++) {
				if (statements.get(i).contains(instruction)) return i;
			}
			return -1;
		}

		int offset(int statement, int instruction) {
			return statements.get(statement).indexOf(instruction);
		}

		int instruction(int statement, int offset) {
			return statements.get(statement).get(offset);
		}

		/** Whether control runs through the statement from its start only: no jump into it, and none before its end. */
		boolean straight(int statement) {
			List<Integer> own = statements.get(statement);
			for (int k = 0; k + 1 < own.size(); k++) {
				if (method.instructions.get(own.get(k)) instanceof JumpInsnNode) return false;
				for (int i = own.get(k) + 1; i < own.get(k + 1); i++) {
					if (entered.contains(method.instructions.get(i))) return false;
				}
			}
			return true;
		}

		/** Whether a jump enters between two statements next to each other, so one may run without the other. */
		boolean enteredBetween(int one, int other) {
			List<Integer> first = statements.get(Math.min(one, other));
			int next = statements.get(Math.max(one, other)).get(0);
			for (int i = first.get(first.size() - 1) + 1; i < next; i++) {
				if (entered.contains(method.instructions.get(i))) return true;
			}
			return false;
		}

		/** The statements jumping to the start of one the statement before doesn't run on to. */
		List<Integer> leadingTo(int statement) {
			if (statement == 0) return List.of();
			List<Integer> before = statements.get(statement - 1);
			int end = before.get(before.size() - 1);
			int op = method.instructions.get(end).getOpcode();
			if (op != Opcodes.GOTO && op != Opcodes.ATHROW && !PreflightAsm.isReturn(op)) return List.of();
			List<AbstractInsnNode> between = new ArrayList<>();
			for (int i = end + 1; i < statements.get(statement).get(0); i++) between.add(method.instructions.get(i));
			List<Integer> leading = new ArrayList<>();
			for (int i = 0; i < size(); i++) {
				for (int instruction : statements.get(i)) {
					if (method.instructions.get(instruction) instanceof JumpInsnNode jump && between.contains(jump.label)) leading.add(i);
				}
			}
			return leading;
		}

		List<String> tokens(int statement) {
			return statements.get(statement).stream().map(i -> PatchAlignment.token(method.instructions.get(i))).toList();
		}

		/** How many statements of this method read as {@code other}'s at {@code statement}. */
		long count(Statements other, int statement) {
			List<String> tokens = other.tokens(statement);
			long count = 0;
			for (int i = 0; i < size(); i++) {
				if (tokens(i).equals(tokens)) count++;
			}
			return count;
		}

		/**
		 * Whether two statements reading alike use their locals alike: {@code this} and the parameters the same, another
		 * local of vanilla's one local of the split method's ({@code locals}, added to), and an increment the same.
		 */
		boolean sameLocals(int statement, Statements other, int otherStatement, Map<Integer, Integer> locals) {
			int parameters = OverloadRepairs.firstLocalSlot(method);
			for (int k = 0; k < length(statement); k++) {
				AbstractInsnNode a = method.instructions.get(instruction(statement, k));
				AbstractInsnNode b = other.method.instructions.get(other.instruction(otherStatement, k));
				int slot;
				int theirs;
				if (a instanceof VarInsnNode var) {
					slot = var.var;
					theirs = ((VarInsnNode) b).var;
				} else if (a instanceof IincInsnNode inc) {
					if (inc.incr != ((IincInsnNode) b).incr) return false;
					slot = inc.var;
					theirs = ((IincInsnNode) b).var;
				} else {
					continue;
				}
				if (slot < parameters || theirs < parameters) {
					if (slot != theirs) return false;
				} else if (locals.containsKey(slot) ? locals.get(slot) != theirs : locals.containsValue(theirs)) {
					return false;
				} else {
					locals.put(slot, theirs);
				}
			}
			return true;
		}

	}
}
