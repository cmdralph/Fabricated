package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.bytecode.InstalledClasses;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding.Severity;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Mixins that Mixin would reject but that can be pointed at what the game really has, before pre-flight checks them
 * ({@link MixinPreflight#repairs}). The injector repairs run in one order ({@link #injectorRepairs}), each from its
 * family's class: lambdas ({@link LambdaRepairs}), overloads ({@link OverloadRepairs}), calls ({@link CallRepairs}),
 * constructors ({@link ConstructorRepairs}), locals and arguments ({@link LocalRepairs}), code the platform never runs
 * ({@link SkippedCode}); the class-level and member repairs (injection points made single, anonymous classes, accessors
 * and shadows of captured variables, accessors of methods the game declares) are here, and the guard of a registry
 * freeze handler ({@link #earlyFreezeGuard}).
 */
final class MixinRepairs extends PreflightPart {
	private final MixinPreflight checker;
	private final LambdaRepairs lambdas = new LambdaRepairs(classes);
	private final CallRepairs calls = new CallRepairs(classes);
	private final OverloadRepairs overloads = new OverloadRepairs(classes, calls);
	private final ConstructorRepairs constructors = new ConstructorRepairs(classes);
	private final LocalRepairs locals = new LocalRepairs(classes);
	private final SkippedCode skipped = new SkippedCode(classes);
	private final ReplacedMethods replacedMethods = new ReplacedMethods(classes);
	/** Whether the mixin being repaired has a group's sole alternative its repairs gave more injections than the group allows. */
	private boolean overGroupMax;

	/** @param checker the run's checker, which judges whether a mixin fits a target */
	MixinRepairs(PreflightClasses classes, MixinPreflight checker) {
		super(classes);
		this.checker = checker;
	}

	/** {@link MixinPreflight#repairs}: the mixin classes rewritten, by class file name; each repair reported. */
	Map<String, byte[]> repairs(String configName, MixinConfigFile config, Refmap refmap, Set<String> skip,
			List<PreflightFinding> out) {
		Map<String, byte[]> repaired = new TreeMap<>();
		for (String mixin : config.mixinsFor(clientSide)) {
			if (skip.contains(mixin)) continue;
			// A group's sole alternative that its repairs give more injections than the group allows is left as the mod has it:
			// the mixin is repaired again, from its bytes, without it (soleAlternative).
			while (true) {
				Map<String, byte[]> made = new TreeMap<>();
				List<PreflightFinding> found = new ArrayList<>();
				overGroupMax = false;
				repairMixin(configName, config, refmap, config.internalName(mixin), made, found);
				if (overGroupMax) continue;
				repaired.putAll(made);
				out.addAll(found);
				break;
			}
		}
		return repaired;
	}

	/** Repairs one mixin of a config ({@link #repairs}), its rewritten classes put in {@code repaired}, each repair reported. */
	private void repairMixin(String configName, MixinConfigFile config, Refmap refmap, String internal, Map<String, byte[]> repaired,
			List<PreflightFinding> out) {
		ClassNode node = modClasses.readNode(internal, 0);
		if (node == null) return;
		Context ctx = new Context(configName, internal.replace('/', '.'), config, refmap, false, false, false, Map.of(), Set.of(), out, null, loader,
				new java.util.HashSet<>());
		boolean changed = false;
		// First, as it takes the constructor from the mixin parsed again.
		List<String> outlined = restrictsInitialisers ? Initialisers.outline(node, () -> modClasses.readNode(internal, ClassReader.EXPAND_FRAMES)) : List.of();
		if (!outlined.isEmpty()) {
			changed = true;
			out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "The initialisers of its field(s) " + String.join(", ", outlined)
					+ " branch or load or store an array element, which " + loader + "'s Mixin refuses as it merges them into the constructors of"
					+ " its target; each value is computed by a method the mixin adds (fabricated$init$<field>), as Fabric's Mixin merges them (PRE-28)", ""));
		}
		for (String moved : anonymousTargetRepairs(node, ctx)) {
			changed = true;
			out.add(new PreflightFinding(Severity.WARN, configName, ctx.mixinDotted(), "Target class " + moved, ""));
		}
		// Before anything that reads the handlers' descriptors.
		List<String> named = MixinPreflight.targetsOf(node, ctx);
		int retargeted = named.size() == 1 && !copiesInnerClasses(node, config) ? SelfTypeRepairs.retarget(node, named.get(0)) : 0;
		if (retargeted > 0) {
			changed = true;
			out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), retargeted + " descriptor(s) of the mixin name its own class "
					+ "where Mixin needs its target's; they name " + named.get(0).replace('/', '.') + ", as Fabric's Mixin does as it merges a mixin", ""));
		}
		independent.put(node, MixinPreflight.independentHandlers(node, classes::gameTarget));
		classes.stateGroups.put(node, MixinPreflight.stateGroups(node));
		changed |= singleInjectionPoints(node);
		Set<String> unfound = withoutUnfoundLocals(node);
		if (!unfound.isEmpty()) {
			changed = true;
			out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "The debug tables of the mixin's methods name local "
					+ "variables of " + String.join(", ", unfound.stream().map(t -> t.replace('/', '.')).toList()) + ", not found on this side, "
					+ "which " + loader + "'s Mixin stops on as it applies the mixin; those locals are left out of the tables, which only "
					+ "debuggers read (LVT-1)", ""));
		}
		List<ClassNode> targets = new ArrayList<>();
		for (String target : MixinPreflight.targetsOf(node, ctx)) {
			ClassNode targetNode = gameTarget(target);
			if (targetNode == null) {
				targets = List.of();
				break;
			}
			targets.add(targetNode);
		}
		if (targets.isEmpty()) {
			// Not a game class's: only the injection points are made single.
			if (changed) repaired.put(internal + ".class", write(node));
			return;
		}
		for (String values : extensibleValuesRepair(node, targets, ctx)) {
			changed = true;
			out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), values + ", which stops the game as the enum loads: "
					+ loader + " makes the enum extensible, and its enum extender, which runs after Mixin, finds the array only while it is "
					+ "final (\"could not find $VALUES\"). It is no longer @Mutable: the extender makes the array writable itself, for the "
					+ "mixin's writes too (ENUM-8)", ""));
		}
		for (MethodNode method : List.copyOf(node.methods)) {
			MemberRef inherited = inheritedShadowRepair(node, method, targets, ctx);
			if (inherited == null) continue;
			changed = true;
			out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "@Shadow method " + inherited.name() + inherited.desc()
					+ " is one " + targets.get(0).name.replace('/', '.') + " inherits from " + inherited.owner().replace('/', '.') + ", and "
					+ loader + "'s Mixin finds a @Shadow method only among the target's own; the shadow is dropped, so the mixin's calls of "
					+ "it reach the inherited method (CORPUS-84)", ""));
		}
		List<MethodNode> bridges = new ArrayList<>();
		List<MethodNode> kept = new ArrayList<>();
		for (MethodNode method : node.methods) {
			for (AnnotationNode ann : Annotations.all(method)) {
				if (PreflightAsm.isInjector(ann.desc) && repairInjector(new RepairSite(node, method, ann, targets, ctx, bridges), out)) changed = true;
			}
			if (superOnlyIntrinsic(node, method, targets)) {
				kept.add(method);
				changed = true;
				out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "@Intrinsic " + method.name + method.desc
						+ " only calls the superclass's method, and " + targets.get(0).name.replace('/', '.') + " already declares it (added by "
						+ loader + " or this Minecraft version), which Mixin rejects in a class mixin; the target's own method is kept, "
						+ "as @Intrinsic keeps a method its target has (CORPUS-69)", ""));
				continue;
			}
			if ((node.access & Opcodes.ACC_INTERFACE) == 0 || (method.access & Opcodes.ACC_STATIC) != 0) continue;
			AnnotationNode accessor = Annotations.find(method, MixinNames.ACCESSOR);
			String kind = accessor != null ? "@Accessor" : Annotations.find(method, MixinNames.INVOKER) != null ? "@Invoker" : null;
			if (kind == null) continue;
			if (targets.stream().allMatch(t -> declaresInstance(t, method.name, method.desc))) {
				if (method.visibleAnnotations != null) method.visibleAnnotations.removeIf(MixinRepairs::isAccessorAnnotation);
				if (method.invisibleAnnotations != null) method.invisibleAnnotations.removeIf(MixinRepairs::isAccessorAnnotation);
				if (method.visibleAnnotations == null) method.visibleAnnotations = new ArrayList<>();
				method.visibleAnnotations.add(new AnnotationNode(MixinNames.SHADOW));
				method.access |= Opcodes.ACC_SYNTHETIC;
				changed = true;
				boolean madePublic = false;
				for (ClassNode t : targets) {
					if (declaresPublicInstance(t, method.name, method.desc)) continue;
					widened.add("public " + t.name.replace('/', '.') + " " + method.name + method.desc);
					madePublic = true;
				}
				out.add(new PreflightFinding(Severity.WARN, configName, ctx.mixinDotted(), kind + " " + method.name + method.desc
						+ " already exists " + (madePublic ? "" : "publicly ") + "in " + targets.get(0).name.replace('/', '.')
						+ " (added by " + loader + " or this Minecraft version); the mixin uses that method instead of generating one"
						+ (madePublic ? ", made public for it" : ""), ""));
			} else if (accessor != null) {
				String field = capturedFieldRepair(method, accessor, targets, ctx);
				if (field != null) {
					changed = true;
					out.add(new PreflightFinding(Severity.WARN, configName, ctx.mixinDotted(), "@Accessor " + method.name + method.desc
							+ " targets the captured variable field " + field + " in " + targets.get(0).name.replace('/', '.')
							+ ", which this game build names differently", ""));
					continue;
				}
				String bridge = retypedFieldBridge(method, accessor, targets, ctx);
				if (bridge == null) continue;
				changed = true;
				out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "@Accessor " + method.name + method.desc
						+ " targets a field " + loader + " gave another type or replaced in " + targets.get(0).name.replace('/', '.') + "; it invokes "
						+ bridge + ", which Fabricated adds there to " + (bridge.startsWith(MixinNames.BRIDGE_SETTER) ? "set" : "get")
						+ " what vanilla's field holds, as vanilla's type (CORPUS-37, CORPUS-94)", ""));
			} else {
				ChangedMethod bridged = changedMethodBridge(method, Annotations.find(method, MixinNames.INVOKER), targets, ctx);
				if (bridged == null) continue;
				changed = true;
				out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), bridged.fixed().isEmpty()
						? "@Invoker " + method.name + method.desc + " targets a method " + loader + " gave other parameters in "
								+ targets.get(0).name.replace('/', '.') + "; it invokes " + bridged.bridge() + ", which Fabricated adds there to call "
								+ loader + "'s method as vanilla's does (LEAVE-5)"
						: fixedBridgeNote(method, bridged), ""));
			}
		}
		// The unique fields renamed, keyed name:desc as the mixin had them, for its nested classes' uses (CORPUS-95).
		Map<String, String> uniqueRenames = new TreeMap<>();
		// The target's fields a shadow of was looked at for a bridge: one shadow of each is, as each look goes through the
		// mixin's code (SEC-12). A second one stays left out.
		Set<String> shadowedFields = new HashSet<>();
		for (FieldNode field : List.copyOf(node.fields)) {
			String captured = capturedShadowRepair(node, field, targets, ctx);
			if (captured != null) {
				changed = true;
				out.add(new PreflightFinding(Severity.WARN, configName, ctx.mixinDotted(), "@Shadow field " + captured + " is a captured variable field of "
						+ targets.get(0).name.replace('/', '.') + ", which this game build names " + field.name + "; the mixin uses that", ""));
				continue;
			}
			InstalledClasses.AddedMember shared = sharedFieldRepair(field, targets, ctx);
			if (shared != null) {
				changed = true;
				out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "@Shadow field " + field.name + " is one "
						+ MixinPreflight.addedBy(shared) + " adds to " + targets.get(0).name.replace('/', '.') + ", and " + loader + "'s Mixin finds "
						+ "a @Shadow field only among the target's own; the mixin declares the field as that mixin does, which Mixin merges with "
						+ "it into one field, as Fabric's Mixin binds the shadow to it (CORPUS-74)", ""));
				continue;
			}
			MemberRef shadowed = MemberRef.parse(ctx.resolve(field.name));
			String shadowedName = shadowed.nameOr(field.name);
			String shadowedDesc = shadowed.fieldDescOr(field.desc);
			RetypedShadows.Bridged bridged = Annotations.find(field, MixinNames.SHADOW) == null || !shadowedFields.add(shadowedName + ":" + shadowedDesc) ? null
					: RetypedShadows.repair(node, field, shadowedName, shadowedDesc, targets, classes::info, () -> classes.classNaming(node.name));
			if (bridged != null) {
				changed = true;
				boolean writes = bridged.setter() != null;
				out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "@Shadow field " + shadowedName + " is one " + loader
						+ " gave another type or replaced in " + targets.get(0).name.replace('/', '.') + "; the mixin's " + bridged.reads() + " read(s)"
						+ (writes ? " and " + bridged.writes() + " write(s)" : "") + " of it call " + bridged.getter() + (writes ? " and " + bridged.setter() : "")
						+ ", which Fabricated adds there to get" + (writes ? " and set" : "") + " what vanilla's field holds, as vanilla's type (CORPUS-123)", ""));
				continue;
			}
			String unique = field.name;
			InstalledClasses.AddedMember other = uniqueFieldRepair(node, field, targets);
			if (other != null) {
				changed = true;
				uniqueRenames.put(unique + ":" + field.desc, field.name);
				out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "@Unique field " + unique + " is also one "
						+ MixinPreflight.addedBy(other) + " adds to " + targets.get(0).name.replace('/', '.') + ", and " + loader + "'s Mixin "
						+ "would merge the two into one field the mixins share; it is renamed " + field.name + ", so it stays the mixin's own, "
						+ "as Fabric's Mixin renames it (CORPUS-95)", ""));
				continue;
			}
			if (!platformFinalFieldRepair(node, field, targets)) continue;
			changed = true;
			out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), "Field " + field.name + " is the mixin's own, and "
					+ targets.get(0).name.replace('/', '.') + " already declares it final (added by " + loader + " or this Minecraft version): "
					+ "Mixin merges the two, and the mixin's writes of the final field outside a constructor would fail; it is declared "
					+ "@Shadow @Final @Mutable, so Mixin makes the field writable, as the mixin's own is on Fabric (CORPUS-101)", ""));
		}
		if (!uniqueRenames.isEmpty()) repaired.putAll(nestedFieldRenames(node, config, uniqueRenames));
		node.methods.removeAll(kept);
		node.methods.addAll(bridges);
		if ((node.access & Opcodes.ACC_INTERFACE) != 0 && !interfaceInjectors) {
			// After the injector repairs, which may point the selectors elsewhere (INTERFACE-1).
			for (MethodNode method : List.copyOf(node.methods)) {
				AnnotationNode injector = Annotations.all(method).stream().filter(a -> PreflightAsm.isInjector(a.desc)).findFirst().orElse(null);
				if (injector == null) continue;
				String handler = "@" + PreflightAsm.simpleName(injector.desc) + " handler " + method.name + method.desc + " is an injector in an"
						+ " interface mixin, which " + loader + "'s Mixin doesn't apply (Mixin does from 0.8.6)";
				String refused = InterfaceInjects.mark(node, method, injector, targets, ctx::resolve, config.defaultRequire());
				if (refused == null) changed = true;
				out.add(new PreflightFinding(Severity.INFO, configName, ctx.mixinDotted(), refused == null
						? handler + "; Fabricated applies it as the mixin applies, as Mixin would (INTERFACE-1)"
						: handler + "; Fabricated applies " + InterfaceInjects.APPLIED + " itself, but not this one: " + refused + " (INTERFACE-1)", ""));
			}
		}
		if (changed) repaired.put(internal + ".class", write(node));
	}

	/**
	 * Whether a method of a class mixin is an {@code @Intrinsic} (not displacing) that only calls its superclass's method of
	 * the same name and descriptor with its own arguments, and every target declares that method, not static nor
	 * abstract (Lithium's {@code setCachedState} of the chest, which Forge 47 patches the chest to override: CORPUS-69).
	 * Mixin then throws ({@code MixinApplicatorStandard.mergeIntrinsic}: an {@code @Intrinsic} not synthetic is taken for
	 * a renamed interface method), where {@code @Intrinsic} means to keep the target's method; and where the target has
	 * none, the method only stands in for the superclass's, so dropping it loses nothing either way.
	 */
	static boolean superOnlyIntrinsic(ClassNode mixin, MethodNode method, List<ClassNode> targets) {
		if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || mixin.superName == null || method.name.startsWith("<")
				|| (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_NATIVE)) != 0
				|| !method.tryCatchBlocks.isEmpty()) {
			return false;
		}
		AnnotationNode intrinsic = Annotations.find(method, MixinNames.INTRINSIC);
		if (intrinsic == null || Boolean.TRUE.equals(Annotations.value(intrinsic, "displace"))) return false;
		for (AnnotationNode ann : Annotations.all(method)) {
			// No other of Mixin's or MixinExtras' (an injector, a shadow); others (nullability's) change nothing here.
			if (!ann.desc.equals(MixinNames.INTRINSIC) && (ann.desc.startsWith("Lorg/spongepowered/") || ann.desc.startsWith("Lcom/llamalad7/"))) {
				return false;
			}
		}
		for (ClassNode target : targets) {
			MethodNode own = PreflightAsm.declared(target, method.name, method.desc);
			if (own == null || (own.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) != 0) return false;
		}
		// The code, past labels, line numbers and frames: this, each argument in order, the superclass's method, return.
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() >= 0) code.add(insn);
		}
		Type[] arguments = Type.getArgumentTypes(method.desc);
		if (code.size() != arguments.length + 3) return false;
		if (!(code.get(0) instanceof VarInsnNode self) || self.getOpcode() != Opcodes.ALOAD || self.var != 0) return false;
		int slot = 1;
		for (int i = 0; i < arguments.length; i++) {
			if (!(code.get(1 + i) instanceof VarInsnNode load) || load.getOpcode() != arguments[i].getOpcode(Opcodes.ILOAD) || load.var != slot) return false;
			slot += arguments[i].getSize();
		}
		if (!(code.get(arguments.length + 1) instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESPECIAL
				|| !call.owner.equals(mixin.superName) || !call.name.equals(method.name) || !call.desc.equals(method.desc)) {
			return false;
		}
		return code.get(arguments.length + 2).getOpcode() == Type.getReturnType(method.desc).getOpcode(Opcodes.IRETURN);
	}

	/**
	 * One injector the repairs look at: the mixin, the injector's handler and annotation, the mixin's targets, the
	 * mixin's context, the bridges repairs make for it (added to the mixin once all its injectors are done), and its
	 * selectors as the mod declares them, before any repair points them elsewhere.
	 */
	record RepairSite(ClassNode mixin, MethodNode handler, AnnotationNode injector, List<ClassNode> targets, Context ctx,
			List<MethodNode> bridges, List<?> declared) {
		RepairSite(ClassNode mixin, MethodNode handler, AnnotationNode injector, List<ClassNode> targets, Context ctx, List<MethodNode> bridges) {
			this(mixin, handler, injector, targets, ctx, bridges, Annotations.value(injector, "method") instanceof List<?> selectors ? new ArrayList<>(selectors) : List.of());
		}

		/** The mixin's one target, for the steps that only run where it has one. */
		ClassNode target() {
			return targets.get(0);
		}

		/** The injector as the report names it ({@code @Inject handler}). */
		String named() {
			return "@" + PreflightAsm.simpleName(injector.desc) + " " + handler.name;
		}

		/** Whether a repair moved the injector off its handler (onto a bridge, or wrapped it): it is done with then. */
		boolean moved() {
			return !Annotations.all(handler).contains(injector);
		}
	}

	/** A repair of one injector: what it moved, each named for the report, or nothing where it changed nothing. */
	@FunctionalInterface
	interface InjectorRepair {
		List<String> repair(RepairSite site);
	}

	/** The injectors a repair step looks at. */
	private enum RepairScope {
		ANY,
		/**
		 * Not one of a group's alternatives: each is the mod's alternative for code that differs, and pointing one
		 * elsewhere could make more of the group apply than it allows, or another may already name this build's code. A
		 * group's only member has none, and is required as an injector alone is (GROUP-2). Nor has the alternative that
		 * alone applies, on vanilla's classes and on this build's ({@link PreflightPart#soleAlternative}): the group is it alone.
		 */
		UNGROUPED,
		/** A mixin with one target. */
		ONE_TARGET,
		ONE_TARGET_UNGROUPED;

		/** @param sole whether the injector is its group's one alternative that can apply ({@link PreflightPart#soleAlternative}) */
		boolean covers(RepairSite site, boolean sole) {
			boolean ungrouped = this == ANY || this == ONE_TARGET || sole || !PreflightAsm.hasAlternatives(site.mixin(), site.handler());
			return ungrouped && (this == ANY || this == UNGROUPED || site.targets().size() == 1);
		}
	}

	/**
	 * A step of {@link #injectorRepairs}: a repair, the injectors it looks at and how the report names each move; or,
	 * without a repair, a stop once an earlier step has moved the injector off its handler.
	 */
	private record RepairStep(RepairScope scope, Severity severity, InjectorRepair repair, BiFunction<RepairSite, String, String> message) {
		static RepairStep warn(RepairScope scope, InjectorRepair repair, BiFunction<RepairSite, String, String> message) {
			return new RepairStep(scope, Severity.WARN, repair, message);
		}

		static RepairStep stopIfMoved() {
			return new RepairStep(RepairScope.ANY, Severity.INFO, null, null);
		}
	}

	/**
	 * The injector repairs, in the order they run. A step sees what the earlier ones made of the injector; once one has
	 * moved it off its handler, the next stop ends the injector's repairs. A new repair goes where what it repairs can
	 * only be seen once the earlier ones are done, with a stop after it if it can move the injector.
	 */
	private final List<RepairStep> injectorRepairs = List.of(
			new RepairStep(RepairScope.ONE_TARGET, Severity.INFO, s -> earlyHandlerGuard(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx()),
					(s, where) -> s.named() + " hooks into " + where
							+ "; if it throws before the entrypoints have run, it is skipped for that call instead of stopping the game"),
			new RepairStep(RepairScope.ONE_TARGET, Severity.INFO, s -> earlyFreezeGuard(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx()),
					(s, none) -> "@Inject " + s.handler().name + " runs as a registry freezes, which " + s.ctx().loader() + " also does before"
							+ " Fabric mods' main entrypoints (at bootstrap, among others); it returns at once in those freezes, which Fabric"
							+ " doesn't have (Fabric API freezes the registries after the entrypoints)"),
			RepairStep.warn(RepairScope.UNGROUPED, s -> lambdas.vanillaLambdaRepairs(s.injector(), s.targets(), s.ctx()),
					(s, lambda) -> s.named() + " targets " + lambda + ", which this game build numbers differently"),
			RepairStep.warn(RepairScope.ANY, s -> LambdaRepairs.lambdaRepairs(s.handler(), s.injector(), s.targets(), s.ctx()),
					(s, lambda) -> s.named() + " targets " + lambda + ", which this game build numbers differently"),
			RepairStep.warn(RepairScope.ANY, s -> locals.argumentNameRepairs(s.handler(), s.injector(), s.targets(), s.ctx()),
					(s, named) -> "@ModifyVariable " + s.handler().name + " takes " + named),
			RepairStep.warn(RepairScope.ANY, s -> locals.localArgumentNameRepairs(s.handler(), s.injector(), s.targets(), s.ctx()),
					(s, named) -> s.named() + " captures " + named),
			RepairStep.warn(RepairScope.ANY, s -> constructors.constructorPointRepairs(s.handler(), s.injector(), s.targets(), s.ctx()),
					(s, marked) -> "@Inject " + s.handler().name + " injects into " + marked),
			new RepairStep(RepairScope.ANY, Severity.INFO, s -> LocalRepairs.softenLocalCapture(s.injector(),
					PreflightAsm.grouped(s.handler()) ? 0 : s.ctx().config().defaultRequire()) ? List.of("") : List.of(),
					(s, none) -> "@Inject " + s.handler().name + " captures local variables; if " + s.ctx().loader()
							+ "'s code has other locals there, it is skipped instead of crashing"),
			// A group's alternative for Fabric Loader's hook too: the other alternatives are for other loaders' hooks.
			RepairStep.warn(RepairScope.ONE_TARGET, s -> CallRepairs.loaderHookRepairs(s.injector(), s.target(), s.ctx()),
					(s, moved) -> s.named() + " expects a call to " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> OverloadRepairs.overloadByParameters(s.handler(), s.injector(), s.target(), s.ctx(), false),
					(s, pinned) -> s.named() + " targets " + pinned + ", which this game build declares after another overload; it is pinned to that one"),
			new RepairStep(RepairScope.ONE_TARGET_UNGROUPED, Severity.INFO, s -> OverloadRepairs.overloadByParameters(s.handler(), s.injector(), s.target(), s.ctx(), true),
					(s, pinned) -> s.named() + " targets " + pinned + ", one of several methods of that name in this game build; it is pinned to that one,"
							+ " as a mixin replacing it (@Overwrite, which Mixin adds after the others) would leave the injector on another"),
			new RepairStep(RepairScope.ONE_TARGET_UNGROUPED, Severity.INFO, s -> calls.putBackOrdinalRepairs(s.injector(), s.target(), s.ctx()),
					(s, call) -> s.named() + " picks the call " + call + " by ordinal 0, vanilla's one call there, which Fabricated puts back in each of "
							+ s.ctx().loader() + "'s places making it through the block's extension (SEAM-3); the ordinal is dropped, so it picks the call in each"),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> calls.vanillaPointRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(), s.bridges()),
					(s, moved) -> s.named() + " expects " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> calls.movedCallRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx()),
					(s, moved) -> s.named() + " expects " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> replacedMethods.callRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx()),
					(s, moved) -> s.named() + " expects " + moved),
			// Code the platform never runs (HUD-4): the injector's method or points move, so before what reads them.
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> skipped.endRepairs(s.handler(), s.injector(), s.target(), s.ctx()),
					(s, end) -> s.named() + " injects at " + end),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> skipped.callRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx()),
					(s, moved) -> s.named() + " expects " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> SkippedCode.seamRepairs(s.handler(), s.injector(), s.target(), s.ctx()),
					(s, seam) -> s.named() + " injects at " + seam),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> SkippedCode.readSeamRepairs(s.mixin(), s.injector(), s.target(), s.ctx()),
					(s, seam) -> s.named() + " injects at " + seam),
			RepairStep.stopIfMoved(),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> locals.vanillaLocalRepairs(s.handler(), s.injector(), s.target(), s.ctx()),
					(s, local) -> s.named() + " captures " + local),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> locals.keptLocalRepairs(s.handler(), s.injector(), s.target(), s.ctx()),
					(s, local) -> s.named() + " captures " + local),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> locals.keptVariableRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx()),
					(s, local) -> s.named() + " modifies " + local),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> locals.vanillaVariableOrdinalRepairs(s.handler(), s.injector(), s.target(), s.ctx()),
					(s, local) -> s.named() + " modifies " + local),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> LocalRepairs.namedLocalRepairs(s.handler(), s.injector(), s.target(), s.ctx()),
					(s, local) -> s.named() + " captures " + local),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> locals.indexedLocalRepairs(s.handler(), s.injector(), s.target(), s.ctx()),
					(s, local) -> s.named() + " captures " + local),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> overloads.retypedParameterRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(),
					s.bridges()), (s, moved) -> s.named() + " targets " + moved),
			RepairStep.stopIfMoved(),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> overloads.overloadRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(), s.bridges()),
					(s, moved) -> s.named() + " targets " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> overloads.inheritedOverloadRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(),
					s.bridges()), (s, moved) -> s.named() + " targets " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> replacedMethods.methodRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(),
					s.bridges()), (s, moved) -> s.named() + " targets " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> constructors.handoffRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(), s.bridges()),
					(s, moved) -> s.named() + " targets " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> KeyedLoops.repairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(), s.bridges()),
					(s, moved) -> s.named() + " reads " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> overloads.variableByOrdinalRepairs(s.handler(), s.injector(), s.target(), s.ctx()),
					(s, moved) -> s.named() + " targets " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> overloads.capturedLocalsRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(), s.bridges()),
					(s, moved) -> s.named() + " captures locals in " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> overloads.abandonedMethodWrappers(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(), s.bridges()),
					(s, wrapped) -> s.named() + " targets " + wrapped),
			// A repair that bridged the handler moved the injector onto the bridge.
			RepairStep.stopIfMoved(),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> overloads.constantSplitRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx()),
					(s, moved) -> "@ModifyConstant " + s.handler().name + " targets " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> calls.subtypeCallRepairs(s.handler(), s.injector(), s.declared(), s.target(), s.ctx()),
					(s, moved) -> s.named() + " expects a call to " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> lambdas.lambdaCallRepairs(s.injector(), s.handler(), s.target(), s.ctx()),
					(s, lambda) -> s.named() + " expects a call " + lambda),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> calls.hookArgumentRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx()),
					(s, moved) -> s.named() + " expects " + moved),
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> calls.insertedArgumentRepairs(s.mixin(), s.handler(), s.injector(), s.declared(), s.target(), s.ctx(), s.bridges()),
					(s, moved) -> s.named() + " expects a call to " + moved),
			RepairStep.stopIfMoved(),
			// Where the parameters can't be matched by type (one the method has twice), in order, around one added.
			RepairStep.warn(RepairScope.ONE_TARGET_UNGROUPED, s -> {
				List<String> captured = lambdas.capturedValueRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(), s.bridges(), s.declared());
				return captured.isEmpty() ? LambdaRepairs.addedParameterRepairs(s.mixin(), s.handler(), s.injector(), s.target(), s.ctx(), s.bridges()) : captured;
			}, (s, lambda) -> s.named() + " targets " + lambda),
			RepairStep.stopIfMoved(),
			// A static handler the running Mixin refuses on what takes this, once nothing else needs bridging (LAMBDA-12).
			RepairStep.warn(RepairScope.UNGROUPED, s -> lambdas.staticHandlerRepairs(s.mixin(), s.handler(), s.injector(), s.targets(), s.ctx(), s.bridges()),
					(s, methods) -> s.named() + " targets " + methods));

	/** The registry class the platform freezes before Fabric mods' main entrypoints (REG-8). */
	static final String MAPPED_REGISTRY = "net/minecraft/core/MappedRegistry";
	static final String FREEZE = "freeze";
	static final String FREEZE_DESC = "()Lnet/minecraft/core/Registry;";
	/** A method's name where the game runs with SRG's member names (Forge 47): {@code m_<number>_}. */
	private static final Pattern SRG_METHOD = Pattern.compile("m_\\d+_");
	/** The in-game check of a freeze before the main entrypoints (the loader's {@code EarlyFreeze}, on every platform). */
	static final String EARLY_FREEZE = "io/github/cmdralph/fabricated/loader/EarlyFreeze";

	/**
	 * Gives an {@code @Inject} handler into {@code MappedRegistry.freeze} a check that returns at once while Fabric mods'
	 * main entrypoints are still to run (REG-8). On Fabric no freeze comes before them: Fabric API moves vanilla's
	 * bootstrap freeze after them (on a client, after the client entrypoints too), so no Fabric mod's handler ever runs
	 * before its mod started. NeoForge and Forge freeze at bootstrap, before any mod is constructed (the in-game mod
	 * freezes there as vanilla does), and NeoForge again before the main entrypoints: the root, as it adds its registries,
	 * and on a client every registry before the game's client exists. A handler that reaches its mod there (Flashback's,
	 * which starts Flashback, whose start-up registers key bindings through the client) failed the game's bootstrap.
	 * Returns one item when it added the check, none otherwise.
	 */
	static List<String> earlyFreezeGuard(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx) {
		if (!MixinNames.INJECT.equals(injector.desc) || !MAPPED_REGISTRY.equals(target.name)) return List.of();
		// Class files before Java 6 have no stack map frames, which the check's jump would need here.
		if ((mixin.version & 0xFFFF) < Opcodes.V1_6) return List.of();
		if (handler.instructions.size() == 0 || Type.getReturnType(handler.desc) != Type.VOID_TYPE) return List.of();
		if (PreflightAsm.selectedMethods(injector, target, ctx).stream().noneMatch(MixinRepairs::isFreeze)) return List.of();
		// A frame where the handler's code starts already (a loop at its start) stays the one there, after the check.
		AbstractInsnNode first = handler.instructions.getFirst();
		while (first != null && first.getOpcode() < 0 && !(first instanceof FrameNode)) first = first.getNext();
		LabelNode run = new LabelNode();
		InsnList check = new InsnList();
		check.add(new MethodInsnNode(Opcodes.INVOKESTATIC, EARLY_FREEZE, "beforeMainEntrypoints", "()Z", false));
		check.add(new JumpInsnNode(Opcodes.IFEQ, run));
		check.add(new InsnNode(Opcodes.RETURN));
		check.add(run);
		// The frame the method starts with (its parameters, an empty stack), which the frames after it are relative to.
		if (!(first instanceof FrameNode)) check.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
		handler.instructions.insert(check);
		handler.maxStack = Math.max(handler.maxStack, 1);
		return List.of("");
	}

	/**
	 * Whether the method is the registry's freeze: by its name, or where the game runs with SRG's member names (Forge 47),
	 * which give it a number, as {@code MappedRegistry}'s one method that takes nothing and returns a registry.
	 */
	private static boolean isFreeze(MethodNode method) {
		return FREEZE_DESC.equals(method.desc) && (FREEZE.equals(method.name) || SRG_METHOD.matcher(method.name).matches());
	}

	/** The client's options, which NeoForge 21.1 and Forge create before they load mods, and Fabric after Fabric mods' entrypoints (ENTRY-2). */
	static final String OPTIONS = "net/minecraft/client/Options";
	/**
	 * The client, whose constructor runs Fabric mods' client entrypoints near its start on Fabric, where Forge loads mods
	 * (and Fabricated runs the entrypoints) part way through it (ENTRY-3).
	 */
	static final String MINECRAFT = "net/minecraft/client/Minecraft";
	/**
	 * LWJGL's functions creating a window, by owner: GLFW's, which the client's window calls up to 26.2, and SDL's, which
	 * 26.3's graphics backend calls. Fabric creates the window in the client's constructor after Fabric mods' entrypoints;
	 * Forge creates it before it loads mods (ENTRY-4).
	 */
	private static final Map<String, String> WINDOW_CREATION = Map.of("org/lwjgl/glfw/GLFW", "glfwCreateWindow", "org/lwjgl/sdl/SDLVideo", "SDL_CreateWindow");
	/** The in-game recovery of a handler that threw before Fabric mods' entrypoints (the loader's {@code EarlyHandlers}). */
	static final String EARLY_HANDLERS = "io/github/cmdralph/fabricated/loader/EarlyHandlers";
	private static final String MODIFY_ARG = "Lorg/spongepowered/asm/mixin/injection/ModifyArg;";
	private static final String MODIFY_ARGS = "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;";
	private static final String RUNTIME_EXCEPTION = "java/lang/RuntimeException";

	/**
	 * Wraps a Fabric mod's handler into the client's {@code Options}, into the client's constructor, or into the code
	 * creating the client's window, so that a {@link RuntimeException} it throws while Fabric mods' entrypoints are still
	 * to run skips it for that call, as if its hook weren't there: an {@code @Inject} or {@code @ModifyArgs} returns, a
	 * value modifier returns the value it was given, a {@code @WrapWithCondition} lets the call be made. On Fabric the game
	 * creates its options and its window after Fabric mods' entrypoints, which run near the start of the client's
	 * constructor. NeoForge 21.1 and Forge create the options before they load mods, so a handler there reading what its
	 * mod's initializer sets up (Bobby's config, for its render distance slider) threw, and the game stopped (ENTRY-2);
	 * Forge loads mods part way through the client's constructor, so Sodium's hook there, which reads its config to set
	 * its first start's fullscreen default, threw (ENTRY-3), and on 26.3, where it creates the window there too, so did
	 * Sodium's hook setting the window's context hints from its config (ENTRY-4). Once the entrypoints have run, the
	 * exception goes on as it would ({@code EarlyHandlers}), so a platform running the code after them (or a later reload
	 * of the options) behaves as before. {@code @Redirect} and {@code @WrapOperation} handlers, which make the call
	 * themselves, are left as they are. Returns what the handler hooks into when it wrapped it, nothing otherwise.
	 */
	static List<String> earlyHandlerGuard(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx) {
		String where = earlyCode(injector, target, ctx);
		if (where == null || (mixin.access & Opcodes.ACC_INTERFACE) != 0 || handler.instructions.size() == 0) return List.of();
		// Class files before Java 6 have no stack map frames, which the handler for the exception would need here.
		if ((mixin.version & 0xFFFF) < Opcodes.V1_6) return List.of();
		boolean isStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
		Type[] params = Type.getArgumentTypes(handler.desc);
		Type returns = Type.getReturnType(handler.desc);
		InsnList fallback = new InsnList();
		if (MixinNames.INJECT.equals(injector.desc) || MODIFY_ARGS.equals(injector.desc)) {
			if (returns != Type.VOID_TYPE) return List.of();
			fallback.add(new InsnNode(Opcodes.RETURN));
		} else if (MixinNames.WRAP_WITH_CONDITION.contains(injector.desc)) {
			if (returns != Type.BOOLEAN_TYPE) return List.of();
			fallback.add(new InsnNode(Opcodes.ICONST_1));
			fallback.add(new InsnNode(Opcodes.IRETURN));
		} else if (MixinNames.VALUE_MODIFIERS.contains(injector.desc) || MODIFY_ARG.equals(injector.desc)) {
			if (params.length == 0 || !params[0].equals(returns)) return List.of();
			fallback.add(new VarInsnNode(returns.getOpcode(Opcodes.ILOAD), isStatic ? 0 : 1));
			fallback.add(new InsnNode(returns.getOpcode(Opcodes.IRETURN)));
		} else {
			return List.of();
		}
		for (AbstractInsnNode insn : handler.instructions) {
			if (insn instanceof MethodInsnNode call && call.owner.equals(EARLY_HANDLERS)) return List.of();
		}
		// The frame at the exception's handler: the parameters, as the method starts, and the exception.
		List<Object> locals = new ArrayList<>();
		if (!isStatic) locals.add(mixin.name);
		for (Type param : params) {
			locals.add(switch (param.getSort()) {
				case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> Opcodes.INTEGER;
				case Type.FLOAT -> Opcodes.FLOAT;
				case Type.LONG -> Opcodes.LONG;
				case Type.DOUBLE -> Opcodes.DOUBLE;
				case Type.ARRAY -> param.getDescriptor();
				default -> param.getInternalName();
			});
		}
		LabelNode start = new LabelNode();
		LabelNode end = new LabelNode();
		LabelNode caught = new LabelNode();
		handler.instructions.insert(start);
		handler.instructions.add(end);
		handler.instructions.add(caught);
		handler.instructions.add(new FrameNode(Opcodes.F_FULL, locals.size(), locals.toArray(), 1, new Object[] {RUNTIME_EXCEPTION}));
		handler.instructions.add(new LdcInsnNode(mixin.name.replace('/', '.') + "." + handler.name));
		handler.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, EARLY_HANDLERS, "failed", "(Ljava/lang/RuntimeException;Ljava/lang/String;)V", false));
		handler.instructions.add(fallback);
		if (handler.tryCatchBlocks == null) handler.tryCatchBlocks = new ArrayList<>();
		// Last, so that the handler's own catches, inside it, come first.
		handler.tryCatchBlocks.add(new TryCatchBlockNode(start, end, caught, RUNTIME_EXCEPTION));
		handler.maxStack = Math.max(handler.maxStack, Math.max(2, returns.getSize()));
		return List.of(where);
	}

	/**
	 * What an injector hooks into that a platform may run before Fabric mods' entrypoints, where Fabric runs it after
	 * them ({@link #earlyHandlerGuard}), or null: the game's options, the client's constructor, or code creating the
	 * client's window (every method it picks calls one of LWJGL's functions creating a window).
	 */
	private static String earlyCode(AnnotationNode injector, ClassNode target, Context ctx) {
		if (OPTIONS.equals(target.name)) {
			return "the game's options, which Fabric creates after Fabric mods' entrypoints and " + ctx.loader()
					+ " may create before it loads mods (NeoForge 21.1 and Forge do)";
		}
		if (MINECRAFT.equals(target.name) && intoConstructorOnly(injector)) {
			return "the client's constructor, where Fabric runs Fabric mods' entrypoints first and " + ctx.loader()
					+ " may load mods part way through (Forge does)";
		}
		List<MethodNode> methods = PreflightAsm.selectedMethods(injector, target, ctx);
		if (!methods.isEmpty() && methods.stream().allMatch(MixinRepairs::createsWindow)) {
			return "the creation of the client's window, which Fabric creates after Fabric mods' entrypoints and " + ctx.loader()
					+ " may create before it loads mods (Forge does)";
		}
		return null;
	}

	private static boolean createsWindow(MethodNode method) {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call && call.name.equals(WINDOW_CREATION.get(call.owner))) return true;
		}
		return false;
	}

	/** Whether every method an injector names is a constructor (a name a refmap maps keeps {@code <init>}). */
	private static boolean intoConstructorOnly(AnnotationNode injector) {
		if (!(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.isEmpty()) return false;
		for (Object selector : selectors) {
			if (!(selector instanceof String name) || !name.startsWith("<init>")) return false;
		}
		return true;
	}

	/** {@link CallRepairs#narrowedHookHint}, for the check's line of a point that stays out. */
	String narrowedHookHint(AnnotationNode injector, String resolved, List<MethodNode> methods) {
		return calls.narrowedHookHint(injector, resolved, methods);
	}

	/** Runs {@link #injectorRepairs} on one injector, reporting each move; returns whether any changed the mixin. */
	private boolean repairInjector(RepairSite site, List<PreflightFinding> out) {
		boolean changed = false;
		boolean sole = PreflightAsm.hasAlternatives(site.mixin(), site.handler()) && soleAlternative(site.mixin(), site.handler(), site.injector(), site.targets(), site.ctx());
		for (RepairStep step : injectorRepairs) {
			if (step.repair() == null) {
				if (site.moved()) break;
				continue;
			}
			if (!step.scope().covers(site, sole)) continue;
			for (String item : step.repair().repair(site)) {
				changed = true;
				out.add(new PreflightFinding(step.severity(), site.ctx().configName(), site.ctx().mixinDotted(), step.message().apply(site, item), ""));
			}
		}
		// A group's sole alternative is repaired as an injector alone, but Mixin still counts the group's injections against its
		// max: where the repairs may make more, the mixin is repaired again without them (LAMBDA-14).
		if (changed && sole && exceedsGroupMax(site)) {
			classes.notSole.add(site.mixin().name + " " + site.handler().name + site.handler().desc);
			overGroupMax = true;
		}
		// A repair may have pointed the injector at another constructor, whose points the running Mixin then takes only as
		// the constructor point repair marks them (CTOR-7).
		if (changed) {
			for (String marked : constructors.constructorPointRepairs(site.handler(), site.injector(), site.targets(), site.ctx())) {
				out.add(new PreflightFinding(Severity.WARN, site.ctx().configName(), site.ctx().mixinDotted(), site.named() + " injects into " + marked, ""));
			}
		}
		return changed;
	}

	/**
	 * Whether a repaired injector's group (its {@code @Group}, on its handler or on the bridge the injector moved to) has a
	 * max its injections in a target may exceed, as its points now count there ({@link #injections}), or can't be counted.
	 * Mixin's group validation fails then ("maximum of 1 invocation(s) allowed"): jGui's char typed groups (ReplayMod) set
	 * max = 1. Mixin takes the smallest max any member declares ({@code InjectorGroupInfo.setMaxAllowed}).
	 */
	private boolean exceedsGroupMax(RepairSite site) {
		MethodNode holder = site.handler();
		for (MethodNode bridge : site.bridges()) {
			if (Annotations.all(bridge).contains(site.injector())) holder = bridge;
		}
		String name = PreflightAsm.group(holder);
		if (name == null) return false;
		int max = Integer.MAX_VALUE;
		List<MethodNode> members = new ArrayList<>(site.mixin().methods);
		members.addAll(site.bridges());
		for (MethodNode member : members) {
			if (name.equals(PreflightAsm.group(member)) && Annotations.value(Annotations.find(member, MixinNames.GROUP), "max") instanceof Integer declared
					&& declared > 0) {
				max = Math.min(max, declared);
			}
		}
		if (max == Integer.MAX_VALUE) return false;
		for (ClassNode target : site.targets()) {
			int n = injections(site.injector(), target, site.ctx());
			if (n < 0 || n > max) return true;
		}
		return false;
	}

	/**
	 * The injections an injector's points make in the methods it selects in {@code target}, as Mixin counts them; -1 where a
	 * point's can't be counted.
	 */
	static int injections(AnnotationNode injector, ClassNode target, Context ctx) {
		List<MethodNode> methods = PreflightAsm.selectedMethods(injector, target, ctx);
		List<AnnotationNode> slices = Annotations.list(Annotations.value(injector, "slice"));
		int n = 0;
		for (AnnotationNode at : Annotations.list(Annotations.value(injector, "at"))) {
			String resolved = Annotations.value(at, "target") instanceof String raw ? ctx.resolve(raw) : null;
			int opcode = Annotations.value(at, "opcode") instanceof Integer i ? i : -1;
			AnnotationNode slice = InjectionPoints.sliceFor(at, slices);
			for (MethodNode method : methods) {
				InjectionPoints.Range range = slice == null ? InjectionPoints.Range.ALL : InjectionPoints.sliceRange(slice, method, ctx);
				int each = method.instructions == null ? -1
						: InjectionPoints.count(InjectionPoints.pointOf(at), resolved, InjectionPoints.ordinalOf(at), opcode, range, method);
				if (each < 0) return -1;
				n += each;
			}
		}
		return n;
	}

	/**
	 * Leaves out of the debug tables of a mixin's methods the local variables whose class isn't found on this side (a
	 * client class on a dedicated server: owo's slot mixin keeps a client-only rectangle, LVT-1), where the running
	 * Mixin looks up each one's class as it applies the mixin and stops on one it can't find; Fabric's Mixin looks up none
	 * from 0.17.0. A local of another Fabric mod's class goes too: the table is only read by debuggers. Returns the
	 * classes, sorted.
	 */
	private Set<String> withoutUnfoundLocals(ClassNode node) {
		Set<String> unfound = new TreeSet<>();
		if (!readsLocalTypes) return unfound;
		for (MethodNode method : node.methods) {
			if (method.localVariables == null) continue;
			method.localVariables.removeIf(local -> {
				if (local == null || local.desc == null) return false;
				Type type = Type.getType(local.desc);
				if (type.getSort() == Type.ARRAY) type = type.getElementType();
				if (type.getSort() != Type.OBJECT || type.getInternalName().equals(node.name) || classes.found(type.getInternalName())) return false;
				unfound.add(type.getInternalName());
				return true;
			});
		}
		return unfound;
	}

	private static byte[] write(ClassNode node) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}

	/**
	 * Gives the injectors whose {@code at} Fabric's Mixin declares as an array, and the Mixin NeoForge 1.21.11 runs as a
	 * single injection point ({@code @Redirect}, {@code @ModifyArg}, {@code @ModifyArgs}, {@code @ModifyVariable}), that
	 * single point where the array holds one, as both read it. MixinExtras 0.5.3, which NeoForge 1.21.11 runs, reads a
	 * {@code @Redirect}'s {@code at} as one annotation and crashed on Friends and Foes' (run 382). Returns whether it
	 * changed anything.
	 */
	static boolean singleInjectionPoints(ClassNode mixin) {
		boolean changed = false;
		for (MethodNode method : mixin.methods) {
			for (AnnotationNode ann : Annotations.all(method)) {
				if (!MixinNames.SINGLE_POINT_INJECTORS.contains(ann.desc) || ann.values == null) continue;
				for (int i = 0; i + 1 < ann.values.size(); i += 2) {
					if ("at".equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof List<?> points && points.size() == 1) {
						ann.values.set(i + 1, points.get(0));
						changed = true;
					}
				}
			}
		}
		return changed;
	}

	/**
	 * Points an {@code @Accessor} of a missing captured variable field ({@code val$name}) at the only captured field of
	 * the same type that every target has under one other name, and returns the original field name; or returns
	 * {@code null} and changes nothing.
	 */
	private static String capturedFieldRepair(MethodNode method, AnnotationNode accessor, List<ClassNode> targets, Context ctx) {
		String explicit = Annotations.value(accessor, "value") instanceof String s && !s.isEmpty() ? s : null;
		if (explicit == null) return null;
		MemberRef ref = MemberRef.parse(ctx.resolve(explicit));
		String name = ref.nameOr(explicit);
		String desc = ref.fieldDescOr(MixinPreflight.accessorFieldDesc(method));
		if (!name.startsWith(MixinNames.CAPTURED_PREFIX) || desc == null) return null;
		String renamed = null;
		for (ClassNode target : targets) {
			String only = null;
			for (FieldNode f : target.fields) {
				if (f.name.equals(name)) return null; // present: nothing to repair
				if ((f.access & Opcodes.ACC_STATIC) != 0 || !f.desc.equals(desc)) continue;
				if (!f.name.startsWith(MixinNames.CAPTURED_PREFIX) && (f.access & Opcodes.ACC_SYNTHETIC) == 0) continue;
				if (only != null) return null; // ambiguous
				only = f.name;
			}
			if (only == null || (renamed != null && !renamed.equals(only))) return null;
			renamed = only;
		}
		if (renamed == null) return null;
		for (int i = 0; i + 1 < accessor.values.size(); i += 2) {
			if ("value".equals(accessor.values.get(i))) accessor.values.set(i + 1, renamed);
		}
		return name;
	}

	/**
	 * Points an {@code @Accessor} of a field the platform gave another type, or replaced, at the method Fabricated's
	 * in-game mod adds to the field's class for it, which gets or sets what vanilla's field holds as vanilla's type
	 * ({@link MixinNames#BRIDGE_GETTER}): Forge 47 keeps holders of vanilla's values in a brewing mix's {@code from} and
	 * {@code to}, and the particle engine's providers by their type's id, where Porting Lib's and EMI's accessors read
	 * vanilla's (CORPUS-37); it replaces a mob bucket's entity type with a supplier of it, where Supplementaries' and
	 * Inventory Profiles Next's accessors read the type (CORPUS-94). The accessor becomes an {@code @Invoker} of that
	 * method, with the accessor's own name and descriptor, so a mod calling it (Create calls Porting Lib's) is served as
	 * before. Returns the bridge's name; or {@code null} and changes nothing when a target has the field with the
	 * accessor's type or hasn't the bridge with the accessor's descriptor.
	 */
	private static String retypedFieldBridge(MethodNode method, AnnotationNode accessor, List<ClassNode> targets, Context ctx) {
		String explicit = Annotations.value(accessor, "value") instanceof String s && !s.isEmpty() ? s : null;
		String name = explicit != null ? explicit : MixinPreflight.inferAccessorName(method.name);
		String own = MixinPreflight.accessorFieldDesc(method);
		if (name == null || own == null) return null;
		MemberRef ref = MemberRef.parse(ctx.resolve(name));
		String fieldName = ref.nameOr(name);
		String desc = ref.fieldDescOr(own);
		boolean setter = Type.getReturnType(method.desc).getSort() == Type.VOID;
		String bridge = (setter ? MixinNames.BRIDGE_SETTER : MixinNames.BRIDGE_GETTER) + fieldName;
		for (ClassNode target : targets) {
			for (FieldNode f : target.fields) {
				if (f.name.equals(fieldName) && f.desc.equals(desc)) return null; // the accessor's own field: nothing to repair
			}
			if (!declaresPublicInstance(target, bridge, method.desc)) return null;
		}
		AnnotationNode invoker = new AnnotationNode(MixinNames.INVOKER);
		// Not in the mod's refmap: the bridge's name is the same in every namespace.
		invoker.values = new ArrayList<>(List.of("value", bridge, "remap", Boolean.FALSE));
		if (method.visibleAnnotations != null && method.visibleAnnotations.remove(accessor)) {
			method.visibleAnnotations.add(invoker);
		} else {
			method.invisibleAnnotations.remove(accessor);
			method.invisibleAnnotations.add(invoker);
		}
		return bridge;
	}

	/**
	 * An invoker {@link #changedMethodBridge} pointed at a bridge: the bridge's name, vanilla's method's, the verdict on
	 * each target where Fabricated declares it with a fixed value of the parameter the platform added
	 * ({@link InvokerBridge}), and the targets where the in-game mod adds it (LEAVE-5).
	 */
	private record ChangedMethod(String bridge, String vanillaName, Map<ClassNode, AddedParameters.Verdict> fixed, List<ClassNode> inGame) {
	}

	/**
	 * The report's note on an invoker pointed at the bridges Fabricated declares, naming each target bridged (LEAVE-6)
	 * and each where the in-game mod adds the bridge (LEAVE-5).
	 */
	private String fixedBridgeNote(MethodNode invoker, ChangedMethod bridged) {
		AddedParameters.Verdict any = bridged.fixed().values().iterator().next();
		List<String> places = new ArrayList<>();
		for (Map.Entry<ClassNode, AddedParameters.Verdict> e : bridged.fixed().entrySet()) {
			AddedParameters.Verdict v = e.getValue();
			List<String> to = v.passedTo();
			String passes = to.isEmpty() ? "which never reads the " + v.typeName() : "which passes the " + v.typeName() + " only to "
					+ (to.size() == 1 ? to.get(0) : String.join(", ", to.subList(0, to.size() - 1)) + " and " + to.get(to.size() - 1)) + ", whose code ignores it";
			places.add("in " + e.getKey().name.replace('/', '.') + " it invokes " + bridged.bridge() + ", which Fabricated declares there as the class"
					+ " loads, calling " + v.method().name + v.method().desc + " with " + v.typeName() + "." + v.bridge().constant() + ", what " + loader
					+ "'s first call of it passes, and " + passes);
		}
		for (ClassNode target : bridged.inGame()) {
			places.add("in " + target.name.replace('/', '.') + " it invokes " + bridged.bridge() + ", which Fabricated's in-game mod adds there to call "
					+ loader + "'s method as vanilla's does (LEAVE-5)");
		}
		String what = any.method().name.equals(bridged.vanillaName()) ? "a method " + loader + " gave a " + any.typeName() + " vanilla's never had"
				: "a private method " + loader + " replaced with " + any.method().name + ", which takes a " + any.typeName() + " vanilla's never had";
		return "@Invoker " + invoker.name + invoker.desc + " targets " + what + ": " + String.join("; ", places) + ". So the value changes nothing for"
				+ " whatever keeps that code as " + loader + "'s classes have it (a coremod or transformer that changes it before the class loads isn't"
				+ " read again), and the call does what an invoker of a method " + loader + " patched keeping its parameters does: it runs " + loader
				+ "'s version of vanilla's method (LEAVE-6)";
	}

	/**
	 * Points an {@code @Invoker} of a vanilla method the platform gave other parameters at a method taking vanilla's
	 * parameters ({@link MixinNames#BRIDGE_INVOKER}) that calls the platform's method so that it does what vanilla's does
	 * (LEAVE-5). Fabricated's in-game mod adds one to the class where it knows such a call: Forge 61 and 64 give
	 * {@code LevelRenderer}'s {@code extractVisibleBlockEntities} a frustum it culls the block entities by, which vanilla's
	 * doesn't, and Iris's shadow pass invokes vanilla's; the bridge passes a frustum every box is visible in. Where it adds
	 * none, and the platform's method takes one parameter more, which it only passes to methods of its own code whose code
	 * ignores it ({@link AddedParameters}), Fabricated declares one in the class as it loads, calling the platform's method
	 * with what the platform's first call of it passes ({@link InvokerBridge}, LEAVE-6), so the call runs the platform's
	 * version of vanilla's method: Supplementaries' lumisene invokes vanilla's {@code FireBlock.checkBurnOut}, to which the
	 * platforms add the side the fire comes from. An invoker of several targets gets one in each, or none. That one is
	 * declared in pre-flight's targets too, as the class will have it, and noted for the class to get it. The invoker keeps its own name
	 * and descriptor, so the mod's calls are served as before. Returns the bridge; or {@code null} and changes nothing when
	 * a target has the method the invoker names, or has no bridge and can't get one.
	 */
	private ChangedMethod changedMethodBridge(MethodNode method, AnnotationNode invoker, List<ClassNode> targets, Context ctx) {
		String explicit = Annotations.value(invoker, "value") instanceof String s && !s.isEmpty() ? s : null;
		String name = explicit != null ? explicit : MixinPreflight.inferInvokerName(method.name);
		if (name == null || name.equals("<init>")) return null;
		MemberRef ref = MemberRef.parse(ctx.resolve(name));
		String methodName = ref.nameOr(name);
		String desc = ref.methodDescOr(method.desc);
		String bridge = MixinNames.BRIDGE_INVOKER + methodName;
		Map<ClassNode, AddedParameters.Verdict> fixed = new LinkedHashMap<>();
		List<ClassNode> inGame = new ArrayList<>();
		for (ClassNode target : targets) {
			if (PreflightAsm.declares(target, methodName, desc)) return null; // the invoker's own method: nothing to repair
			MethodNode added = PreflightAsm.declared(target, bridge, method.desc);
			if (declaresPublicInstance(target, bridge, method.desc) && !InvokerBridge.isBridge(added)) {
				inGame.add(target); // the in-game mod's
				continue;
			}
			// An invoker taking vanilla's parameters, as the bridge Fabricated declares does (a static one isn't repaired at all).
			AddedParameters.Verdict verdict = method.desc.equals(desc) ? checker.addedParameters.of(target, methodName, desc) : null;
			if (verdict == null || verdict.bridge() == null) return null;
			fixed.put(target, verdict);
		}
		for (Map.Entry<ClassNode, AddedParameters.Verdict> e : fixed.entrySet()) {
			MethodNode declared = e.getValue().bridge().method(e.getKey());
			if (declared != null) e.getKey().methods.add(declared);
			checker.bridgedInvoker(ctx.mixinDotted(), method.name + method.desc, e.getValue().bridge());
		}
		// Not in the mod's refmap: the bridge's name is the same in every namespace.
		invoker.values = new ArrayList<>(List.of("value", bridge, "remap", Boolean.FALSE));
		checker.pointedInvoker(ctx.mixinDotted(), method.name + method.desc, bridge);
		return new ChangedMethod(bridge, methodName, fixed, inGame);
	}

	/**
	 * Renames a {@code @Shadow} field of a missing captured variable field ({@code val$name}) after the only captured field
	 * of the same type that every target has under one other name, as {@link #capturedFieldRepair} does for accessors
	 * (NeoForge's 1.21.11 build names them after the decompiled variables), with the mixin's own uses of it; returns its
	 * original name, or {@code null} and changes nothing.
	 */
	private static String capturedShadowRepair(ClassNode mixin, FieldNode field, List<ClassNode> targets, Context ctx) {
		if (Annotations.find(field, MixinNames.SHADOW) == null || (field.access & Opcodes.ACC_STATIC) != 0) return null;
		String name = MemberRef.parse(ctx.resolve(field.name)).nameOr(field.name);
		if (!name.equals(field.name) || !name.startsWith(MixinNames.CAPTURED_PREFIX)) return null;
		String renamed = null;
		for (ClassNode target : targets) {
			String only = null;
			for (FieldNode f : target.fields) {
				if (f.name.equals(name)) return null; // present: nothing to repair
				if ((f.access & Opcodes.ACC_STATIC) != 0 || !f.desc.equals(field.desc)) continue;
				if (!f.name.startsWith(MixinNames.CAPTURED_PREFIX) && (f.access & Opcodes.ACC_SYNTHETIC) == 0) continue;
				if (only != null) return null; // ambiguous
				only = f.name;
			}
			if (only == null || (renamed != null && !renamed.equals(only))) return null;
			renamed = only;
		}
		if (renamed == null) return null;
		renameFieldUses(mixin, mixin.name, name, field.desc, renamed);
		field.name = renamed;
		return name;
	}

	/** Points the uses of the field {@code owner.name} of {@code desc} in {@code node}'s code at {@code renamed}; returns whether there were any. */
	private static boolean renameFieldUses(ClassNode node, String owner, String name, String desc, String renamed) {
		boolean used = false;
		for (MethodNode method : node.methods) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode use && use.owner.equals(owner) && use.name.equals(name) && use.desc.equals(desc)) {
					use.name = renamed;
					used = true;
				}
			}
		}
		return used;
	}

	/**
	 * Declares a {@code @Shadow} field as the field another mod's mixin adds to the target, where the running Mixin finds
	 * a shadow only among the target's own fields (CORPUS-74: SpongePowered's, which Forge runs, stop the game on such a
	 * shadow; Fabric's also finds the fields of the mixins it prepared before, its {@code mixinFields}). MoreCulling's
	 * mixin into {@code BlockModelRenderState} shadows the mesh Fabric API's renderer mixin adds there, and stopped the
	 * Forge 26.x clients. Declared with that mixin's access and signature, without Mixin's annotations, the two mixins'
	 * fields are one: Mixin adds a mixin's new field only where its target has none of that name and descriptor yet
	 * ({@code MixinApplicatorStandard.mergeNewFields}), so whichever of the two applies first adds it and the other's code
	 * uses it, as on Fabric (where the shadow binds to the field the other mixin adds). Only where every target lacks the
	 * field, an installed mixin adds one of the same name, descriptor and staticness to each, with the same access, and
	 * the shadow neither names another field (aliases, a remapped name) nor makes a final one writable ({@code @Mutable},
	 * which a field the other mixin adds first wouldn't take). Returns the mixin adding it, or {@code null} and changes
	 * nothing.
	 */
	InstalledClasses.AddedMember sharedFieldRepair(FieldNode field, List<ClassNode> targets, Context ctx) {
		if (seesMixinFields) return null;
		AnnotationNode shadow = Annotations.find(field, MixinNames.SHADOW);
		if (shadow == null || targets.isEmpty()) return null;
		if (Annotations.value(shadow, "aliases") instanceof List<?> aliases && !aliases.isEmpty()) return null;
		MemberRef ref = MemberRef.parse(ctx.resolve(field.name));
		if (!ref.nameOr(field.name).equals(field.name) || !ref.fieldDescOr(field.desc).equals(field.desc)) return null;
		boolean mutable = Annotations.find(field, MixinNames.MUTABLE) != null;
		InstalledClasses.AddedMember first = null;
		FieldNode declared = null;
		for (ClassNode target : targets) {
			if (target.fields.stream().anyMatch(f -> f.name.equals(field.name) && f.desc.equals(field.desc))) return null;
			InstalledClasses.AddedMember added = checker.addedByInstalledMixin(target.name, field.name, field.desc, true);
			if (added == null) return null;
			ClassNode adder = installed.readNode(added.mixin(), ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);
			FieldNode theirs = adder == null ? null : adder.fields.stream()
					.filter(f -> f.name.equals(field.name) && f.desc.equals(field.desc)).findFirst().orElse(null);
			if (theirs == null || ((theirs.access ^ field.access) & Opcodes.ACC_STATIC) != 0) return null;
			if (mutable && (theirs.access & Opcodes.ACC_FINAL) != 0) return null;
			if (declared != null && (declared.access != theirs.access || !Objects.equals(declared.signature, theirs.signature))) return null;
			if (first == null) first = added;
			declared = theirs;
		}
		if (field.visibleAnnotations != null) field.visibleAnnotations.removeIf(MixinRepairs::isMixinFieldAnnotation);
		if (field.invisibleAnnotations != null) field.invisibleAnnotations.removeIf(MixinRepairs::isMixinFieldAnnotation);
		field.access = declared.access;
		field.signature = declared.signature;
		return first;
	}

	/**
	 * Renames a mixin's {@code @Unique} field that isn't public where another installed mixin adds a field of the same
	 * name and descriptor to one of its targets, and the running Mixin doesn't see the fields other mixins add as it
	 * prepares a mixin (CORPUS-95). Mixin renames such a unique field where its target declares one of the name
	 * ({@code MixinPreProcessorStandard.attachFields}; SpongePowered's only a private or protected one, and a field the
	 * target declares is left to it), and Fabric's also where a mixin it prepared before adds one (its
	 * {@code mixinFields}). SpongePowered's, which Forge runs, prepares every mixin of a target before it adds any of
	 * their fields, so it renames neither and adds the first mixin's field alone
	 * ({@code MixinApplicatorStandard.mergeNewFields}): both mixins' code then uses that one. Fabric API's screen mixin
	 * and SpruceUI's (in LambDynamicLights) each keep the loading screen they tick in a {@code tickingScreen} of their own
	 * on {@code Minecraft}; sharing one, SpruceUI's hook cleared it before Fabric API's read it, and the Forge 26.1.2
	 * corpus client stopped as it created its world. Renamed, the field is the mixin's own, as on Fabric, where Mixin
	 * renames the later of the two; where both are Fabric mods' mixins, both are renamed, which changes nothing else, as
	 * only its own mixin names a unique field it keeps private. The mixin's code uses the new name, and its nested
	 * classes' code is pointed at it after ({@link #nestedFieldRenames}). Returns the other mixin, or {@code null} and
	 * changes nothing.
	 */
	InstalledClasses.AddedMember uniqueFieldRepair(ClassNode mixin, FieldNode field, List<ClassNode> targets) {
		if (seesMixinFields || (field.access & Opcodes.ACC_PUBLIC) != 0 || targets.isEmpty()) return null;
		// Mixin reads its own annotations among the visible ones only.
		if (Annotations.find(field.visibleAnnotations, MixinNames.UNIQUE) == null || Annotations.find(field, MixinNames.SHADOW) != null) return null;
		InstalledClasses.AddedMember other = null;
		for (ClassNode target : targets) {
			// A field the target declares is left to Mixin, which renames a private or protected one.
			if (target.fields.stream().anyMatch(f -> f.name.equals(field.name) && f.desc.equals(field.desc))) continue;
			other = checker.fieldAddedByAnotherMixin(target.name, field.name, field.desc, mixin.name);
			if (other != null) break;
		}
		if (other == null) return null;
		String renamed = "fabricated$" + mixin.name.replace('/', '_') + "$" + field.name;
		renameFieldUses(mixin, mixin.name, field.name, field.desc, renamed);
		field.name = renamed;
		return other;
	}

	/**
	 * The mixin's nested classes whose code uses a field of it {@link #uniqueFieldRepair} renamed, pointed at the new
	 * names, by class file name: Mixin copies an anonymous class into the target, and its copy finds the mixin's members
	 * by the names the nested class gives them, matched against the mixin's. {@code renames}: the new names, keyed
	 * {@code name:desc} as the mixin had them.
	 */
	private Map<String, byte[]> nestedFieldRenames(ClassNode mixin, MixinConfigFile config, Map<String, String> renames) {
		Map<String, byte[]> rewritten = new TreeMap<>();
		for (String name : nestedClasses(mixin, config)) {
			ClassNode nested = modClasses.readNode(name, 0);
			if (nested == null) continue;
			boolean used = false;
			for (Map.Entry<String, String> rename : renames.entrySet()) {
				int colon = rename.getKey().indexOf(':');
				used |= renameFieldUses(nested, mixin.name, rename.getKey().substring(0, colon), rename.getKey().substring(colon + 1), rename.getValue());
			}
			if (used) rewritten.put(name + ".class", write(nested));
		}
		return rewritten;
	}

	/** The flags of the values array Forge's enum extender looks for: private, static, final and synthetic. */
	private static final int VALUES_FLAGS = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC;

	/**
	 * Drops {@code @Mutable} from a mixin's shadow or accessor setter of the values array of an enum Forge makes
	 * extensible, and {@code @Final} from the shadow (ENUM-8); returns what each would have done, for the report.
	 * Forge's enum extender ({@code RuntimeEnumExtender}, a launch plugin running after Mixin) rewrites such an enum's
	 * {@code create} factories to append to its values array, which it finds as the enum's first field of its array type
	 * that is private, static, final and synthetic, and then makes non-final itself; without one, it stops the class
	 * loading ("Enum has create method but we could not find $VALUES", read in the fmlloader of Forge 47, 52 and 61 to
	 * 67). Mixin makes a field non-final for a {@code @Mutable} shadow or accessor ({@code MixinApplicatorStandard},
	 * {@code AccessorGeneratorFieldSetter}), so a mixin adding constants as on Fabric, with a constructor invoker and a
	 * {@code @Shadow @Final @Mutable $VALUES} it appends them to (FrozenLib's {@code MobCategoryMixin}), stopped the Forge
	 * 61 servers with FrozenLib as {@code MobCategory} loaded. Without {@code @Mutable}, Mixin leaves the field final and
	 * the extender makes it writable before the class is defined, so the mixin's writes still work; without
	 * {@code @Final}, Mixin doesn't log them as writes to a final field. Every game enum implementing Forge's marker is
	 * one its extender rewrites: Forge 47's and 52's take every class outside Forge's and Mojang's packages, Forge 61 to
	 * 67's those in {@code net/minecraft/world} and {@code net/minecraft/client/model}, where all of theirs are (read in
	 * Forge 61.2.4's, 66.1.0's and 67.0.4's game). NeoForge's enums don't implement it: nothing changes there.
	 */
	static List<String> extensibleValuesRepair(ClassNode mixin, List<ClassNode> targets, Context ctx) {
		List<String> changed = new ArrayList<>();
		for (ClassNode target : targets) {
			if ((target.access & Opcodes.ACC_ENUM) == 0 || !target.interfaces.contains(MixinNames.FORGE_EXTENSIBLE_ENUM)) continue;
			String arrayDesc = "[L" + target.name + ";";
			FieldNode values = target.fields.stream().filter(f -> f.desc.equals(arrayDesc) && (f.access & VALUES_FLAGS) == VALUES_FLAGS)
					.findFirst().orElse(null);
			if (values == null) continue;
			for (FieldNode field : mixin.fields) {
				if ((field.access & Opcodes.ACC_STATIC) == 0 || !field.desc.equals(arrayDesc) || !field.name.equals(values.name)
						|| Annotations.find(field, MixinNames.SHADOW) == null || Annotations.find(field, MixinNames.MUTABLE) == null) {
					continue;
				}
				removeAnnotations(field.visibleAnnotations, field.invisibleAnnotations, MixinNames.MUTABLE, MixinNames.FINAL);
				changed.add("@Shadow @Mutable field " + field.name + " would make the values array of " + target.name.replace('/', '.') + " writable");
			}
			for (MethodNode method : mixin.methods) {
				AnnotationNode accessor = Annotations.find(method, MixinNames.ACCESSOR);
				if (accessor == null || (method.access & Opcodes.ACC_STATIC) == 0 || !method.desc.equals("(" + arrayDesc + ")V")
						|| Annotations.find(method, MixinNames.MUTABLE) == null) {
					continue;
				}
				String explicit = Annotations.value(accessor, "value") instanceof String v && !v.isEmpty() ? v : null;
				String name = explicit != null ? explicit : MixinPreflight.inferAccessorName(method.name);
				if (name == null || !MemberRef.parse(ctx.resolve(name)).nameOr(name).equals(values.name)) continue;
				removeAnnotations(method.visibleAnnotations, method.invisibleAnnotations, MixinNames.MUTABLE);
				changed.add("@Accessor @Mutable " + method.name + method.desc + " would make the values array of " + target.name.replace('/', '.')
						+ " writable");
			}
		}
		return changed;
	}

	private static void removeAnnotations(List<AnnotationNode> visible, List<AnnotationNode> invisible, String... descs) {
		Set<String> removed = Set.of(descs);
		if (visible != null) visible.removeIf(a -> removed.contains(a.desc));
		if (invisible != null) invisible.removeIf(a -> removed.contains(a.desc));
	}

	/**
	 * Declares a class mixin's own field {@code @Shadow @Final @Mutable} where its targets already declare it final
	 * (CORPUS-101). Mixin adds a mixin's field only where its target has none of that name and descriptor
	 * ({@code MixinApplicatorStandard.mergeNewFields}); where the target has one, the mixin's code uses the target's, and a
	 * final one refuses the mixin's writes outside a constructor ({@code IllegalAccessError}). Porting Lib's
	 * {@code ItemTransformMixin} adds {@code rightRotation}, the field it ports from Forge, to {@code ItemTransform}, and
	 * writes it in {@code setRightRotation}; Forge 47 declares that field final, and the Forge 47 corpus client stopped
	 * loading its models. As a shadow Mixin makes writable, the field stays the target's, as Mixin merges it anyway, and
	 * the mixin's writes work, as they do on Fabric, where the field is the mixin's own. Only an instance field of a class
	 * mixin without Mixin's annotations and not final itself, which each target declares as an instance field of the same
	 * descriptor, final in one at least, and which the mixin writes outside its constructors (a write there is allowed).
	 * Returns whether it changed the field.
	 */
	static boolean platformFinalFieldRepair(ClassNode mixin, FieldNode field, List<ClassNode> targets) {
		if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || (field.access & (Opcodes.ACC_STATIC | Opcodes.ACC_FINAL)) != 0 || targets.isEmpty()) return false;
		for (List<AnnotationNode> annotations : Arrays.asList(field.visibleAnnotations, field.invisibleAnnotations)) {
			if (annotations != null && annotations.stream().anyMatch(a -> a.desc.startsWith("Lorg/spongepowered/asm/mixin/"))) return false;
		}
		boolean finalInTarget = false;
		for (ClassNode target : targets) {
			FieldNode theirs = target.fields.stream().filter(f -> f.name.equals(field.name) && f.desc.equals(field.desc)).findFirst().orElse(null);
			if (theirs == null || (theirs.access & Opcodes.ACC_STATIC) != 0) return false;
			finalInTarget |= (theirs.access & Opcodes.ACC_FINAL) != 0;
		}
		if (!finalInTarget || !writesOutsideConstructors(mixin, field)) return false;
		if (field.visibleAnnotations == null) field.visibleAnnotations = new ArrayList<>();
		field.visibleAnnotations.add(new AnnotationNode(MixinNames.SHADOW));
		field.visibleAnnotations.add(new AnnotationNode(MixinNames.FINAL));
		field.visibleAnnotations.add(new AnnotationNode(MixinNames.MUTABLE));
		return true;
	}

	/** Whether a method of the mixin other than its constructors writes the mixin's instance field. */
	private static boolean writesOutsideConstructors(ClassNode mixin, FieldNode field) {
		for (MethodNode method : mixin.methods) {
			if (method.name.equals("<init>") || method.instructions == null) continue;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode put && put.getOpcode() == Opcodes.PUTFIELD && put.owner.equals(mixin.name)
						&& put.name.equals(field.name) && put.desc.equals(field.desc)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Drops a class mixin's {@code @Shadow} of an instance method a target inherits but doesn't declare (CORPUS-84). Mixin
	 * finds a shadowed method only among the target's own ({@code TargetClassContext.findMethod}) and rejects the mixin
	 * otherwise, where Fabric's game declares the method in the class: Forge 47 moves
	 * {@code MultiPartBakedModel.getQuads(BlockState, Direction, RandomSource)} into the default method of the
	 * {@code IDynamicBakedModel} it makes the model implement, which calls the model's own {@code getQuads} with no model
	 * data and every render type, as vanilla's does. MoreCulling's {@code MultipartBakedModel_cacheMixin} shadows it, and
	 * the Forge 47 corpus client stopped baking its models. Without the shadow, the mixin's calls of it name the target
	 * once Mixin merges them, and the JVM's method resolution finds the inherited method, as it finds the target's own on
	 * Fabric. Only where the shadow names no other method (aliases, a remapped name), each target declares the method or
	 * inherits it as an instance method that isn't private (public or protected in a superclass), every use of the shadow
	 * in the mixin is virtual (an {@code invokespecial} of a private shadow would skip the overrides of the method it
	 * reaches now), and a prefixed shadow has no nested class whose uses would keep the prefix. Returns the method
	 * inherited, by its owner, name and descriptor (the first target's), or {@code null} and changes nothing.
	 */
	MemberRef inheritedShadowRepair(ClassNode mixin, MethodNode method, List<ClassNode> targets, Context ctx) {
		if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || (method.access & Opcodes.ACC_STATIC) != 0 || method.name.startsWith("<")) return null;
		AnnotationNode shadow = Annotations.find(method, MixinNames.SHADOW);
		if (shadow == null || targets.isEmpty()) return null;
		if (Annotations.value(shadow, "aliases") instanceof List<?> aliases && !aliases.isEmpty()) return null;
		String prefix = Annotations.value(shadow, "prefix") instanceof String p ? p : "shadow$";
		String name = method.name.startsWith(prefix) ? method.name.substring(prefix.length()) : method.name;
		MemberRef ref = MemberRef.parse(ctx.resolve(name));
		if (!ref.nameOr(name).equals(name) || !ref.methodDescOr(method.desc).equals(method.desc)) return null;
		String from = null;
		for (ClassNode target : targets) {
			MethodNode own = PreflightAsm.declared(target, name, method.desc);
			if (own != null) {
				if ((own.access & Opcodes.ACC_STATIC) != 0) return null;
				continue;
			}
			String owner = inheritedFrom(target, name + method.desc);
			if (owner == null) return null;
			if (from == null) from = owner;
		}
		if (from == null) return null;
		boolean prefixed = !name.equals(method.name);
		if (prefixed && mixin.innerClasses.stream().anyMatch(c -> c.name.startsWith(mixin.name + "$"))) return null;
		List<Runnable> renames = new ArrayList<>();
		for (MethodNode m : mixin.methods) {
			if (m == method || m.instructions == null) continue;
			for (AbstractInsnNode insn : m.instructions) {
				if (insn instanceof MethodInsnNode call && call.owner.equals(mixin.name) && call.name.equals(method.name) && call.desc.equals(method.desc)) {
					if (call.getOpcode() != Opcodes.INVOKEVIRTUAL) return null;
					renames.add(() -> call.name = name);
				} else if (insn instanceof InvokeDynamicInsnNode indy) {
					for (int i = 0; i < indy.bsmArgs.length; i++) {
						if (!(indy.bsmArgs[i] instanceof Handle handle) || !names(handle, mixin, method)) continue;
						if (handle.getTag() != Opcodes.H_INVOKEVIRTUAL) return null;
						Object[] args = indy.bsmArgs;
						int at = i;
						renames.add(() -> args[at] = new Handle(handle.getTag(), handle.getOwner(), name, handle.getDesc(), handle.isInterface()));
					}
				} else if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Handle handle && names(handle, mixin, method)) {
					if (handle.getTag() != Opcodes.H_INVOKEVIRTUAL) return null;
					renames.add(() -> ldc.cst = new Handle(handle.getTag(), handle.getOwner(), name, handle.getDesc(), handle.isInterface()));
				}
			}
		}
		if (prefixed) renames.forEach(Runnable::run);
		mixin.methods.remove(method);
		return new MemberRef(from, name, method.desc, false);
	}

	/** Whether a method handle names this method of the mixin. */
	private static boolean names(Handle handle, ClassNode mixin, MethodNode method) {
		return handle.getOwner().equals(mixin.name) && handle.getName().equals(method.name) && handle.getDesc().equals(method.desc);
	}

	/**
	 * The supertype of {@code target} whose method {@code nameAndDesc} a call naming the target resolves to, as the JVM
	 * resolves it (the superclasses, the nearest first; then the superinterfaces, a default method before an abstract
	 * one), where that is an instance method that isn't private, and public or protected in a class; null where there is
	 * none, or where a supertype on the way is one pre-flight has no bytes of.
	 */
	private String inheritedFrom(ClassNode target, String nameAndDesc) {
		Set<String> interfaces = new LinkedHashSet<>(target.interfaces);
		for (String name = target.superName; name != null; ) {
			ClassIndex.ClassInfo info = game.get(name);
			if (info == null) return null;
			Integer access = info.methodAccess(nameAndDesc);
			if (access != null) {
				// The nearest superclass declaring it is the one resolved, whatever its access.
				boolean usable = (access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0;
				return usable ? name : null;
			}
			interfaces.addAll(info.interfaces());
			name = info.superName();
		}
		Deque<String> queue = new ArrayDeque<>(interfaces);
		Set<String> seen = new HashSet<>();
		String declaring = null;
		while (!queue.isEmpty()) {
			String name = queue.poll();
			if (!seen.add(name)) continue;
			ClassIndex.ClassInfo info = game.get(name);
			if (info == null) return null;
			Integer access = info.methodAccess(nameAndDesc);
			if (access != null && (access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0) {
				if ((access & Opcodes.ACC_ABSTRACT) == 0) return name;
				if (declaring == null) declaring = name;
			}
			queue.addAll(info.interfaces());
		}
		return declaring;
	}

	/** {@code @Shadow}, {@code @Final} and {@code @Mutable}: what Mixin reads on a shadow field. */
	private static boolean isMixinFieldAnnotation(AnnotationNode annotation) {
		return annotation.desc.equals(MixinNames.SHADOW) || annotation.desc.equals(MixinNames.FINAL) || annotation.desc.equals(MixinNames.MUTABLE);
	}

	private static boolean isAccessorAnnotation(AnnotationNode annotation) {
		return annotation.desc.equals(MixinNames.ACCESSOR) || annotation.desc.equals(MixinNames.INVOKER);
	}

	private static boolean declaresPublicInstance(ClassNode target, String name, String desc) {
		MethodNode m = PreflightAsm.declared(target, name, desc);
		return m != null && (m.access & Opcodes.ACC_PUBLIC) != 0 && (m.access & Opcodes.ACC_STATIC) == 0;
	}

	private static boolean declaresInstance(ClassNode target, String name, String desc) {
		MethodNode m = PreflightAsm.declared(target, name, desc);
		return m != null && (m.access & Opcodes.ACC_STATIC) == 0;
	}

	/**
	 * Whether Mixin copies an inner class of this mixin into its target, as it does each one that is neither static and
	 * synthetic (javac's switch tables, which it loads as they are) nor a mixin itself: an anonymous class, typically. Mixin
	 * then names the target in the mixin's descriptors itself, and its copy of the inner class finds the mixin's members by
	 * the descriptors the inner class names them with, which name the mixin, matched against the mixin's as Mixin read
	 * them. {@link SelfTypeRepairs} leaves such a mixin as it is: had it named the target there first, a member Mixin
	 * renames as it merges it (a synthetic accessor javac adds for the inner class, or a {@code @Unique} one) would keep its
	 * old name in the copy, which then fails to link (Fabric API's moving block renderer mixin on Forge 66, whose anonymous
	 * quad consumer calls its outer class's {@code access$100}; SELF-3). A mixin class whose inner class is missing is left
	 * as it is too.
	 */
	private boolean copiesInnerClasses(ClassNode mixin, MixinConfigFile config) {
		for (String name : nestedClasses(mixin, config)) {
			ClassNode node = modClasses.readNode(name, ClassReader.SKIP_CODE);
			if (node == null) return true;
			int access = node.access;
			for (InnerClassNode own : node.innerClasses) {
				if (own.name.equals(node.name)) access = own.access;
			}
			boolean probablyStatic = node.fields.stream().noneMatch(f -> (f.access & Opcodes.ACC_SYNTHETIC) != 0 && f.name.startsWith("this$"));
			if (!probablyStatic || (access & Opcodes.ACC_SYNTHETIC) == 0) return true;
		}
		return false;
	}

	/** The classes named as nested in the mixin, which Mixin reads with it, bar the config's mixins, by internal name. */
	private static List<String> nestedClasses(ClassNode mixin, MixinConfigFile config) {
		Set<String> mixins = new HashSet<>();
		for (String name : config.allMixins()) mixins.add(config.internalName(name));
		List<String> nested = new ArrayList<>();
		for (InnerClassNode inner : mixin.innerClasses) {
			// The inner classes Mixin reads: its own, or one named as nested in it.
			if (inner.name.equals(mixin.name) || !mixin.name.equals(inner.outerName) && !inner.name.startsWith(mixin.name + "$")) continue;
			if (!mixins.contains(inner.name)) nested.add(inner.name);
		}
		return nested;
	}

	/**
	 * Points a mixin at the anonymous class of the same game class that fits it, when the one it names doesn't: NeoForge's
	 * build of the game, recompiled from decompiled source, numbers some anonymous classes otherwise than Mojang's, which
	 * mods are built against (Polymer's hooks into {@code ByteBufCodecs}' and {@code ItemStack}'s stream codecs, No Chat
	 * Reports' into the JSON one, Ledger's and malilib's into {@code ChestBlock}'s; ANON-1). A class fits when pre-flight
	 * finds nothing but notes in the mixin against it: its selectors, shadows and injection points are all there, a shadow
	 * of a captured value perhaps under another name ({@link #capturedRenames}). Only a single fitting class is taken.
	 * Returns a description of each move.
	 */
	private List<String> anonymousTargetRepairs(ClassNode mixin, Context ctx) {
		AnnotationNode mixinAnn = Annotations.find(mixin.invisibleAnnotations, mixin.visibleAnnotations, Annotations.MIXIN);
		if (mixinAnn == null || (mixin.access & Opcodes.ACC_INTERFACE) != 0 || !(Annotations.value(mixinAnn, "targets") instanceof List<?> names)) {
			return List.of();
		}
		List<String> moved = new ArrayList<>();
		for (int i = 0; i < names.size(); i++) {
			if (!(names.get(i) instanceof String raw)) continue;
			String target = ctx.resolve(raw).replace('.', '/');
			int dollar = target.lastIndexOf('$');
			if (!PreflightAsm.isGameClass(target) || dollar < 0 || !target.substring(dollar + 1).matches("\\d+")) continue;
			ClassNode named = gameTarget(target);
			if (named != null && fits(mixin, named, ctx)) continue;
			ClassNode original = vanillaClass(target);
			Map<String, String> namedRenames = named == null ? null : capturedRenames(mixin, named, original);
			if (namedRenames != null && !namedRenames.isEmpty() && fits(renamed(mixin, namedRenames), named, ctx)) {
				renameShadows(mixin, namedRenames);
				moved.add(target.replace('/', '.') + " names the values it captures otherwise in this game build " + namedRenames
						+ "; the mixin's shadows of them are renamed");
				continue;
			}
			ClassNode outer = gameTarget(target.substring(0, dollar));
			if (outer == null) continue;
			ClassNode match = null;
			Map<String, String> matchRenames = Map.of();
			for (InnerClassNode inner : outer.innerClasses) {
				// Anonymous classes have neither a simple name nor an outer class in the attribute.
				if (inner.innerName != null || inner.outerName != null || inner.name.equals(target)
						|| !inner.name.startsWith(outer.name + "$") || inner.name.indexOf('$', outer.name.length() + 1) >= 0) continue;
				ClassNode candidate = gameTarget(inner.name);
				Map<String, String> renames = candidate == null ? null : capturedRenames(mixin, candidate, original);
				if (renames == null || !fits(renames.isEmpty() ? mixin : renamed(mixin, renames), candidate, ctx)) continue;
				if (match != null) {
					match = null;
					break;
				}
				match = candidate;
				matchRenames = renames;
			}
			if (match == null) continue;
			renameShadows(mixin, matchRenames);
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) names;
			values.set(i, raw.indexOf('/') >= 0 ? match.name : match.name.replace('/', '.'));
			int repointed = repointSelectors(mixin, target, match.name, ctx);
			moved.add(target.replace('/', '.') + " doesn't fit the mixin in this game build, whose anonymous classes are numbered differently; "
					+ match.name.replace('/', '.') + " does" + (matchRenames.isEmpty() ? "" : ", naming the values it captures otherwise " + matchRenames)
					+ ", and the mixin is pointed there" + (repointed == 0 ? "" : ", with the " + repointed + " selector(s) of its injectors naming "
					+ target.replace('/', '.') + " as their owner"));
		}
		return moved;
	}

	/**
	 * Points the selectors of {@code mixin}'s injectors that name {@code from} as their owner at {@code to}, the class
	 * the mixin was pointed at instead of {@code from} ({@link #anonymousTargetRepairs}), and returns how many it pointed.
	 * Mixin refuses a selector whose owner isn't one of the mixin's targets ("specifies a target class ..., which is not
	 * supported"), and a Fabric mod's refmap names the owner of each method it maps: Polymer's hook into a stream codec
	 * of {@code ByteBufCodecs}, moved from {@code $15} to {@code $24} on 1.21.1, stopped the game at bootstrap (ANON-2).
	 * A selector read through the refmap is written out in full, as the refmap has it, with the new owner.
	 */
	private static int repointSelectors(ClassNode mixin, String from, String to, Context ctx) {
		int pointed = 0;
		for (MethodNode method : mixin.methods) {
			for (AnnotationNode ann : Annotations.all(method)) {
				if (!PreflightAsm.isInjector(ann.desc) || !(Annotations.value(ann, "method") instanceof List<?> selectors)) continue;
				@SuppressWarnings("unchecked")
				List<Object> values = (List<Object>) selectors;
				for (int i = 0; i < values.size(); i++) {
					if (!(values.get(i) instanceof String raw)) continue;
					MemberRef ref = MemberRef.parse(ctx.resolve(raw));
					if (ref.fuzzy() || ref.name() == null || !from.equals(ref.owner())) continue;
					values.set(i, "L" + to + ";" + ref.name() + (ref.desc() == null ? "" : ref.desc()));
					pointed++;
				}
			}
		}
		return pointed;
	}

	/**
	 * New names for the mixin's shadows of values an anonymous class captures ({@code val$name}) that {@code target} has
	 * under another name: the one captured value of the same type there (CAPTURE-1), or, of several, the one in the place
	 * the shadow's has among vanilla's of that type in {@code original}, the class the mixin names in vanilla's code
	 * ({@link #inVanillasOrder}, CAPTURE-2). NeoForge's 1.21.11 build names them after its own parameter names
	 * (recompiled from decompiled source; inferred from Polymer's {@code val$registryKey} missing there). A shadow in SRG's
	 * names is one of them where vanilla's class declares it synthetic, and takes a synthetic field of its type: Forge
	 * 47's build, recompiled too, names them as javac does (Fabric API's interaction hook shadows {@code f_143670_} of
	 * {@code ServerGamePacketListenerImpl$1}, there {@code val$entity}; CAPTURE-3). Empty when every shadow is there, null
	 * when one's new name can't be told (none of its type, several that vanilla's class doesn't tell apart, or one
	 * another shadow has).
	 */
	private static Map<String, String> capturedRenames(ClassNode mixin, ClassNode target, ClassNode original) {
		Map<String, String> renames = new TreeMap<>();
		Set<String> kept = new HashSet<>();
		for (FieldNode field : mixin.fields) {
			if (Annotations.find(field, MixinNames.SHADOW) == null) continue;
			// SRG names a captured value, and the outer instance, as it does any field (f_143670_), where Mojang's names
			// are javac's (val$entity, this$0): vanilla's class marks it synthetic (CAPTURE-3).
			boolean javacNamed = field.name.startsWith("val$");
			if (!javacNamed && !synthetic(original, field.desc).contains(field.name)) continue;
			if (target.fields.stream().anyMatch(f -> f.name.equals(field.name) && f.desc.equals(field.desc))) {
				kept.add(field.name);
				continue;
			}
			List<String> sameType = javacNamed ? captured(target, field.desc) : synthetic(target, field.desc);
			String renamed = sameType.size() == 1 ? sameType.get(0) : inVanillasOrder(field.name, field.desc, javacNamed, sameType, target, original);
			if (renamed == null) return null;
			renames.put(field.name, renamed);
		}
		Set<String> to = new HashSet<>(renames.values());
		return to.size() == renames.size() && Collections.disjoint(to, kept) ? renames : null;
	}

	/** The values an anonymous class captures of one type ({@code val$} fields), in the order it declares them. */
	private static List<String> captured(ClassNode type, String desc) {
		return type.fields.stream().filter(f -> f.name.startsWith("val$") && f.desc.equals(desc)).map(f -> f.name).toList();
	}

	/**
	 * A class's synthetic instance fields of one type, in the order it declares them: an anonymous class's captured values
	 * and outer instance, whatever their names. Empty without the class.
	 */
	private static List<String> synthetic(ClassNode type, String desc) {
		if (type == null) return List.of();
		return type.fields.stream().filter(f -> (f.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_STATIC)) == Opcodes.ACC_SYNTHETIC && f.desc.equals(desc))
				.map(f -> f.name).toList();
	}

	/**
	 * Which of {@code target}'s captured values of a type is vanilla's {@code name}, when it captures several (Ledger's and
	 * malilib's hooks into {@code ChestBlock}'s menu provider shadow the two chest block entities it captures): the one in
	 * the place {@code name} has among {@code original}'s of the type. The order javac declares captured values in follows
	 * the class's code, which a recompiled build keeps; as that is inferred, not read, the place is taken only when
	 * {@code original} captures as many of the type and every method both classes declare reads them in the same order,
	 * matched by place, with at least one such read. Null otherwise, or without vanilla's class. {@code javacNamed}: the
	 * values go by javac's names ({@code val$name}) in both classes, else by vanilla's synthetic fields under SRG's.
	 */
	private static String inVanillasOrder(String name, String desc, boolean javacNamed, List<String> sameType, ClassNode target, ClassNode original) {
		if (original == null || sameType.size() < 2) return null;
		List<String> originals = javacNamed ? captured(original, desc) : synthetic(original, desc);
		int place = originals.indexOf(name);
		if (place < 0 || originals.size() != sameType.size()) return null;
		Map<String, String> byPlace = new HashMap<>();
		for (int i = 0; i < originals.size(); i++) byPlace.put(originals.get(i), sameType.get(i));
		boolean compared = false;
		for (MethodNode method : original.methods) {
			if (method.name.equals("<init>") || method.instructions == null) continue;
			MethodNode same = target.methods.stream().filter(m -> m.name.equals(method.name) && m.desc.equals(method.desc)).findFirst().orElse(null);
			if (same == null) continue;
			List<String> expected = reads(method, original.name, byPlace.keySet()).stream().map(byPlace::get).toList();
			if (!expected.equals(reads(same, target.name, byPlace.values()))) return null;
			compared |= !expected.isEmpty();
		}
		return compared ? sameType.get(place) : null;
	}

	/** The reads of {@code fields} of {@code owner} in a method, in order. */
	private static List<String> reads(MethodNode method, String owner, Collection<String> fields) {
		List<String> reads = new ArrayList<>();
		if (method.instructions == null) return reads;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode read && read.getOpcode() == Opcodes.GETFIELD && read.owner.equals(owner) && fields.contains(read.name)) {
				reads.add(read.name);
			}
		}
		return reads;
	}

	/** A copy of {@code mixin} with its shadows renamed. */
	private static ClassNode renamed(ClassNode mixin, Map<String, String> renames) {
		ClassNode copy = new ClassNode();
		mixin.accept(copy);
		renameShadows(copy, renames);
		return copy;
	}

	/** Renames the mixin's shadow fields, and its code's uses of them. */
	private static void renameShadows(ClassNode mixin, Map<String, String> renames) {
		if (renames.isEmpty()) return;
		for (FieldNode field : mixin.fields) {
			if (Annotations.find(field, MixinNames.SHADOW) != null) field.name = renames.getOrDefault(field.name, field.name);
		}
		for (MethodNode method : mixin.methods) {
			if (method.instructions == null) continue;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode use && use.owner.equals(mixin.name)) use.name = renames.getOrDefault(use.name, use.name);
			}
		}
	}

	/** Whether pre-flight finds nothing but notes in {@code mixin} against {@code target}. */
	private boolean fits(ClassNode mixin, ClassNode target, Context ctx) {
		List<PreflightFinding> found = new ArrayList<>();
		checker.checkMembers(mixin, target, new Context(ctx.configName(), ctx.mixinDotted(), ctx.config(), ctx.refmap(), false, false, false, Map.of(), Set.of(), found, null,
				loader, new java.util.HashSet<>()));
		return found.stream().allMatch(f -> f.severity() == Severity.INFO);
	}
}
