package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Injector repairs for the one method of vanilla's that the platform split into methods of its own, each drawn alone
 * (HUD-9): NeoForge 21.1's {@code Gui.renderPlayerHealth} only calls {@code renderHealthLevel}, {@code renderArmorLevel},
 * {@code renderFoodLevel} and {@code renderAirLevel}, nothing runs it, and each of those is drawn once a frame by a layer
 * the constructor registers (21.1.265's class read). A hook at a call or a field access that one of them makes in
 * vanilla's place is pointed at that method, its handler unchanged: the method takes vanilla's parameters. SPLIT-2 moves
 * the hooks without a slice or an ordinal where the split method's other callers only hand their parameters on; this is
 * for the rest (the air layer asks whether the player can be hurt first; Apoli's hooks are sliced). It does nothing where
 * the class has another shape ({@link #partsOf}), as on every other platform and version, and a hook moves only where:
 * <ul>
 * <li>The statement holding each picked instruction is in vanilla's method once and in all the split methods once,
 * with the same locals, beside a statement of vanilla's code around it (or in a branch only the same conditions jump to),
 * and the point picks in the split method those instructions and no other.</li>
 * <li>The handler takes no local, sugar or {@code @Share}, and every other injector of its mixin into vanilla's method
 * moves to the same split method (GlitchCore's keep state with one at the method's start).</li>
 * <li>No other injector of the mod's names the split method and picks one of those instructions there: the mod's own hook
 * for the platform.</li>
 * <li>It uses no field of the mod's, which one of the two sets, with a hook of any of the mod's mixins that is left in a
 * method nothing runs or doesn't apply ({@link #fields}).</li>
 * </ul>
 */
final class SplitMethods extends PreflightPart {
	private static final String FRAME = "(Lnet/minecraft/client/gui/GuiGraphics;)V";
	private static final String TICKED = "(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V";
	private static final String GUI = "net/minecraft/client/gui/Gui";
	private static final String WHOLE = "renderPlayerHealth";
	/** What the platform's {@link #WHOLE} calls, in its order. */
	private static final List<String> PARTS = List.of("renderHealthLevel" + FRAME, "renderArmorLevel" + FRAME, "renderFoodLevel" + FRAME,
			"renderAirLevel" + FRAME);
	/** The methods of the platform's class that nothing runs. NeoForge 21.11 has no {@code renderHotbarAndDecorations}. */
	private static final Set<String> NEVER_RUN = Set.of(WHOLE + FRAME, "maybeRenderPlayerHealth" + TICKED, "renderHotbarAndDecorations" + TICKED,
			"renderSelectedItemName" + FRAME, "getVisibleVehicleHeartRows(I)I");

	/** The injectors acting at an instruction, whose handlers see the instruction's values and the method's parameters. */
	private static final Set<String> AT_AN_INSTRUCTION = Set.of("Inject", "Redirect", "ModifyArg", "ModifyArgs", "WrapOperation",
			"ModifyExpressionValue", "WrapWithCondition", "ModifyReceiver");

	/** Where the mod's hooks into the class move ({@link #moving}), by config, whose refmap names them. */
	private final Map<String, Map<String, MethodNode>> decided = new HashMap<>();
	/** The code of the class last asked for ({@link #split}). */
	private ClassNode splitClass;
	private Split split;

	SplitMethods(PreflightClasses classes) {
		super(classes);
	}

	/** The code of vanilla's method and of the methods it was split into. */
	private record Split(Statements was, List<Statements> into) {
	}

	/**
	 * An injector of one of the mod's mixins, as the mod has it, and the fields of the mod's its handler uses, each with
	 * whether it may set it ({@link #fields}).
	 */
	private record Hook(ClassNode mixin, MethodNode handler, AnnotationNode injector, Context ctx, Map<String, Boolean> fields) {
		String key() {
			return mixin.name + "." + handler.name + handler.desc;
		}

		/** Whether the two use a field that one of them may set. */
		boolean sharesWith(Hook other) {
			return fields.entrySet().stream().anyMatch(f -> other.fields.containsKey(f.getKey()) && (f.getValue() || other.fields.get(f.getKey())));
		}
	}

	/**
	 * Points an injector at the method of the platform's split that has its points. Returns a description of the move, or
	 * nothing.
	 */
	List<String> repairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx) {
		// The mod's other hooks are read only where this one could move.
		if (move(mixin, handler, injector, target, ctx) == null) return List.of();
		MethodNode part = decided.computeIfAbsent(ctx.configName(), k -> moving(target, ctx)).get(mixin.name + "." + handler.name + handler.desc);
		if (part == null) return List.of();
		@SuppressWarnings("unchecked")
		List<Object> selectors = (List<Object>) Annotations.value(injector, "method");
		selectors.set(0, part.name + part.desc);
		return List.of(WHOLE + FRAME + ", which " + loader + " split into methods of its own that it draws one at a time; "
				+ part.name + part.desc + " makes that part of vanilla's code, once a frame, and the injector is pointed there (HUD-9)");
	}

	/**
	 * Where the mod's hooks into the class move ({@link Hook#key}), decided together, before any of them has moved: one
	 * that needs another left behind stays with it.
	 */
	private Map<String, MethodNode> moving(ClassNode target, Context ctx) {
		List<Hook> hooks = hooksInto(target, ctx);
		Map<String, MethodNode> moves = new HashMap<>();
		for (Hook hook : hooks) {
			MethodNode part = PreflightAsm.hasAlternatives(hook.mixin(), hook.handler()) ? null
					: move(hook.mixin(), hook.handler(), hook.injector(), target, hook.ctx());
			if (part != null) moves.put(hook.key(), part);
		}
		// Those that don't run unless they move: in a method nothing runs, or not known to apply.
		List<Hook> left = hooks.stream().filter(hook -> !appliesIn(hook.injector(), target, hook.ctx())
				|| PreflightAsm.selectedMethods(hook.injector(), target, hook.ctx()).stream().anyMatch(m -> NEVER_RUN.contains(m.name + m.desc))).toList();
		for (boolean changed = true; changed;) {
			changed = false;
			for (Hook hook : hooks) {
				MethodNode part = moves.get(hook.key());
				if (part != null && (heldBack(hook, part, moves, hooks, target)
						|| left.stream().anyMatch(other -> !moves.containsKey(other.key()) && hook.sharesWith(other)))) {
					moves.remove(hook.key());
					changed = true;
				}
			}
		}
		return moves;
	}

	/** The injectors of the mod's mixins into the class: those of its own classes and of the config's. */
	private List<Hook> hooksInto(ClassNode target, Context ctx) {
		Set<String> names = new TreeSet<>(classes.ownClasses);
		for (String mixin : ctx.config().allMixins()) names.add(ctx.config().internalName(mixin));
		List<Hook> hooks = new ArrayList<>();
		for (String name : names) {
			ClassNode header = modClasses.readNode(name, ClassReader.SKIP_CODE);
			// Its names are the refmap's under its own.
			Context own = new Context(ctx.configName(), name.replace('/', '.'), ctx.config(), ctx.refmap(), ctx.hasPlugin(), ctx.selfContained(),
					ctx.addsFields(), ctx.stateGroups(), ctx.stateless(), ctx.out(), ctx.owner(), ctx.loader(), ctx.rejected());
			ClassNode mixin = header == null || !MixinPreflight.targetsOf(header, own).contains(target.name) ? null
					: modClasses.readNode(name, ClassReader.SKIP_FRAMES);
			if (mixin == null) continue;
			for (MethodNode handler : mixin.methods) {
				Annotations.all(handler).stream().filter(a -> PreflightAsm.isInjector(a.desc)).findFirst()
						.ifPresent(injector -> hooks.add(new Hook(mixin, handler, injector, own, fields(mixin, handler))));
			}
		}
		return hooks;
	}

	/**
	 * The mod's fields that a handler uses, itself or through its mixin's own methods it calls or refers to (a lambda's),
	 * each with whether it may set what the field holds: one holding an array or an object of the JDK's (a ThreadLocal, a
	 * list), other than a string, may be set through that. One read through another class's getter isn't followed.
	 */
	private static Map<String, Boolean> fields(ClassNode mixin, MethodNode handler) {
		Map<String, Boolean> fields = new HashMap<>();
		List<MethodNode> code = new ArrayList<>(List.of(handler));
		for (int i = 0; i < code.size(); i++) {
			for (AbstractInsnNode insn : code.get(i).instructions) {
				if (insn instanceof MethodInsnNode call) {
					addOwn(code, mixin, call.owner, call.name, call.desc);
				} else if (insn instanceof InvokeDynamicInsnNode indy) {
					for (Object arg : indy.bsmArgs) {
						if (arg instanceof Handle handle) addOwn(code, mixin, handle.getOwner(), handle.getName(), handle.getDesc());
					}
				} else if (insn instanceof FieldInsnNode field && !PreflightAsm.isGameClass(field.owner) && !field.owner.startsWith("java/")
						// A field the mixin shadows is the game's.
						&& (!field.owner.equals(mixin.name) || mixin.fields.stream().noneMatch(f -> f.name.equals(field.name) && Annotations.find(f, MixinNames.SHADOW) != null))) {
					boolean sets = field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC || field.desc.startsWith("[")
							|| field.desc.startsWith("Ljava/") && !field.desc.equals("Ljava/lang/String;");
					fields.merge(field.owner + "." + field.name, sets, Boolean::logicalOr);
				}
			}
		}
		return fields;
	}

	private static void addOwn(List<MethodNode> code, ClassNode mixin, String owner, String name, String desc) {
		MethodNode called = owner.equals(mixin.name) ? PreflightAsm.declared(mixin, name, desc) : null;
		if (called != null && !code.contains(called)) code.add(called);
	}

	/**
	 * Whether another injector keeps the hook where it is: one of the mod's into the split method that picks an instruction
	 * the hook would, or one of its mixin's into vanilla's whole method, or another of its parts, that doesn't go the same
	 * way.
	 */
	private static boolean heldBack(Hook hook, MethodNode part, Map<String, MethodNode> moves, List<Hook> hooks, ClassNode target) {
		MethodNode whole = PreflightAsm.declared(target, WHOLE, FRAME);
		return hooks.stream().anyMatch(other -> {
			if (other.key().equals(hook.key())) return false;
			List<MethodNode> selected = PreflightAsm.selectedMethods(other.injector(), target, other.ctx());
			if (selected.contains(part) && !Collections.disjoint(picked(hook, part), picked(other, part))) return true;
			if (other.mixin() != hook.mixin() || moves.get(other.key()) == part || selected.equals(List.of(part))) return false;
			return ReplacedMethods.mayBeInto(other.injector(), whole, other.ctx()) || selected.stream().anyMatch(m -> PARTS.contains(m.name + m.desc));
		});
	}

	/** The instructions an injector's call and field points pick in {@code method}, as far as they are judged ({@link #picks}). */
	private static Set<Integer> picked(Hook hook, MethodNode method) {
		List<AnnotationNode> slices = Annotations.list(Annotations.value(hook.injector(), "slice"));
		Set<Integer> picked = new HashSet<>();
		for (AnnotationNode at : Annotations.list(Annotations.value(hook.injector(), "at"))) {
			List<Integer> own = picks(at, slices, method, hook.ctx());
			if (own != null) picked.addAll(own);
		}
		return picked;
	}

	/** The split method the injector's own points can move to, regardless of the mod's other injectors; null where they can't. */
	private MethodNode move(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx) {
		if (!target.name.equals(GUI) || !seesOnlyTheInstruction(mixin, handler, injector)) return null;
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		List<AnnotationNode> slices = Annotations.list(Annotations.value(injector, "slice"));
		if (ats.isEmpty() || !(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.size() != 1) return null;
		List<MethodNode> selected = PreflightAsm.selectedMethods(injector, target, ctx);
		if (selected.size() != 1 || !(selected.get(0).name + selected.get(0).desc).equals(WHOLE + FRAME)) return null;
		Split split = split(target);
		if (split == null) return null;
		MethodNode part = null;
		for (AnnotationNode at : ats) {
			List<Integer> picked = picks(at, slices, split.was().method, ctx);
			if (picked == null || picked.isEmpty()) return null;
			List<Integer> counterparts = new ArrayList<>();
			for (int instruction : picked) {
				Place place = place(split.was(), instruction, split.into());
				if (place == null || part != null && part != place.method()) return null;
				part = place.method();
				counterparts.add(place.instruction());
			}
			if (!counterparts.equals(picks(at, slices, part, ctx))) return null;
		}
		return part;
	}

	/** Vanilla's method and the platform's parts of it, or null where the class has another shape or vanilla's isn't known. */
	private Split split(ClassNode target) {
		if (splitClass == target) return split;
		List<Statements> into = partsOf(target).stream().map(Statements::of).toList();
		ClassNode vanilla = into.isEmpty() ? null : vanillaClass(GUI);
		MethodNode before = vanilla == null ? null : PreflightAsm.declared(vanilla, WHOLE, FRAME);
		Statements was = before == null ? null : Statements.of(before);
		splitClass = target;
		split = was == null || into.contains(null) ? null : new Split(was, into);
		return split;
	}

	/** The parts of the platform's {@link #WHOLE}: empty unless it only calls each and the class declares every method named above. */
	private static List<MethodNode> partsOf(ClassNode target) {
		Map<String, MethodNode> declared = new HashMap<>();
		for (MethodNode m : target.methods) declared.put(m.name + m.desc, m);
		if (!declared.keySet().containsAll(PARTS) || !declared.keySet().containsAll(NEVER_RUN)) return List.of();
		List<String> called = new ArrayList<>();
		for (AbstractInsnNode insn : declared.get(WHOLE + FRAME).instructions) {
			if (insn instanceof MethodInsnNode call && call.owner.equals(GUI)) {
				called.add(call.name + call.desc);
			} else if (insn.getOpcode() >= 0 && insn.getOpcode() != Opcodes.ALOAD && insn.getOpcode() != Opcodes.RETURN) {
				return List.of();
			}
		}
		return called.equals(PARTS) ? PARTS.stream().map(declared::get).toList() : List.of();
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

	/** An instruction of a split method. */
	private record Place(MethodNode method, int instruction) {
	}

	/**
	 * Where vanilla's instruction is among the split methods: its statement is vanilla's once and theirs once, beside a
	 * statement of vanilla's code around it or under the same conditions. Null where it isn't.
	 */
	private static Place place(Statements was, int instruction, List<Statements> into) {
		int statement = was.holding(instruction);
		if (statement < 0 || !was.straight(statement)) return null;
		List<String> tokens = was.tokens.get(statement);
		List<Statements> parts = into.stream().filter(p -> !p.reading(tokens).isEmpty()).toList();
		if (was.reading(tokens).size() != 1 || parts.size() != 1 || parts.get(0).reading(tokens).size() != 1) return null;
		Statements part = parts.get(0);
		int found = part.reading(tokens).get(0);
		if (!part.straight(found)) return null;
		Map<Integer, Integer> locals = new HashMap<>();
		if (!was.sameLocals(statement, part, found, locals)) return null;
		boolean around = false;
		for (int side : new int[] {-1, 1}) {
			int a = statement + side;
			int b = found + side;
			around |= a >= 0 && a < was.size() && b >= 0 && b < part.size() && !was.leaves(a)
					&& alike(was, a, part, b, new HashMap<>(locals));
		}
		// A branch no code falls into is known by the conditions jumping to it.
		List<Integer> leads = was.leadingTo(statement);
		List<Integer> theirs = part.leadingTo(found);
		if (!around && !leads.isEmpty() && leads.size() == theirs.size()) {
			around = true;
			for (int k = 0; k < leads.size(); k++) around &= sameCondition(was, leads.get(k), part, theirs.get(k), locals);
		}
		return around ? new Place(part.method, part.instruction(found, was.offset(statement, instruction))) : null;
	}

	/**
	 * Whether two statements read alike, run from their start to their end, and use their locals as {@code locals} has
	 * them; one it doesn't have yet is added.
	 */
	private static boolean alike(Statements was, int statement, Statements part, int found, Map<Integer, Integer> locals) {
		return was.straight(statement) && part.straight(found) && was.tokens.get(statement).equals(part.tokens.get(found))
				&& was.sameLocals(statement, part, found, locals);
	}

	/** Whether two jumps are on the same condition, with the conditions right before them ({@code ||} jumps past the last). */
	private static boolean sameCondition(Statements was, int statement, Statements part, int found, Map<Integer, Integer> locals) {
		while (was.isCondition(statement) && part.isCondition(found)) {
			if (!alike(was, statement, part, found, locals)) return false;
			statement--;
			found--;
			if (!was.isCondition(statement) && !part.isCondition(found)) return true;
		}
		return false;
	}

	/** A method's statements: the runs of instructions from an empty operand stack to the next. */
	private static final class Statements {
		final MethodNode method;
		/** Each statement's real instructions, as indices into the method's. */
		private final List<List<Integer>> statements;
		private final List<List<String>> tokens;
		private final Set<LabelNode> entered;

		private Statements(MethodNode method, List<List<Integer>> statements) {
			this.method = method;
			this.statements = statements;
			this.tokens = statements.stream().map(s -> s.stream().map(i -> PatchAlignment.token(method.instructions.get(i))).toList()).toList();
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

		/** Whether the statement ends in a conditional jump. */
		boolean isCondition(int statement) {
			if (statement < 0) return false;
			AbstractInsnNode last = method.instructions.get(instruction(statement, length(statement) - 1));
			return last instanceof JumpInsnNode && last.getOpcode() != Opcodes.GOTO;
		}

		/** The statements reading as {@code tokens} do. */
		List<Integer> reading(List<String> tokens) {
			return IntStream.range(0, size()).filter(i -> this.tokens.get(i).equals(tokens)).boxed().toList();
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
