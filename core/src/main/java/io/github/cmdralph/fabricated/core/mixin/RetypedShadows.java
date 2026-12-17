package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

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
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;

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
 * vanilla's field, whatever the mixin then does with what it read. A bridge without one gives the platform's own object
 * (a mob bucket's entity type, a brewing mix's potions, from the platform's supplier or holders), or a stand-in for the
 * platform's value (the providers by raw id, a view of Forge's map by id): true to vanilla's field at each use, as its
 * accessors' callers have it (CORPUS-37), but not across a change between two uses (raw ids remapped, which the view's
 * keys follow and vanilla's map's don't). A getter the in-game mod marks so ({@link StandInBridge}) gives a stand-in,
 * and so may one giving a map, a collection, an iterable, an iterator or a stream ({@link #container}), as a view or a
 * copy of the platform's value would be: it counts as one, marked or not, so a mark left off it leaves out more mixins,
 * not fewer. So there, the repair takes only reads whose value is used at once: of the platform's own object, as the
 * receiver of any call; of a stand-in, as the receiver of one of the calls {@link #AT_ONCE} names (an element's lookup
 * or change, its count, a membership test, a pass over its elements, a write through its lookups, puts and removals, as
 * {@code computeIfAbsent}, {@code merge}, {@code putAll} or {@code clear}), or of a call giving a view of its values or
 * keys, an iterator over them or a stream of them, which the code reads at once in turn (an iterator or a stream a loop
 * keeps in a local is followed to each read of the local), or copied into one of the JDK's collections or maps
 * ({@link #COPIES}). It refuses a mixin that stores what it read, passes it on or returns it, keeps a view of it, an
 * iterator or a stream over it, or makes another call on it: Fabric API's registry sync hands the providers to its
 * tracker, which re-keys them by raw id when the ids are remapped, and would re-key the view's keys, which have already
 * followed. That includes asking for its entries, or replacing its values through them ({@code replaceAll}), as a
 * stand-in's entries may not write the platform's value where vanilla's map's write theirs: the particle providers'
 * refuse {@code setValue} (fastutil's {@code BasicEntry}). A write there has no setter to call, and is refused too.
 * What's refused stays left out, as before, the report saying why ({@link #refusal}).
 */
final class RetypedShadows {
	/** The repair made: the bridge methods the mixin's reads and writes call, and how many of each it changed. */
	record Bridged(String getter, String setter, int reads, int writes) {
	}

	/**
	 * What a value the repair follows is: what a bridge without a setter gives, the platform's own object or a stand-in
	 * for its value, or a view of the stand-in's values or keys or an iterator over them, or a stream of them.
	 */
	private enum Held {
		OBJECT, STAND_IN, VIEW, STREAM
	}

	/**
	 * The calls on a stand-in, a view of it or a stream of one that use it at once, keeping nothing of it: what they
	 * return is an element, a count, an answer or nothing, never a view of the stand-in (a key set, its values, an
	 * iterator), which could be kept across a change of what the stand-in follows as the stand-in itself could. On the
	 * stand-in, an element's lookup or change, its count, a membership test, a pass over its elements, and the writes a
	 * map makes through its own lookups, puts and removals (fastutil's {@code computeIfAbsent}, {@code compute},
	 * {@code computeIfPresent}, {@code merge} and {@code putAll}, on Forge 43's and 47's), or its own {@code clear}; on a
	 * view or an iterator, its count, a membership test, a pass over its elements, a copy into an array, the next element
	 * and whether there is one; on a stream, an operation ending it.
	 */
	private static final Map<Held, Set<String>> AT_ONCE = Map.of(
			Held.STAND_IN, Set.of("get", "getOrDefault", "containsKey", "containsValue", "contains", "size", "isEmpty", "forEach", "put",
					"putIfAbsent", "putAll", "add", "remove", "replace", "compute", "computeIfAbsent", "computeIfPresent", "merge", "clear"),
			Held.VIEW, Set.of("size", "isEmpty", "contains", "containsAll", "forEach", "forEachRemaining", "toArray", "hasNext", "next"),
			Held.STREAM, Set.of("forEach", "forEachOrdered", "toArray", "toList", "collect", "reduce", "count", "sum", "average", "min", "max",
					"summaryStatistics", "anyMatch", "allMatch", "noneMatch", "findFirst", "findAny"));

	/** The calls on a stand-in that give a view of its values or keys, or an iterator over its elements. */
	private static final Set<String> VIEWS = Set.of("values", "keySet", "iterator");

	/** The calls on a stream that give another stream of its elements, or of what they map to. */
	private static final Set<String> STREAM_STEPS = Set.of("filter", "map", "mapToObj", "mapToInt", "mapToLong", "mapToDouble", "flatMap", "boxed",
			"asLongStream", "asDoubleStream", "distinct", "sorted", "peek", "limit", "skip", "takeWhile", "dropWhile", "sequential", "parallel",
			"unordered");

	/**
	 * The JDK's collections and maps whose constructor taking one collection or map copies its elements at once and keeps
	 * nothing of it, as {@code List.copyOf}, {@code Set.copyOf} and {@code Map.copyOf} do.
	 */
	private static final Set<String> COPIES = Set.of("java/util/ArrayList", "java/util/LinkedList", "java/util/ArrayDeque", "java/util/HashSet",
			"java/util/LinkedHashSet", "java/util/TreeSet", "java/util/HashMap", "java/util/LinkedHashMap", "java/util/TreeMap");

	/** The JDK's types of objects holding or going over others: maps, collections, iterables, iterators and streams. */
	private static final Set<String> CONTAINERS = Set.of("java/util/Map", "java/util/Collection", "java/lang/Iterable", "java/util/Iterator",
			"java/util/stream/BaseStream");

	private RetypedShadows() {
	}

	/**
	 * Points the mixin's reads and writes of the shadowed field at the bridge and drops the shadow, where every target
	 * lacks the field as the mixin declares it and has the bridge, and the rule above allows it; returns what it changed,
	 * or null and changes nothing.
	 *
	 * @param name  the field's name, as the mixin's refmap resolves it
	 * @param desc  the field's descriptor, as the mixin's refmap resolves it
	 * @param types the classes pre-flight reads (the game's, the platform's, the libraries'), by internal name; null for
	 *              one it doesn't have
	 * @param user  another class of the mod that names the mixin, by internal name, or null where none does
	 */
	static Bridged repair(ClassNode mixin, FieldNode field, String name, String desc, List<ClassNode> targets,
			Function<String, ClassIndex.ClassInfo> types, Supplier<String> user) {
		Plan plan = plan(mixin, field, name, desc, targets, types, user);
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
	static String refusal(ClassNode mixin, FieldNode field, String name, String desc, List<ClassNode> targets,
			Function<String, ClassIndex.ClassInfo> types, Supplier<String> user) {
		Plan plan = plan(mixin, field, name, desc, targets, types, user);
		return plan == null ? null : plan.refused();
	}

	/** Whether the class has a bridge of the field: where it has none, {@link #refusal} has nothing to say. */
	static boolean bridges(ClassNode target, String name, String desc) {
		return publicInstance(target, MixinNames.BRIDGE_GETTER + name, "()" + desc) != null;
	}

	/** The bridge's methods, and why the repair refuses the mixin, or null where it doesn't; null where there's no bridge. */
	private record Plan(String getter, String setter, String refused) {
	}

	private static Plan plan(ClassNode mixin, FieldNode field, String name, String desc, List<ClassNode> targets,
			Function<String, ClassIndex.ClassInfo> types, Supplier<String> user) {
		if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || (field.access & Opcodes.ACC_STATIC) != 0 || targets.isEmpty()
				|| Annotations.find(field, MixinNames.SHADOW) == null) {
			return null;
		}
		String getter = MixinNames.BRIDGE_GETTER + name;
		String setter = MixinNames.BRIDGE_SETTER + name;
		boolean settable = true;
		boolean marked = false;
		for (ClassNode target : targets) {
			if (target.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(desc))) return null;
			MethodNode get = publicInstance(target, getter, "()" + desc);
			if (get == null) return null;
			settable &= publicInstance(target, setter, "(" + desc + ")V") != null;
			marked |= Annotations.find(get, MixinNames.STAND_IN_BRIDGE) != null;
		}
		String bridge = targets.get(0).name.replace('/', '.') + "." + getter;
		// A class nested in the mixin, or a mixin extending it, may use the field too, and would find none once the shadow is
		// dropped. No other class of a mod names a mixin, so one that does counts, whatever it uses.
		String other = user.get();
		if (other != null) {
			return new Plan(getter, setter, "the mod's class " + other.replace('/', '.') + ", which names this mixin, may use the field too, which"
					+ " Fabricated doesn't follow, so its bridge (" + bridge + ") doesn't serve the shadow");
		}
		boolean standIn = !settable && (marked || container(desc, types));
		Held held = standIn ? Held.STAND_IN : Held.OBJECT;
		int[] steps = {MAX_STEPS};
		for (MethodNode method : mixin.methods) {
			Uses uses = null;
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
				if (uses == null) uses = new Uses(method, steps);
				String escape = uses.escape(insn, held);
				if (escape == null) continue;
				return new Plan(getter, setter, "Fabricated's bridge of it (" + bridge + ") gives " + (marked
						? "a stand-in for the platform's value, true to vanilla's field at each use"
						: standIn ? "a " + Type.getType(desc).getClassName() + ", which may be a stand-in for the platform's value, true to vanilla's"
								+ " field at each use"
						: "the platform's own object, as vanilla's field holds it") + ", and the mixin " + escape);
			}
		}
		return new Plan(getter, setter, null);
	}

	/**
	 * Whether a getter of that descriptor gives a container ({@link #CONTAINERS}), or may: its type is one, or extends or
	 * implements one (fastutil's maps, for one), as far as the classes pre-flight reads tell, or has a supertype they
	 * don't have, which may be one. An array or a primitive isn't.
	 */
	private static boolean container(String desc, Function<String, ClassIndex.ClassInfo> types) {
		Type type = Type.getType(desc);
		if (type.getSort() != Type.OBJECT) return false;
		Set<String> seen = new HashSet<>();
		ArrayDeque<String> queue = new ArrayDeque<>(List.of(type.getInternalName()));
		while (!queue.isEmpty()) {
			String name = queue.poll();
			if (CONTAINERS.contains(name)) return true;
			if (name.equals("java/lang/Object") || !seen.add(name)) continue;
			ClassIndex.ClassInfo info = types.apply(name);
			if (info == null) return true;
			if (info.superName() != null) queue.add(info.superName());
			queue.addAll(info.interfaces());
		}
		return false;
	}

	private static boolean isUse(AbstractInsnNode insn, ClassNode mixin, FieldNode field) {
		return insn instanceof FieldInsnNode f && (f.getOpcode() == Opcodes.GETFIELD || f.getOpcode() == Opcodes.PUTFIELD) && f.owner.equals(mixin.name)
				&& f.name.equals(field.name) && f.desc.equals(field.desc);
	}

	/** The target's public instance method of that name and descriptor, or null where it declares none. */
	private static MethodNode publicInstance(ClassNode target, String name, String desc) {
		MethodNode m = PreflightAsm.declared(target, name, desc);
		return m != null && (m.access & Opcodes.ACC_PUBLIC) != 0 && (m.access & Opcodes.ACC_STATIC) == 0 ? m : null;
	}

	/**
	 * The most instructions {@link Uses} goes through for one shadow, a call counting for more the longer its descriptor,
	 * which each look at it reads: far more than a mixin's uses of a field take, and a bound on those of a class made to
	 * take long (SEC-12).
	 */
	private static final int MAX_STEPS = 1_000_000;

	/** A local variable holding a view, an iterator or a stream. */
	private record Local(int var, Held held) {
	}

	/** What one method of a mixin does with the values it reads through a bridge without a setter. */
	private static final class Uses {
		private final MethodNode method;
		private final String in;
		private final Set<LabelNode> joins;
		/** The locals followed, or to follow: each once, whichever reads are kept in it. */
		private final Set<Local> locals = new HashSet<>();
		private final ArrayDeque<Local> pending = new ArrayDeque<>();
		/** The instructions left to go through, shared by the mixin's methods. */
		private final int[] steps;

		Uses(MethodNode method, int[] steps) {
			this.method = method;
			this.in = " in " + method.name + method.desc;
			this.joins = joins(method);
			this.steps = steps;
		}

		/**
		 * What the code does with the value an instruction puts on the stack, where it doesn't use it at once as
		 * {@code held} allows, said with the method it is in and why that is refused; null where it is used at once. A
		 * view, an iterator or a stream of it kept in a local is followed to each read of the local.
		 */
		String escape(AbstractInsnNode push, Held held) {
			String escape = follow(push, held);
			while (escape == null && !pending.isEmpty()) {
				Local local = pending.poll();
				for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null && escape == null; insn = insn.getNext()) {
					if (--steps[0] < 0) return tooMuch(local.held());
					if (insn instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == local.var()) escape = follow(load, local.held());
				}
			}
			return escape;
		}

		/**
		 * {@link #escape} for one value on the stack: followed instruction by instruction, counting the values put above
		 * it, up to the one taking it off, and on to what a call on it that gives a view of it, an iterator or a stream
		 * gives. A copy into a new collection or map of the JDK's ({@link #copies}) uses it at once. Anything this can't
		 * follow (a jump, a label something jumps to, a copy on the stack, an instruction whose count of values it doesn't
		 * know) counts as keeping it.
		 */
		private String follow(AbstractInsnNode push, Held held) {
			int above = 0;
			for (AbstractInsnNode insn = push.getNext(); insn != null; insn = insn.getNext()) {
				steps[0] -= insn instanceof MethodInsnNode call ? 1 + call.desc.length() / 64
						: insn instanceof InvokeDynamicInsnNode indy ? 1 + indy.desc.length() / 64 : 1;
				if (steps[0] < 0) return tooMuch(held);
				if (insn.getOpcode() < 0) {
					if (insn instanceof LabelNode label && joins.contains(label)) return "reads it where its code branches" + in + ", which Fabricated doesn't follow";
					continue;
				}
				if (insn instanceof MethodInsnNode call && call.getOpcode() != Opcodes.INVOKESTATIC && call.getOpcode() != Opcodes.INVOKESPECIAL
						&& Type.getArgumentTypes(call.desc).length == above) {
					if (held == Held.OBJECT || AT_ONCE.get(held).contains(call.name)) return null;
					Held gives = gives(held, call.name);
					if (gives == null) return called(call, held);
					held = gives;
					above = 0;
					continue;
				}
				if (above == 0 && held != Held.OBJECT && copies(insn)) return null;
				if (insn.getOpcode() == Opcodes.DUP && above > 0) {
					above++;
					continue;
				}
				if ((held == Held.VIEW || held == Held.STREAM) && above == 0 && insn.getOpcode() == Opcodes.ASTORE) {
					Local local = new Local(((VarInsnNode) insn).var, held);
					if (locals.add(local)) pending.add(local);
					return null;
				}
				String what = what(held);
				int[] effect = effect(insn);
				if (effect == null) return "uses " + what + " in a way Fabricated doesn't follow" + in;
				if (effect[0] > above) {
					String kept = insn instanceof MethodInsnNode call ? "passes " + what + " to " + call.owner.replace('/', '.') + "." + call.name
							: insn instanceof InvokeDynamicInsnNode ? "captures " + what + " in a lambda"
							: insn.getOpcode() == Opcodes.PUTFIELD || insn.getOpcode() == Opcodes.PUTSTATIC ? "stores " + what + " in a field"
							: insn.getOpcode() >= Opcodes.ISTORE && insn.getOpcode() <= Opcodes.ASTORE ? "keeps " + what + " in a local"
							: null;
					if (kept == null) return "uses " + what + " otherwise than as a call's receiver" + in + ", which Fabricated doesn't follow";
					return kept + in + (held == Held.OBJECT ? ", which Fabricated doesn't follow"
							: ", which could keep it past a change of what the stand-in follows (the ids it is keyed by)");
				}
				above += effect[1] - effect[0];
			}
			return "uses " + what(held) + " in a way Fabricated doesn't follow" + in;
		}

		private String tooMuch(Held held) {
			return "uses " + what(held) + in + " in more code than Fabricated follows";
		}

		/** Why a call on the value followed isn't taken. */
		private String called(MethodInsnNode call, Held held) {
			if (held == Held.STAND_IN && (call.name.equals("entrySet") || call.name.endsWith("EntrySet"))) {
				return "calls " + call.name + " on what it reads" + in + ", whose entries may not write the platform's value as vanilla's map's do (setValue)";
			}
			if (held == Held.STAND_IN && call.name.equals("replaceAll")) {
				return "calls replaceAll on what it reads" + in + ", which writes through its entries, which may not write the platform's value as"
						+ " vanilla's map's do (setValue)";
			}
			return "calls " + call.name + " on " + what(held) + in + ", a call Fabricated doesn't know to use it at once";
		}
	}

	/** What a call of that name on the value gives that the repair follows in turn, or null. */
	private static Held gives(Held held, String call) {
		return switch (held) {
			case STAND_IN -> VIEWS.contains(call) ? Held.VIEW : null;
			case VIEW -> call.equals("iterator") ? Held.VIEW : call.equals("stream") || call.equals("parallelStream") ? Held.STREAM : null;
			case STREAM -> call.equals("iterator") ? Held.VIEW : STREAM_STEPS.contains(call) ? Held.STREAM : null;
			case OBJECT -> null;
		};
	}

	private static String what(Held held) {
		return switch (held) {
			case VIEW -> "a view of what it reads";
			case STREAM -> "a stream of what it reads";
			case OBJECT, STAND_IN -> "what it reads";
		};
	}

	/**
	 * Whether the instruction copies the collection or map on top of the stack into a new one of the JDK's, at once:
	 * {@link #COPIES}' constructors, or {@code List.copyOf}, {@code Set.copyOf} or {@code Map.copyOf}.
	 */
	private static boolean copies(AbstractInsnNode insn) {
		if (!(insn instanceof MethodInsnNode call)) return false;
		Type[] args = Type.getArgumentTypes(call.desc);
		if (args.length != 1 || !args[0].getDescriptor().equals("Ljava/util/Collection;") && !args[0].getDescriptor().equals("Ljava/util/Map;")) {
			return false;
		}
		return call.getOpcode() == Opcodes.INVOKESPECIAL && call.name.equals("<init>") && COPIES.contains(call.owner)
				|| call.getOpcode() == Opcodes.INVOKESTATIC && call.name.equals("copyOf")
						&& (call.owner.equals("java/util/List") || call.owner.equals("java/util/Set") || call.owner.equals("java/util/Map"));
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
