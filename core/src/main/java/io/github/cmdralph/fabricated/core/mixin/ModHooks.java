package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The injectors all of the mod's mixins have into a class, for the repairs moving a hook into a method the platform split
 * off (HUD-9, SPLIT-2): a move is judged against them, not only against its own mixin's.
 */
final class ModHooks extends PreflightPart {
	/** An injector, and the context naming its mixin. */
	record Hook(ClassNode mixin, MethodNode handler, AnnotationNode injector, Context ctx) {
	}

	/** Each class of the mod asked for, without its code, or empty where it can't be read. */
	private final Map<String, Optional<ClassNode>> headers = new HashMap<>();

	ModHooks(PreflightClasses classes) {
		super(classes);
	}

	/** The mod's classes, by internal name: its own, and the mixins the config lists. */
	Set<String> classNames(Context ctx) {
		Set<String> names = new TreeSet<>(classes.ownClasses);
		for (String mixin : ctx.config().allMixins()) names.add(ctx.config().internalName(mixin));
		return names;
	}

	/** The mod's mixins into the target, each as the mod has it, with the context naming it. */
	Map<ClassNode, Context> mixinsInto(ClassNode target, Context ctx) {
		Map<ClassNode, Context> mixins = new LinkedHashMap<>();
		for (String name : classNames(ctx)) {
			ClassNode header = headers.computeIfAbsent(name, n -> Optional.ofNullable(modClasses.readNode(n, ClassReader.SKIP_CODE))).orElse(null);
			if (header == null) continue;
			Context named = named(ctx, name);
			if (!MixinPreflight.targetsOf(header, named).contains(target.name)) continue;
			ClassNode mixin = modClasses.readNode(name, ClassReader.SKIP_FRAMES);
			if (mixin != null) mixins.put(mixin, named);
		}
		return mixins;
	}

	/** The context of another of the mod's mixins, whose names the refmap keeps under its own. */
	private static Context named(Context ctx, String internalName) {
		return new Context(ctx.configName(), internalName.replace('/', '.'), ctx.config(), ctx.refmap(), ctx.hasPlugin(), ctx.selfContained(),
				ctx.addsFields(), ctx.stateGroups(), ctx.stateless(), ctx.out(), ctx.owner(), ctx.loader(), ctx.rejected());
	}

	/** A mixin's injectors. */
	static List<Hook> hooks(ClassNode mixin, Context ctx) {
		List<Hook> hooks = new ArrayList<>();
		for (MethodNode handler : mixin.methods) {
			Annotations.all(handler).stream().filter(a -> PreflightAsm.isInjector(a.desc)).findFirst()
					.ifPresent(injector -> hooks.add(new Hook(mixin, handler, injector, ctx)));
		}
		return hooks;
	}

	/**
	 * Whether another injector of the mod's, as the mod names it, is already in {@code method} at a point of the hook's: the
	 * mod's own alternative for the platform, without a {@code @Group}, which the hook moved there would run beside.
	 */
	boolean hookedThere(Hook hook, MethodNode method, ClassNode target) {
		List<AnnotationNode> ats = Annotations.list(Annotations.value(hook.injector(), "at"));
		List<AnnotationNode> slices = Annotations.list(Annotations.value(hook.injector(), "slice"));
		for (Map.Entry<ClassNode, Context> mixin : mixinsInto(target, hook.ctx()).entrySet()) {
			for (Hook other : hooks(mixin.getKey(), mixin.getValue())) {
				if (mixin.getKey().name.equals(hook.mixin().name) && other.handler().name.equals(hook.handler().name)
						&& other.handler().desc.equals(hook.handler().desc) || !ReplacedMethods.mayBeInto(other.injector(), method, other.ctx())) continue;
				List<AnnotationNode> theirs = Annotations.list(Annotations.value(other.injector(), "at"));
				List<AnnotationNode> theirSlices = Annotations.list(Annotations.value(other.injector(), "slice"));
				if (ats.stream().anyMatch(at -> theirs.stream().anyMatch(their -> samePoint(at, slices, hook.ctx(), their, theirSlices, other.ctx(), method)))) {
					return true;
				}
			}
		}
		return false;
	}

	/** Whether two points may pick one instruction of {@code method}: two at a call or field that can't be judged may. */
	private static boolean samePoint(AnnotationNode a, List<AnnotationNode> aSlices, Context aCtx, AnnotationNode b, List<AnnotationNode> bSlices,
			Context bCtx, MethodNode method) {
		List<Integer> first = picked(a, aSlices, method, aCtx);
		List<Integer> second = picked(b, bSlices, method, bCtx);
		if (first != null && second != null) return !Collections.disjoint(first, second);
		String point = InjectionPoints.pointOf(a);
		String other = InjectionPoints.pointOf(b);
		if (atMember(point) && atMember(other)) return true;
		return point.equals(other) && Objects.equals(Annotations.value(a, "target"), Annotations.value(b, "target"));
	}

	private static boolean atMember(String point) {
		return point.startsWith("INVOKE") || point.equals("FIELD") || point.equals("NEW");
	}

	private static List<Integer> picked(AnnotationNode at, List<AnnotationNode> slices, MethodNode method, Context ctx) {
		String point = InjectionPoints.pointOf(at);
		AnnotationNode slice = InjectionPoints.sliceFor(at, slices);
		InjectionPoints.Range range = slice == null ? InjectionPoints.Range.ALL : InjectionPoints.sliceRange(slice, method, ctx);
		String target = Annotations.value(at, "target") instanceof String raw ? ctx.resolve(raw) : null;
		return InjectionPoints.indexes(point.startsWith("INVOKE") ? "INVOKE" : point, target, InjectionPoints.ordinalOf(at), InjectionPoints.opcodeOf(at),
				range, method);
	}
}
