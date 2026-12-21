package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.mixin.InjectionPoints.Verdict;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Injector repairs for overloads: a selector pinned to the overload its handler takes, an injector moved to the
 * overload NeoForge turned the method into, and a constant NeoForge split into another method.
 */
final class OverloadRepairs extends PreflightPart {
	private final CallRepairs calls;
	private final ModHooks modHooks;

	OverloadRepairs(PreflightClasses classes, CallRepairs calls) {
		super(classes);
		this.calls = calls;
		this.modHooks = new ModHooks(classes);
	}

	/**
	 * Pins a descriptor-less selector to the one overload whose parameters the handler takes, of several of that name,
	 * which Mixin would refuse the handler for any other of: an {@code @Inject} or {@code @WrapMethod} taking them all, or
	 * a modifier taking its value and then the first of them ({@link #fitsHandler}). Mixin picks the first of that name.
	 * <p>
	 * With {@code declaredFirst} false, where the class declares another first. Remapped, a selector Intermediary named
	 * uniquely may name several methods: LambDynamicLights' {@code @ModifyReturnValue} on
	 * {@code LevelRenderer.getLightColor} taking the block state, whose overload without it comes first (CORPUS-45).
	 * <p>
	 * With {@code declaredFirst} true, where it is the first the class declares: a mixin replacing it ({@code @Overwrite})
	 * still moves it after the others, as Mixin removes the method it replaces and adds its own last, so the injectors
	 * applied after that one pick another. Indigo's {@code renderModel} on 1.21.11, which NeoForge gave an overload taking
	 * a buffer source and the block, left Sodium's Fabric build's {@code @Inject} on that overload, and Mixin stopped the
	 * game ("Invalid descriptor", OVERLOAD-2). The class as the game ships it can't show that, and a mod's translation
	 * doesn't depend on the other mods, so the pin is made wherever the method has overloads.
	 * <p>
	 * Returns the pinned methods.
	 */
	static List<String> overloadByParameters(MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx, boolean declaredFirst) {
		if (Annotations.value(injector, "locals") != null || !(Annotations.value(injector, "method") instanceof List<?> selectors)) return List.of();
		Predicate<MethodNode> fits = fitsHandler(handler, injector);
		if (fits == null) return List.of();
		List<String> pinned = new ArrayList<>();
		for (int i = 0; i < selectors.size(); i++) {
			if (!(selectors.get(i) instanceof String raw)) continue;
			MemberRef ref = MemberRef.parse(ctx.resolve(raw));
			if (ref.fuzzy() || ref.name() == null || ref.desc() != null) continue;
			MethodNode first = null;
			MethodNode fitting = null;
			int named = 0;
			int fitted = 0;
			for (MethodNode m : target.methods) {
				if (!m.name.equals(ref.name())) continue;
				named++;
				if (first == null) first = m;
				if (fits.test(m)) {
					fitting = m;
					fitted++;
				}
			}
			if (fitted != 1 || named < 2 || (fitting == first) != declaredFirst) continue;
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) selectors;
			values.set(i, fitting.name + fitting.desc);
			pinned.add(fitting.name + fitting.desc);
		}
		return pinned;
	}

	/**
	 * Which methods Mixin would take {@code handler} for, by the target's parameters it takes, or null when it takes none
	 * (any overload would do) or the injector isn't judged so: an {@code @Inject} or {@code @WrapMethod} all of them before
	 * its callback info or operation; a {@code @ModifyReturnValue}, {@code @ModifyExpressionValue},
	 * {@code @ModifyVariable} or {@code @ModifyConstant} its value and then the first of them, as many as it declares
	 * (Mixin's {@code Injector.validateParams}), a return value modifier only on a method returning that value's type.
	 */
	static Predicate<MethodNode> fitsHandler(MethodNode handler, AnnotationNode injector) {
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null || args.size() < 2) return null;
		Type last = args.get(args.size() - 1);
		if (injector.desc.equals(MixinNames.INJECT) && PreflightAsm.isCallbackInfo(last)
				|| injector.desc.equals(MixinNames.WRAP_METHOD) && last.getDescriptor().equals(MixinNames.OPERATION)) {
			List<Type> wanted = args.subList(0, args.size() - 1);
			return m -> List.of(Type.getArgumentTypes(m.desc)).equals(wanted);
		}
		if (!MixinNames.VALUE_MODIFIERS.contains(injector.desc)) return null;
		Type value = args.get(0);
		List<Type> captured = args.subList(1, args.size());
		boolean returned = injector.desc.equals(MixinNames.MODIFY_RETURN_VALUE);
		return m -> {
			List<Type> params = List.of(Type.getArgumentTypes(m.desc));
			return captured.size() <= params.size() && params.subList(0, captured.size()).equals(captured)
					&& (!returned || Type.getReturnType(m.desc).equals(value));
		};
	}

	/**
	 * Points the selectors of an injector whose injection points are missing from the method Mixin picks, but all occur in
	 * the one overload of the same name that method calls (NeoForge's way of keeping vanilla's signature while moving the
	 * code), at that overload; returns a description of each move. An {@code @Inject} whose points are there but whose
	 * captured locals aren't (the method only calls the overload now) moves the same way. A handler that takes the
	 * method's parameters gets them from a bridge taking the overload's, when the method only passes its own parameters
	 * on with one value it works out ({@link #insertedParameter}, as {@code MappedRegistry.register} with an id), or, an
	 * {@code @Inject}'s, in order followed by defaults. Its {@code @Local}s must find their locals in the overload
	 * ({@link #localsInOverload}). Where the overload makes a call the injector names through an overload of that call
	 * taking one more argument, the points count as found there as {@link CallRepairs#pointsThroughOverloads} would point
	 * them, and the call repairs, which run later, point them so (OVERLOAD-1). An injection at the end of a constructor
	 * nothing calls any more ({@link ConstructorRepairs#keptConstructorDelegate}), or an {@code @Inject}'s at the returns
	 * of a method the platform deprecated for the one it calls ({@link #deprecatedDelegate}), moves to the end of that
	 * one. One at such a method's start, which may cancel the method to do its work another way, moves to the start of
	 * that one only where the platform's class calls it in place of each of vanilla's calls of the method
	 * ({@link #calledInItsPlace}): Fabric API's armour renderers in {@code HumanoidArmorLayer.renderArmorPiece}
	 * (ARMOR-1), not Indigo's block renderer hook, which would draw a Fabric model in each of the calls NeoForge 21.1
	 * makes per render type, where Fabricated draws it once itself (FRAPI-5).
	 */
	List<String> overloadRepairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx,
			List<MethodNode> bridges) {
		if (!(Annotations.value(injector, "method") instanceof List<?> selectors)) return List.of();
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		if (ats.isEmpty() || Annotations.value(injector, "locals") != null) return List.of();
		// A variable modifier moves only where it picks its local by type alone, among the locals, which the other method's
		// code decides as the method's did: Fabric API's before-bake model hook, whose ModelBakerImpl.bake Forge 47 split
		// off into an overload taking the sprite getter (MODEL-3). By its slot, its place, its name or among the
		// parameters, it could pick another value there; by its place at a load of it, vanilla's code decides
		// ({@link #variableByOrdinalRepairs}, PRE-19).
		if (injector.desc.equals(MixinNames.MODIFY_VARIABLE) && (Annotations.value(injector, "index") != null || Annotations.value(injector, "ordinal") != null
				|| Annotations.value(injector, "name") != null || Boolean.TRUE.equals(Annotations.value(injector, "argsOnly")))) return List.of();
		// An @Inject handler takes the callback info only, or (bridged below) the target's parameters before it.
		boolean takesParameters = false;
		if (injector.desc.equals(MixinNames.INJECT)) {
			List<Type> args = PreflightAsm.handlerArgs(handler);
			if (args == null || args.isEmpty() || !PreflightAsm.isCallbackInfo(args.get(args.size() - 1))) return List.of();
			takesParameters = args.size() > 1;
		}
		boolean inject = injector.desc.equals(MixinNames.INJECT);
		List<AnnotationNode> slices = Annotations.list(Annotations.value(injector, "slice"));
		List<String> moved = new ArrayList<>();
		for (int i = 0; i < selectors.size(); i++) {
			if (!(selectors.get(i) instanceof String raw)) continue;
			MemberRef ref = MemberRef.parse(ctx.resolve(raw));
			if (ref.fuzzy() || ref.name() == null) continue;
			MethodNode chosen = null;
			for (MethodNode m : target.methods) {
				if (ref.matchesMethod(m.name, m.desc)) {
					chosen = m;
					break;
				}
			}
			if (chosen == null) continue;
			MethodNode overload;
			String how;
			String why = "";
			List<AnnotationNode> found;
			Verdict inChosen = InjectionPoints.pointsIn(ats, slices, chosen, ctx);
			boolean localsGone = inject && inChosen == Verdict.FOUND
					&& MixinPreflight.missingLocal(handler, injector, List.of(chosen), target, ctx.require(handler, injector), classes, ctx) != null;
			if (inChosen == Verdict.MISSING || localsGone) {
				overload = calledOverload(chosen, target);
				MethodNode replacement = overload == null ? replacementOf(chosen, target) : null;
				if (replacement != null) overload = replacement;
				boolean split = overload == null && inChosen == Verdict.MISSING;
				if (split) overload = splitOff(chosen, target, ats, slices, ctx);
				if (overload == null || (overload.access & Opcodes.ACC_STATIC) != (chosen.access & Opcodes.ACC_STATIC)
						|| !split && !Type.getReturnType(overload.desc).equals(Type.getReturnType(chosen.desc))) continue;
				// The points as they are there, or as the call repairs will point them there: NeoForge's overload may make a
				// call the injector names through an overload of that call taking one more argument too, as
				// ClientLanguage.appendFrom's, which passes Language.loadFromJson a components consumer (PolyPlus's hooks).
				// Those repairs then move the points, and bridge the handler; this one can't, as they would bridge it again.
				found = ats;
				if (InjectionPoints.pointsIn(ats, slices, overload, ctx) != Verdict.FOUND) {
					found = split || localsGone || !slices.isEmpty() ? null : calls.pointsThroughOverloads(mixin, handler, injector, overload, ctx);
					if (found == null || InjectionPoints.pointsIn(found, slices, overload, ctx) != Verdict.FOUND) continue;
				}
				// Its callback info must suit the method it moves to: a returnable one only one returning the same. A handler
				// sharing the mixin's state with others that may stay moves only with them, which this doesn't do (HOOK-2's). Nor
				// does one move where the mod's own injector is already, which it would run beside (HUD-9's).
				if (split && (inject && !Type.getReturnType(overload.desc).equals(Type.getReturnType(chosen.desc))
						&& PreflightAsm.last(PreflightAsm.handlerArgs(handler)).getDescriptor().equals(MixinNames.CALLBACK_INFO_RETURNABLE)
						|| !independentOf(mixin).contains(handler.name + handler.desc)
						|| modHooks.hookedThere(new ModHooks.Hook(mixin, handler, injector, ctx), overload, target))) continue;
				// A handler taking the method's parameters takes the other's as they are, when they are the same.
				boolean sameParameters = Arrays.equals(Type.getArgumentTypes(chosen.desc), Type.getArgumentTypes(overload.desc));
				int inserted = replacement != null ? CallRepairs.insertedArgument(chosen.desc, overload.desc) : insertedParameter(chosen, overload);
				// Where the method's parameters start among a handler's arguments: an @Inject's first, any other's past its own,
				// which its kind and its point tell exactly (ownArguments, as the overload has the point). Mixin passes a handler
				// that isn't an @Inject's as many of the overload's first parameters as it takes after its own: the method's
				// where the overload inserts its own past them, so it moves as it is; a bridge hands it the method's all where
				// the overload inserts its own among them. A handler whose own arguments end with the method's parameters' types
				// takes them as its own (a @Redirect of a call passing them on), which a bridge would hand the overload's in their
				// place, a handler Mixin refuses as it applies the mixin.
				int own = sameParameters || inject ? -1 : ownArguments(injector, handler, overload, ctx);
				List<Type> handlerArgs = PreflightAsm.handlerArgs(handler);
				List<Type> methodParams = List.of(Type.getArgumentTypes(chosen.desc));
				int captured, taken;
				if (sameParameters) {
					captured = -1;
					taken = 0;
				} else if (inject) {
					captured = takesParameters ? 0 : -1;
					taken = 0;
				} else if (own >= 0 && handlerArgs != null && own <= handlerArgs.size()) {
					List<Type> after = handlerArgs.subList(own, handlerArgs.size());
					if (after.size() > methodParams.size() || !after.equals(methodParams.subList(0, after.size()))) continue;
					captured = !after.isEmpty() && after.size() == methodParams.size() && inserted < after.size() ? own : -1;
					taken = captured >= 0 ? 0 : after.size();
				} else {
					// Its own can't be told: capturedPrefix, which may count some of them as the method's parameters too, is a
					// bound only, never a place a bridge takes them from.
					captured = -1;
					taken = capturedPrefix(handler, chosen);
				}
				// A handler taking the first of the method's parameters after its own gets the overload's first: they must be the
				// method's, before the one the overload adds (Fabric API's before-bake model hook takes the model's id so, which
				// NeoForge 21.1's overload takes first too, MODEL-4).
				if (taken > 0 && inserted < taken) continue;
				// Or, where the method passes its parameters on in order and then defaults, an @Inject handler taking exactly
				// them gets the overload's first ones: NeoForge 21.1's HumanoidArmorLayer.renderArmorPiece passes six zeros
				// for the limb animation's values (Figura's armour hooks, PRE-20).
				boolean forwarded = inject && captured >= 0 && inserted < 0 && ConstructorRepairs.forwardsItsParameters(chosen, overload)
						&& ConstructorRepairs.takesExactly(handler, chosen);
				// Whether the method passes its own parameters on, with the inserted one: insertedParameter tells it of a method
				// doing nothing else; a deprecated one's calls of its replacement must show it.
				boolean passedOn = inserted >= 0 && (replacement == null || passesItsParameters(chosen, target, overload, inserted));
				List<Runnable> locals = LocalRepairs.localsFit(handler, overload) ? List.of()
						: localsInOverload(handler, target, chosen, overload, inserted, passedOn, found, ctx);
				if (locals == null || captured >= 0 && (found != ats || inserted < 0 && !forwarded || selectors.size() != 1
						|| (mixin.access & Opcodes.ACC_INTERFACE) != 0)) continue;
				locals.forEach(Runnable::run);
				if (captured >= 0) {
					String name = HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated");
					bridges.add(forwarded ? HandlerBridges.bridge(mixin.name, handler, injector, chosen, overload, name)
							: HandlerBridges.insertedParameterBridge(mixin.name, handler, injector, captured, Type.getArgumentTypes(chosen.desc).length, overload,
									inserted, name));
				}
				how = localsGone ? ", which " + loader + " reduced to a call to " : replacement != null ? ", which " + loader + " deprecated for "
						: split ? ", the code of which there " + loader + " split off into " : ", whose code " + loader + " moved into ";
			} else {
				// The injection points exist, but in a constructor nothing calls any more, or in a method the platform deprecated
				// for the one it calls (an @Inject's, at all of its returns, or at its start where the platform's class calls
				// that one in its place): its end, or its start, is that of the one it calls.
				boolean constructor = chosen.name.equals("<init>");
				boolean atStart = inject && !constructor && atStart(ats);
				ClassNode vanilla = vanillaClass(target.name);
				overload = constructor ? ConstructorRepairs.keptConstructorDelegate(chosen, target, vanilla)
						: inject && (atStart || atReturns(ats)) ? deprecatedDelegate(chosen, target, vanilla) : null;
				if (overload == null || !slices.isEmpty() || !atStart && !ConstructorRepairs.atEndOnly(ats) || !LocalRepairs.localsFit(handler, overload)
						|| atStart && !calledInItsPlace(chosen, overload, target, vanilla)) continue;
				if (atStart) why = ", as its class calls it in place of each of vanilla's calls of the first";
				if (takesParameters) {
					// The handler gets the method's own parameters from a bridge taking all of the other one's.
					if (selectors.size() != 1 || (mixin.access & Opcodes.ACC_INTERFACE) != 0 || !ConstructorRepairs.forwardsItsParameters(chosen, overload)
							|| !ConstructorRepairs.takesExactly(handler, chosen)) continue;
					bridges.add(HandlerBridges.bridge(mixin.name, handler, injector, chosen, overload, HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated")));
				}
				how = constructor ? ", which " + loader + " keeps only to call " : ", which " + loader + " deprecated for ";
			}
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) selectors;
			values.set(i, overload.name + overload.desc);
			moved.add(chosen.name + chosen.desc + how + overload.name + overload.desc + "; the injector is pointed there" + why);
		}
		return moved;
	}

	/**
	 * Points an injector at vanilla's method whose parameter the platform's class gave another type (SEAM-12): NeoForge's
	 * {@code CropBlock.getGrowthSpeed} takes the crop's {@code BlockState} where vanilla's takes its {@code Block}, and its
	 * first statement works the block out of it ({@code Block type = state.getBlock()}), into a local its code reads where
	 * vanilla's reads the parameter; the class no longer declares vanilla's method, every caller passing the state (read in
	 * NeoForge 21.1.265, 21.11.45 and the patches of 26.1.2.116 to 26.3.0.95). Balm's hooks name vanilla's method by its
	 * descriptor, which isn't there; Farmer's Delight Refabricated's by its name alone, which Mixin takes for the platform's,
	 * its handler then taking a {@code Block} the method doesn't have. Told from the code, against vanilla's class
	 * (VANILLA-1): the class declares one method of that name, staticness and result with the same parameters but one,
	 * of another reference type, whose first instructions load that parameter, call a method of it without arguments
	 * answering vanilla's type and store the answer in a local stored nowhere else, the parameter itself never stored; and
	 * vanilla's method never stores its parameter. The injector is pointed at the platform's method; a handler taking the
	 * method's parameters (an {@code @Inject}'s before its callback info, any other's after its own) gets them from a bridge
	 * taking the platform's, which gives it what the method works out in that parameter's place
	 * ({@link HandlerBridges#retypedParameterBridge}). A local the handler takes by its type alone or by its ordinal among
	 * those of the platform's parameter type ({@code @ModifyVariable}'s, a MixinExtras {@code @Local}'s), whose locals are
	 * vanilla's in the platform's method (the same names, in order, by the local variable tables), counts the parameter
	 * first, as Mixin does: its ordinal is vanilla's plus one, a lone one's 1, which holds as vanilla's method has no
	 * parameter of the platform's type and the platform's has that one alone, its locals all after its parameters. Which of
	 * a handler's arguments are the method's parameters is told exactly ({@link #ownArguments}): the injector's own come
	 * first, counted from its kind and its point, and what follows must be the method's first parameters, else it isn't
	 * repaired. Nothing is repaired either for an {@code @Inject} capturing locals, an injector naming several methods, a
	 * local taken by its slot, by its name or among the arguments of the platform's parameter type, or one of vanilla's
	 * parameter type however it is taken (that type is the platform's local worked out of the parameter there, not the
	 * parameter); and a selector by name alone, which Mixin takes for the platform's method, only where the handler needs a
	 * bridge or its locals counted, so it applies as it did otherwise. Returns a description of each move.
	 */
	List<String> retypedParameterRepairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx, List<MethodNode> bridges) {
		if (!(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.size() != 1 || Annotations.value(injector, "locals") != null
				|| (mixin.access & Opcodes.ACC_INTERFACE) != 0) return List.of();
		ClassNode vanilla = vanillaClass(target.name);
		if (vanilla == null) return List.of();
		List<String> moved = new ArrayList<>();
		for (int s = 0; s < selectors.size(); s++) {
			if (!(selectors.get(s) instanceof String raw)) continue;
			MemberRef ref = MemberRef.parse(ctx.resolve(raw));
			if (ref.fuzzy() || ref.name() == null) continue;
			List<MethodNode> named = vanilla.methods.stream().filter(m -> m.name.equals(ref.name()) && (ref.desc() == null || m.desc.equals(ref.desc()))).toList();
			if (named.size() != 1) continue;
			MethodNode before = named.get(0);
			if (PreflightAsm.declared(target, before.name, before.desc) != null) continue;
			Retyped retyped = retyped(before, target);
			if (retyped == null) continue;
			// The handler's parameter taking vanilla's (an @Inject's among the method's parameters first, any other's after its own).
			int at = -1;
			List<Type> args = PreflightAsm.handlerArgs(handler);
			Type[] params = Type.getArgumentTypes(before.desc);
			if (args == null) continue;
			if (injector.desc.equals(MixinNames.INJECT)) {
				if (args.isEmpty() || !PreflightAsm.isCallbackInfo(args.get(args.size() - 1))) continue;
				if (args.size() > 1) {
					if (!args.subList(0, Math.min(params.length, args.size() - 1)).equals(List.of(params)) || args.size() - 1 != params.length) continue;
					at = retyped.index();
				}
			} else {
				// Its own arguments, then the method's first parameters, exactly: what it takes past its own is the method's.
				int own = ownArguments(injector, handler, before, ctx);
				if (own < 0 || own > args.size()) continue;
				List<Type> captured = args.subList(own, args.size());
				if (captured.size() > params.length || !captured.equals(List.of(params).subList(0, captured.size()))) continue;
				if (captured.size() > retyped.index()) at = handlerIndex(handler, own + retyped.index());
			}
			if (takesVanillasType(handler, injector, params[retyped.index()])) continue;
			List<Runnable> counted = countingTheParameter(handler, injector, retyped, before, ctx);
			if (counted == null) continue;
			// By its name alone Mixin takes the platform's method itself: repaired only where the handler needs it.
			if (ref.desc() == null && at < 0 && counted.isEmpty()) continue;
			counted.forEach(Runnable::run);
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) selectors;
			values.set(s, retyped.method().name + retyped.method().desc);
			if (at >= 0) {
				bridges.add(HandlerBridges.retypedParameterBridge(mixin.name, handler, injector, at, Type.getArgumentTypes(retyped.method().desc)[retyped.index()],
						retyped.getter(), HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated")));
			}
			String vanillaType = params[retyped.index()].getClassName(), platformType = Type.getArgumentTypes(retyped.method().desc)[retyped.index()].getClassName();
			moved.add(before.name + before.desc + ", which " + loader + "'s " + target.name.substring(target.name.lastIndexOf('/') + 1) + " declares as "
					+ retyped.method().name + retyped.method().desc + ", taking a " + platformType.substring(platformType.lastIndexOf('.') + 1) + " for the "
					+ vanillaType.substring(vanillaType.lastIndexOf('.') + 1) + " it works out of it first (" + retyped.getter().name + "()) and reads in its place;"
					+ " the injector is pointed there" + (at >= 0 ? ", its handler given that " + vanillaType.substring(vanillaType.lastIndexOf('.') + 1) : "")
					+ (counted.isEmpty() ? "" : ", and the locals of type " + platformType + " it takes counted past that parameter, as Mixin counts them")
					+ " (SEAM-12)");
		}
		return moved;
	}

	/** The platform's method in place of vanilla's whose parameter at {@code index} it retyped, and the call working vanilla's out of it. */
	record Retyped(MethodNode method, int index, MethodInsnNode getter) {
	}

	/**
	 * How many of the handler's arguments, MixinExtras sugar aside, are its injector's own, before any of the target
	 * method's parameters it takes, as Mixin and MixinExtras pass them, told from the injector's kind and its one point as
	 * vanilla's method {@code before} has it ({@link #retypedParameterRepairs}); -1 where that can't be told. A value
	 * modifier ({@code @ModifyVariable}, {@code @ModifyExpressionValue}, {@code @ModifyReturnValue}, {@code @ModifyConstant})
	 * takes the value, a {@code @ModifyConstant} of an {@code instanceof} the object and the class; {@code @ModifyArgs} its
	 * {@code Args}; {@code @ModifyArg} all it takes, the argument or every argument of the call, which Mixin's
	 * {@code ModifyArgInjector} passes it (one, or exactly the call's), never the method's parameters. {@code @Redirect},
	 * {@code @WrapWithCondition}, {@code @WrapOperation} and {@code @ModifyReceiver} take the operands of the instruction
	 * their point names, as each of vanilla's instructions it names has them (all alike, or it can't be told): at an
	 * {@code INVOKE} the call's receiver, where it has one, and its arguments; at a {@code FIELD} the receiver, where the
	 * access has one, and the written value, of the accesses of its {@code opcode} where it gives one; at a {@code NEW} the
	 * constructor's arguments; a {@code @WrapOperation} then its {@code Operation}. MixinExtras'
	 * {@code ModifyReceiverInjector} passes its handler what a {@code @Redirect}'s is passed, and refuses, as Mixin's
	 * injectors do, a point its kind can't take (a static call's receiver, a constructor's), wherever it is pointed. An
	 * array element's {@code @Redirect} ({@code args = "array=..."}) takes the array and its indices, not the field
	 * access's operands; it, a point of another kind, or several, can't be told, nor can any other injector.
	 */
	static int ownArguments(AnnotationNode injector, MethodNode handler, MethodNode before, Context ctx) {
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null) return -1;
		String kind = injector.desc;
		if (kind.equals(MixinNames.MODIFY_CONSTANT)) {
			boolean instanceOf = args.size() >= 2 && args.get(0).equals(Type.getType(Object.class)) && args.get(1).equals(Type.getType(Class.class))
					&& Annotations.list(Annotations.value(injector, "constant")).stream().anyMatch(c -> Annotations.value(c, "classValue") != null);
			return instanceOf ? 2 : 1;
		}
		if (MixinNames.VALUE_MODIFIERS.contains(kind) || kind.equals(MixinNames.MODIFY_ARGS)) return 1;
		if (kind.equals(MODIFY_ARG)) return args.size();
		boolean wrapper = kind.equals(MixinNames.WRAP_OPERATION);
		if (!wrapper && !kind.equals(MODIFY_RECEIVER) && !MixinNames.WRAP_WITH_CONDITION.contains(kind) && !kind.equals(MixinNames.REDIRECT)) return -1;
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		if (ats.size() != 1 || !(Annotations.value(ats.get(0), "target") instanceof String raw)) return -1;
		AnnotationNode at = ats.get(0);
		String point = InjectionPoints.pointOf(at);
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy()) return -1;
		if (point.equals("NEW")) {
			int arguments = constructorArguments(ref, before);
			return arguments < 0 ? -1 : arguments + (wrapper ? 1 : 0);
		}
		if (ref.name() == null || ref.desc() == null) return -1;
		if (point.equals("FIELD") && Annotations.value(at, "args") instanceof List<?> pointArgs
				&& pointArgs.stream().anyMatch(a -> a instanceof String arg && arg.startsWith("array="))) return -1;
		int opcode = InjectionPoints.opcodeOf(at);
		int operands = -1;
		for (AbstractInsnNode insn : before.instructions) {
			int n;
			if (point.equals("INVOKE") && insn instanceof MethodInsnNode call && call.name.equals(ref.name()) && call.desc.equals(ref.desc())
					&& (ref.owner() == null || call.owner.equals(ref.owner()))) {
				n = Type.getArgumentTypes(call.desc).length + (call.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1);
			} else if (point.equals("FIELD") && insn instanceof FieldInsnNode field && field.name.equals(ref.name()) && field.desc.equals(ref.desc())
					&& (ref.owner() == null || field.owner.equals(ref.owner())) && (opcode < 0 || field.getOpcode() == opcode)) {
				n = switch (field.getOpcode()) {
					case Opcodes.GETSTATIC -> 0;
					case Opcodes.GETFIELD, Opcodes.PUTSTATIC -> 1;
					default -> 2;
				};
			} else {
				continue;
			}
			if (operands >= 0 && operands != n) return -1;
			operands = n;
		}
		return operands < 0 ? -1 : operands + (wrapper ? 1 : 0);
	}

	/**
	 * The arguments of the constructor a {@code NEW} point names, as each of {@code method}'s calls of it has them (the class
	 * alone names any of its constructors: all alike, or it can't be told), as {@link InjectionPoints#wrappedArityMismatch}
	 * counts them; -1 where it can't be told, or the method makes none.
	 */
	private static int constructorArguments(MemberRef ref, MethodNode method) {
		String type = InjectionPoints.newTarget(ref), ctor = ref.methodDescOr(null);
		if (type == null) return -1;
		String init = ctor == null ? null : ctor.substring(0, ctor.indexOf(')') + 1) + "V";
		int arguments = -1;
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESPECIAL || !call.name.equals("<init>") || !call.owner.equals(type)
					|| init != null && !call.desc.equals(init)) continue;
			int n = Type.getArgumentTypes(call.desc).length;
			if (arguments >= 0 && arguments != n) return -1;
			arguments = n;
		}
		return arguments;
	}

	private static final String MODIFY_ARG = "Lorg/spongepowered/asm/mixin/injection/ModifyArg;";
	private static final String MODIFY_RECEIVER = "Lcom/llamalad7/mixinextras/injector/ModifyReceiver;";

	/**
	 * Whether the handler takes a local of vanilla's parameter type, {@code vanillas}, by any discriminator: a
	 * {@code @ModifyVariable} of that type, or a MixinExtras {@code @Local} of it, or of a reference type, whose local's type
	 * its descriptor doesn't tell. In the platform's method that type is the local it works out of its parameter, not a
	 * parameter, so neither its slot, its ordinal nor its place among the arguments is vanilla's ({@link #retypedParameterRepairs}).
	 */
	private static boolean takesVanillasType(MethodNode handler, AnnotationNode injector, Type vanillas) {
		if (injector.desc.equals(MixinNames.MODIFY_VARIABLE) && Type.getReturnType(handler.desc).equals(vanillas)) return true;
		Type[] own = Type.getArgumentTypes(handler.desc);
		for (int p = 0; p < own.length; p++) {
			boolean ref = own[p].getSort() == Type.OBJECT && own[p].getInternalName().startsWith("com/llamalad7/mixinextras/sugar/ref/");
			if ((own[p].equals(vanillas) || ref) && Annotations.ofParameter(handler, p).stream().anyMatch(a -> a.desc.equals(MixinNames.LOCAL))) return true;
		}
		return false;
	}

	/** {@link #retypedParameterRepairs}'s platform method for vanilla's {@code before} in {@code target}, told from both one's code; null where there is none. */
	static Retyped retyped(MethodNode before, ClassNode target) {
		Type[] vanillaParams = Type.getArgumentTypes(before.desc);
		Retyped found = null;
		for (MethodNode m : target.methods) {
			if (!m.name.equals(before.name) || (m.access & Opcodes.ACC_STATIC) != (before.access & Opcodes.ACC_STATIC) || m.instructions == null
					|| !Type.getReturnType(m.desc).equals(Type.getReturnType(before.desc))) continue;
			Type[] params = Type.getArgumentTypes(m.desc);
			if (params.length != vanillaParams.length) continue;
			int index = -1;
			for (int i = 0; i < params.length; i++) {
				if (params[i].equals(vanillaParams[i])) continue;
				if (index >= 0 || params[i].getSort() != Type.OBJECT || vanillaParams[i].getSort() != Type.OBJECT) {
					index = -2;
					break;
				}
				index = i;
			}
			if (index < 0) continue;
			int slot = parameterSlot(m, index);
			List<AbstractInsnNode> first = new ArrayList<>();
			for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null && first.size() < 3; insn = insn.getNext()) {
				if (insn.getOpcode() >= 0) first.add(insn);
			}
			if (first.size() < 3 || !(first.get(0) instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD || load.var != slot
					|| !(first.get(1) instanceof MethodInsnNode getter) || getter.getOpcode() == Opcodes.INVOKESTATIC || getter.getOpcode() == Opcodes.INVOKESPECIAL
					|| !getter.desc.equals("()" + vanillaParams[index].getDescriptor()) || !(first.get(2) instanceof VarInsnNode store)
					|| store.getOpcode() != Opcodes.ASTORE || store.var < firstLocalSlot(m)) continue;
			if (stores(m, slot) != 0 || stores(m, store.var) != 1 || stores(before, parameterSlot(before, index)) != 0) continue;
			if (found != null) return null;
			found = new Retyped(m, index, getter);
		}
		return found;
	}

	/** How many times {@code method} stores into {@code slot}. */
	private static int stores(MethodNode method, int slot) {
		int n = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof VarInsnNode var && var.var == slot && var.getOpcode() >= Opcodes.ISTORE && var.getOpcode() <= Opcodes.ASTORE) n++;
			if (insn instanceof IincInsnNode inc && inc.var == slot) n++;
		}
		return n;
	}

	/** The slot of {@code method}'s parameter at {@code index}. */
	private static int parameterSlot(MethodNode method, int index) {
		int slot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		Type[] params = Type.getArgumentTypes(method.desc);
		for (int i = 0; i < index; i++) slot += params[i].getSize();
		return slot;
	}

	/** The index among the handler's parameters of its {@code nth} that isn't MixinExtras sugar. */
	private static int handlerIndex(MethodNode handler, int nth) {
		Type[] own = Type.getArgumentTypes(handler.desc);
		for (int i = 0, seen = 0; i < own.length; i++) {
			boolean sugar = Annotations.ofParameter(handler, i).stream().anyMatch(a -> a.desc.startsWith("Lcom/llamalad7/mixinextras/sugar/"));
			if (!sugar && seen++ == nth) return i;
		}
		return -1;
	}

	/**
	 * The changes making the locals the handler takes by the platform's parameter type count that parameter first, as Mixin
	 * counts it ({@link #retypedParameterRepairs}); none where it takes none so; null where one can't be told so. A local
	 * taken by its type alone, the one of that type vanilla's code had there, is the platform's method's one local of the
	 * type past its parameters in scope at each of the injector's points (by its local variable table): ordinal 1, the
	 * parameter's 0. One taken by its ordinal among vanilla's needs vanilla's locals of the type to be the platform's, the
	 * same names in order in both one's tables, which a game jar without them (1.21.1's, obfuscated) can't show. Not one
	 * taken by its slot, its name or among the arguments.
	 */
	private static List<Runnable> countingTheParameter(MethodNode handler, AnnotationNode injector, Retyped retyped, MethodNode before, Context ctx) {
		String desc = Type.getArgumentTypes(retyped.method().desc)[retyped.index()].getDescriptor();
		List<AnnotationNode> discriminators = new ArrayList<>();
		if (injector.desc.equals(MixinNames.MODIFY_VARIABLE) && Type.getReturnType(handler.desc).getDescriptor().equals(desc)) discriminators.add(injector);
		Type[] own = Type.getArgumentTypes(handler.desc);
		for (int p = 0; p < own.length; p++) {
			if (!own[p].getDescriptor().equals(desc)) continue;
			for (AnnotationNode local : Annotations.ofParameter(handler, p)) {
				if (local.desc.equals(MixinNames.LOCAL)) discriminators.add(local);
			}
		}
		// A local taken by its slot is refused whatever its type: the platform's method stores the worked-out one in a slot of
		// its own, which the others' needn't keep.
		if (injector.desc.equals(MixinNames.MODIFY_VARIABLE) && Annotations.value(injector, "index") != null) return null;
		for (int p = 0; p < own.length; p++) {
			for (AnnotationNode local : Annotations.ofParameter(handler, p)) {
				if (local.desc.equals(MixinNames.LOCAL) && Annotations.value(local, "index") != null) return null;
			}
		}
		if (discriminators.isEmpty()) return List.of();
		MethodNode method = retyped.method();
		// Mixin counts the parameters first, by slot: the platform's parameter of that type counts first, and vanilla's
		// ordinals one on, only where the platform's method has this one parameter of that type (and so vanilla's none: the
		// two methods' other parameters are the same).
		if (List.of(Type.getArgumentTypes(method.desc)).stream().filter(t -> t.getDescriptor().equals(desc)).count() != 1) return null;
		List<Runnable> changes = new ArrayList<>();
		for (AnnotationNode d : discriminators) {
			if (Annotations.value(d, "index") != null || Annotations.value(d, "name") != null || Boolean.TRUE.equals(Annotations.value(d, "argsOnly"))) return null;
			Object ordinal = Annotations.value(d, "ordinal");
			if (ordinal != null && !(ordinal instanceof Integer)) return null;
			int shifted;
			if (ordinal instanceof Integer n && n >= 0) {
				List<String> vanillas = localNames(before, desc, firstLocalSlot(before));
				if (vanillas == null || !vanillas.equals(localNames(method, desc, firstLocalSlot(method)))) return null;
				shifted = n + 1;
			} else {
				List<Integer> points = LocalRepairs.mixinPoints(injector, method, ctx);
				if (points == null || points.isEmpty() || method.localVariables == null) return null;
				for (int point : points) {
					long inScope = method.localVariables.stream().filter(lv -> lv.index >= firstLocalSlot(method) && lv.desc.equals(desc)
							&& method.instructions.indexOf(lv.start) <= point && point < method.instructions.indexOf(lv.end)).count();
					if (inScope != 1) return null;
				}
				shifted = 1;
			}
			changes.add(() -> Annotations.put(d, "ordinal", shifted));
		}
		return changes;
	}

	/** The names of {@code method}'s locals of type {@code desc} from {@code from} on, by slot then scope, by its local variable table; null without one. */
	private static List<String> localNames(MethodNode method, String desc, int from) {
		if (method.localVariables == null || method.localVariables.isEmpty()) return null;
		return method.localVariables.stream().filter(lv -> lv.index >= from && lv.desc.equals(desc))
				.sorted(java.util.Comparator.<LocalVariableNode>comparingInt(lv -> lv.index).thenComparingInt(lv -> method.instructions.indexOf(lv.start)))
				.map(lv -> lv.name).toList();
	}

	/**
	 * Points an {@code @Inject} at a method its target class no longer declares, where vanilla's class overrode it, at the
	 * overload the platform's class overrides in its place (PRE-24). The platform added the overload to the superclass,
	 * whose method now only passes its parameters, with a value it works out or defaults ({@link #insertedParameter},
	 * {@link ConstructorRepairs#forwardsItsParameters}), on to it, a virtual call of the instance; the class moved vanilla's
	 * override into an override of the overload. So each call of the method on the class runs the class's overload once,
	 * where it ran vanilla's override, with the same parameters, and the overload's start and returns are the method's.
	 * Forge 47 has no {@code ServerPlayer.changeDimension(ServerLevel)}: {@code Entity}'s calls
	 * {@code changeDimension(level, level.getPortalForcer())}, which {@code ServerPlayer} overrides with vanilla's code and
	 * Forge's event, as {@code ItemEntity}, {@code AbstractVillager} and {@code ThrownEnderpearl} do theirs; Carpet's,
	 * Balm's, FrozenLib's, GlitchCore's and Polymer's dimension change hooks name the method. The platform's own calls of
	 * the overload, which Fabric makes through the method (a teleporter of Forge's, a target of Fabric API's), run the
	 * hooks too. Vanilla's classes (VANILLA-1) must show the move: vanilla's class declares the method, and neither it nor
	 * the superclass declaring the method there has the overload. A handler taking the method's parameters gets them from
	 * a bridge taking the overload's. One injector, without captured locals or a slice, in a class mixin, whose points
	 * are all in the overload. Returns a description of the move, or nothing.
	 */
	List<String> inheritedOverloadRepairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx,
			List<MethodNode> bridges) {
		if (!injector.desc.equals(MixinNames.INJECT) || (mixin.access & Opcodes.ACC_INTERFACE) != 0 || (target.access & Opcodes.ACC_INTERFACE) != 0
				|| Annotations.value(injector, "locals") != null || !Annotations.list(Annotations.value(injector, "slice")).isEmpty()
				|| !(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.size() != 1
				|| !(selectors.get(0) instanceof String raw) || target.superName == null) return List.of();
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		Type[] args = Type.getArgumentTypes(handler.desc);
		if (ats.isEmpty() || args.length == 0 || !PreflightAsm.isCallbackInfo(args[args.length - 1])) return List.of();
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy() || ref.name() == null || ref.name().startsWith("<") || PreflightAsm.addsMethod(mixin, ref)) return List.of();
		for (MethodNode m : target.methods) {
			if (ref.matchesMethod(m.name, m.desc)) return List.of();
		}
		// Vanilla's override, as Mixin would have picked it there.
		ClassNode vanillaTarget = vanillaClass(target.name);
		MethodNode overridden = null;
		for (MethodNode m : vanillaTarget == null ? List.<MethodNode>of() : vanillaTarget.methods) {
			if (ref.matchesMethod(m.name, m.desc)) {
				overridden = m;
				break;
			}
		}
		if (overridden == null || (overridden.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) return List.of();
		// What the class inherits in its place, a class's method passing everything on to the overload, a virtual call.
		PreflightClasses.Code inherited = declaration(target.superName, overridden.name, overridden.desc);
		ClassNode owner = inherited == null ? null : codeOf(inherited.owner());
		MethodNode method = inherited == null ? null : inherited.method();
		if (owner == null || (owner.access & Opcodes.ACC_INTERFACE) != 0 || (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) return List.of();
		MethodInsnNode call = null;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode m) call = m;
		}
		if (call == null || call.getOpcode() != Opcodes.INVOKEVIRTUAL || call.name.startsWith("<") || !isSubtype(target.name, call.owner)) return List.of();
		MethodNode overload = PreflightAsm.declared(target, call.name, call.desc);
		if (overload == null || (overload.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_ABSTRACT)) != 0
				|| !Type.getReturnType(overload.desc).equals(Type.getReturnType(overridden.desc))) return List.of();
		int inserted = insertedParameter(method, overload);
		boolean forwarded = inserted < 0 && ConstructorRepairs.forwardsItsParameters(method, overload);
		if (inserted < 0 && !forwarded) return List.of();
		ClassNode vanillaOwner = vanillaClass(inherited.owner());
		if (vanillaOwner == null || PreflightAsm.declared(vanillaOwner, overridden.name, overridden.desc) == null
				|| PreflightAsm.declared(vanillaOwner, overload.name, overload.desc) != null
				|| PreflightAsm.declared(vanillaTarget, overload.name, overload.desc) != null) return List.of();
		if (InjectionPoints.pointsIn(ats, List.of(), overload, ctx) != Verdict.FOUND) return List.of();
		if (args.length > 1) {
			if (!ConstructorRepairs.takesExactly(handler, method)) return List.of();
			String name = HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated");
			bridges.add(forwarded ? HandlerBridges.bridge(mixin.name, handler, injector, method, overload, name)
					: HandlerBridges.insertedParameterBridge(mixin.name, handler, injector, 0, Type.getArgumentTypes(method.desc).length, overload, inserted, name));
		}
		@SuppressWarnings("unchecked")
		List<Object> values = (List<Object>) selectors;
		values.set(0, overload.name + overload.desc);
		return List.of(overridden.name + overridden.desc + ", which " + loader + "'s " + target.name.replace('/', '.') + " no longer overrides: the "
				+ inherited.owner().replace('/', '.') + " method it inherits only passes its parameters on to " + overload.name + overload.desc
				+ ", which it overrides with vanilla's code; the injector is pointed there");
	}

	/**
	 * Points an {@code @Inject} that captures locals ({@code locals}) in a method NeoForge reduced to a call of an
	 * overload taking one more parameter ({@link #insertedParameter}) at that overload, through a bridge taking the
	 * overload's parameters, the callback info and its locals there as Mixin passes them
	 * ({@link HandlerBridges#capturedLocalsBridge}). The method has no locals left past its parameters, so Mixin can't
	 * capture any there and throws ("Invalid descriptor") whatever the capture mode. Each local the handler captures must
	 * be the overload's one local of its type in scope at each instruction the point picks, among locals whose slots
	 * follow one another from the first past the parameters (what Mixin sees in a slot no local is named for is unknown).
	 * FrozenLib's entry added event in {@code MappedRegistry.register} (CORPUS-51), whose NeoForge 21.1 overload takes the
	 * id and keeps it in a local before the reference, where vanilla's has the reference first; Continuity's emissive
	 * sprites in {@code SpriteSourceList.list} (NeoForge 1.21.11 and 26.x). The capture mode stays as it is (the soften
	 * step made it skip itself where the locals differ). Returns a description of the move, or nothing.
	 */
	List<String> capturedLocalsRepairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx,
			List<MethodNode> bridges) {
		if (!injector.desc.equals(MixinNames.INJECT) || Annotations.value(injector, "locals") == null || (mixin.access & Opcodes.ACC_INTERFACE) != 0
				|| Annotations.value(injector, "slice") != null || !(Annotations.value(injector, "method") instanceof List<?> selectors)
				|| selectors.size() != 1 || !(selectors.get(0) instanceof String raw) || hasParameterAnnotations(handler)) return List.of();
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy() || ref.name() == null) return List.of();
		MethodNode chosen = null;
		for (MethodNode m : target.methods) {
			if (ref.matchesMethod(m.name, m.desc)) {
				chosen = m;
				break;
			}
		}
		if (chosen == null || chosen.maxLocals > firstLocalSlot(chosen)) return List.of();
		// The handler takes the method's parameters, the callback info and the locals it captures.
		Type[] own = Type.getArgumentTypes(chosen.desc);
		Type[] args = Type.getArgumentTypes(handler.desc);
		if (args.length <= own.length + 1 || !Arrays.equals(Arrays.copyOf(args, own.length), own) || !PreflightAsm.isCallbackInfo(args[own.length])
				|| Type.getReturnType(handler.desc) != Type.VOID_TYPE) return List.of();
		MethodNode overload = calledOverload(chosen, target);
		if (overload == null) return List.of();
		int inserted = insertedParameter(chosen, overload);
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		if (inserted < 0 || InjectionPoints.pointsIn(ats, List.of(), overload, ctx) != Verdict.FOUND) return List.of();
		List<Integer> positions = pointPositions(ats, overload, ctx);
		if (positions == null) return List.of();
		List<Type> locals = null;
		for (int position : positions) {
			List<Type> there = localsAt(overload, position);
			if (there == null || locals != null && !locals.equals(there)) return List.of();
			locals = there;
		}
		List<Type> captured = List.of(args).subList(own.length + 1, args.length);
		int[] picked = new int[captured.size()];
		int last = -1;
		for (int i = 0; i < captured.size(); i++) {
			Type type = captured.get(i);
			if (locals.stream().filter(type::equals).count() != 1 || captured.stream().filter(type::equals).count() != 1) return List.of();
			picked[i] = locals.indexOf(type);
			last = Math.max(last, picked[i]);
		}
		bridges.add(HandlerBridges.capturedLocalsBridge(mixin.name, handler, injector, overload, inserted, locals.subList(0, last + 1), picked,
				HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated")));
		@SuppressWarnings("unchecked")
		List<Object> values = (List<Object>) selectors;
		values.set(0, overload.name + overload.desc);
		return List.of(chosen.name + chosen.desc + ", which " + loader + " reduced to a call to " + overload.name + overload.desc
				+ "; the injector is pointed there, taking its locals as they are there");
	}

	/**
	 * Points a {@code @ModifyVariable} that picks its local by its place among the locals of its type ({@code ordinal})
	 * at a load of it ({@code @At("LOAD")}), in a method the platform reduced to a call of a method taking one more
	 * parameter, at that method, where vanilla's version of the method (VANILLA-1) shows the move keeps what the mod
	 * hooks: Puzzles Lib's break speed hook modifies the speed, the first float, at its second load after the
	 * {@code onGround()} call in {@code Player.getDestroySpeed}, which Forge 47 deprecated for {@code getDigSpeed(state,
	 * pos)} and keeps only to call it (PRE-19). The other method's code could have locals of that type first, or more
	 * loads of the local (LOCAL-4), so vanilla's code aligned with it ({@link PatchAlignment}) must show:
	 * <ul>
	 * <li>the parameter it adds isn't of that type, and at the load the hook applies at, the local the ordinal picks among
	 * those its local variable table has in scope there (Mixin's way, parameters first, by slot) is the one it picks among
	 * vanilla's ({@link LocalRepairs#isVanillasLocal}): the patch added none of the type before it;</li>
	 * <li>each of vanilla's loads of that local the point could pick is still there, a load of the local the ordinal picks,
	 * and the slice's ends are vanilla's;</li>
	 * <li>with the point's ordinal, the load it picks in vanilla's code; the ordinal changes where the patch loads the
	 * local before it (Forge 47 passes the speed to its break speed event before returning it). Without one, the patch
	 * may add no load of it, which the hook would modify too.</li>
	 * </ul>
	 * The handler takes the parameters before the added one alone, if any, and no MixinExtras sugar. Without vanilla's
	 * code or a local variable table there, nothing moves. Returns a description of the move, or nothing.
	 */
	List<String> variableByOrdinalRepairs(MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx) {
		if (!injector.desc.equals(MixinNames.MODIFY_VARIABLE) || !(Annotations.value(injector, "ordinal") instanceof Integer ordinal) || ordinal < 0
				|| Annotations.value(injector, "index") != null || Annotations.value(injector, "name") != null
				|| Boolean.TRUE.equals(Annotations.value(injector, "argsOnly")) || !(Annotations.value(injector, "method") instanceof List<?> selectors)
				|| selectors.size() != 1 || !(selectors.get(0) instanceof String raw) || hasParameterAnnotations(handler)) return List.of();
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		if (ats.size() != 1) return List.of();
		AnnotationNode at = ats.get(0);
		String point = InjectionPoints.pointOf(at);
		if (!point.equals("LOAD") || Annotations.value(at, "opcode") != null || Annotations.value(at, "shift") != null || Annotations.value(at, "by") != null) {
			return List.of();
		}
		Type value = Type.getReturnType(handler.desc);
		Type[] args = Type.getArgumentTypes(handler.desc);
		if (value.getSort() == Type.VOID || args.length == 0 || !args[0].equals(value)) return List.of();
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy() || ref.name() == null) return List.of();
		MethodNode chosen = null;
		for (MethodNode m : target.methods) {
			if (ref.matchesMethod(m.name, m.desc)) {
				chosen = m;
				break;
			}
		}
		if (chosen == null) return List.of();
		AnnotationNode slice = InjectionPoints.sliceFor(at, Annotations.list(Annotations.value(injector, "slice")));
		int pointOrdinal = InjectionPoints.ordinalOf(at);
		InjectionPoints.Range inChosen = slice == null ? InjectionPoints.Range.ALL : InjectionPoints.sliceRange(slice, chosen, ctx);
		// The method must have lost the point: no load of the type there (PRE-17).
		if (inChosen == InjectionPoints.Range.UNEVALUATED || InjectionPoints.accessesAnyLocal(true, value, -1, pointOrdinal, inChosen, chosen)) return List.of();
		MethodNode overload = calledOverload(chosen, target);
		int inserted = overload == null ? -1 : insertedParameter(chosen, overload);
		boolean replaced = false;
		if (overload == null) {
			overload = replacementOf(chosen, target);
			inserted = overload == null ? -1 : CallRepairs.insertedArgument(chosen.desc, overload.desc);
			replaced = true;
		}
		if (overload == null || inserted < 0 || (overload.access & Opcodes.ACC_STATIC) != (chosen.access & Opcodes.ACC_STATIC)
				|| Type.getArgumentTypes(overload.desc)[inserted].equals(value) || overload.localVariables == null || overload.localVariables.isEmpty()
				|| capturedPrefix(handler, chosen) > inserted) return List.of();
		ClassNode original = vanillaClass(target.name);
		MethodNode before = original == null ? null : PreflightAsm.declared(original, chosen.name, chosen.desc);
		PatchAlignment alignment = before == null ? null : PatchAlignment.of(before, overload);
		if (alignment == null) return List.of();
		InjectionPoints.Range inVanilla = slice == null ? InjectionPoints.Range.ALL : InjectionPoints.sliceRange(slice, before, ctx);
		InjectionPoints.Range inOverload = slice == null ? InjectionPoints.Range.ALL : InjectionPoints.sliceRange(slice, overload, ctx);
		if (inVanilla == InjectionPoints.Range.UNEVALUATED || inOverload == InjectionPoints.Range.UNEVALUATED) return List.of();
		if (slice != null && (Annotations.value(slice, "from") != null && alignment.placeOf(inVanilla.start()) != inOverload.start()
				|| Annotations.value(slice, "to") != null && alignment.placeOf(inVanilla.end()) != inOverload.end())) return List.of();

		// Where Mixin applies the hook in the other method: the loads of the local the ordinal picks at each.
		int opcode = value.getOpcode(Opcodes.ILOAD);
		List<Integer> matched = new ArrayList<>();
		for (int i = Math.max(inOverload.start(), 0); i <= Math.min(inOverload.end(), overload.instructions.size() - 1); i++) {
			if (!(overload.instructions.get(i) instanceof VarInsnNode load) || load.getOpcode() != opcode) continue;
			int slot = nthLocalOfType(overload, value, ordinal, i, null);
			if (slot == AMBIGUOUS) return List.of();
			if (slot == load.var) matched.add(i);
		}
		// Vanilla's local: the slot of vanilla's loads aligned with those.
		int[] vanillaAt = new int[overload.instructions.size()];
		Arrays.fill(vanillaAt, -1);
		Set<Integer> vanillaPlaces = new HashSet<>();
		for (int i = 0; i < before.instructions.size(); i++) {
			int place = alignment.placeOf(i);
			if (place < 0) continue;
			vanillaAt[place] = i;
			vanillaPlaces.add(place);
		}
		int vanillaSlot = -1;
		for (int i : matched) {
			if (vanillaAt[i] < 0) continue;
			int slot = ((VarInsnNode) before.instructions.get(vanillaAt[i])).var;
			if (vanillaSlot >= 0 && vanillaSlot != slot) return List.of();
			vanillaSlot = slot;
		}
		if (vanillaSlot < 0) return List.of();
		// Each of vanilla's loads of it the point could pick is still one Mixin picks.
		List<Integer> vanillas = new ArrayList<>();
		for (int i = Math.max(inVanilla.start(), 0); i <= Math.min(inVanilla.end(), before.instructions.size() - 1); i++) {
			if (!(before.instructions.get(i) instanceof VarInsnNode load) || load.getOpcode() != opcode || load.var != vanillaSlot) continue;
			int place = alignment.placeOf(i);
			if (place < 0 || !matched.contains(place)) return List.of();
			vanillas.add(place);
		}
		List<Integer> applied;
		int newOrdinal = pointOrdinal;
		if (pointOrdinal >= 0) {
			if (pointOrdinal >= vanillas.size()) return List.of();
			applied = List.of(vanillas.get(pointOrdinal));
			newOrdinal = matched.indexOf(applied.get(0));
		} else {
			if (matched.size() != vanillas.size()) return List.of();
			applied = matched;
		}
		for (int i : applied) {
			int slot = nthLocalOfType(overload, value, ordinal, i, null);
			if (slot < 0 || slot != nthLocalOfType(overload, value, ordinal, i, vanillaPlaces)) return List.of();
		}
		@SuppressWarnings("unchecked")
		List<Object> values = (List<Object>) selectors;
		values.set(0, overload.name + overload.desc);
		String repointed = "";
		if (newOrdinal != pointOrdinal) {
			Annotations.put(at, "ordinal", newOrdinal);
			repointed = ", at its load with ordinal " + newOrdinal + " there, vanilla's with ordinal " + pointOrdinal + " (" + loader
					+ "'s code loads it before)";
		}
		return List.of(chosen.name + chosen.desc + ", which " + loader + (replaced ? " deprecated for " : " reduced to a call to ") + overload.name
				+ overload.desc + "; the injector is pointed there" + repointed + ", the local of type " + value.getClassName() + " with ordinal " + ordinal
				+ " being vanilla's there");
	}

	/** {@link #nthLocalOfType}'s answer where two locals share a slot at the instruction. */
	private static final int AMBIGUOUS = -2;

	/**
	 * The slot of the local with ordinal {@code ordinal} among the locals of {@code type} that {@code method}'s local
	 * variable table has in scope at the instruction at {@code position}, counted as Mixin counts them for a variable
	 * modifier (all of them by slot, {@code this} and the parameters first, a match only past {@code this}); with
	 * {@code vanillaPlaces}, among vanilla's locals alone ({@link LocalRepairs#isVanillasLocal}). -1 for none,
	 * {@link #AMBIGUOUS} where two locals share a slot there.
	 */
	private static int nthLocalOfType(MethodNode method, Type type, int ordinal, int position, Set<Integer> vanillaPlaces) {
		java.util.TreeMap<Integer, LocalVariableNode> bySlot = new java.util.TreeMap<>();
		for (LocalVariableNode lv : method.localVariables) {
			if (!PreflightAsm.inScope(method, lv, position)) continue;
			if (bySlot.put(lv.index, lv) != null) return AMBIGUOUS;
		}
		int base = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		int seen = 0;
		for (LocalVariableNode lv : bySlot.values()) {
			if (!lv.desc.equals(type.getDescriptor()) || vanillaPlaces != null && !LocalRepairs.isVanillasLocal(method, lv, vanillaPlaces)) continue;
			if (seen++ == ordinal) return lv.index >= base ? lv.index : -1;
		}
		return -1;
	}

	/**
	 * Turns an {@code @Inject} at the returns of a private static method that NeoForge deprecated and no longer calls into
	 * a wrapper ({@code @WrapOperation}) of the call NeoForge makes in its place, where vanilla's class calls it: the
	 * handler gets the call's result in a returnable callback info, as at the method's return, and the call returns what
	 * it leaves there. NeoForge 21.1 builds {@code Ingredient}'s codecs with {@code CraftingHelper.makeIngredientCodec}
	 * where vanilla's static initializer calls {@code Ingredient.codec(boolean)}, which it keeps, deprecated, and never
	 * calls ("We take over the codec creation entirely"), so Fabric API's recipe API, whose hook at that method's return
	 * adds Fabric's custom ingredients ({@code fabric:type}) to the codec, never ran, and no recipe using one loaded
	 * (Farmer's Delight's and Tech Reborn's on the 1.21.1 corpus server; DEPRECATED-2).
	 * <p>
	 * Only where nothing else can call the method (private, and neither its class nor that class's nest members call it
	 * any more), the method returns a reference, and each of vanilla's callers makes, in NeoForge's build, as many calls
	 * of one other static method with the method's descriptor as it made of the method, and no other new call of that
	 * descriptor. The callers are static, as the handler is. Returns a description of the change, or nothing.
	 */
	List<String> abandonedMethodWrappers(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx,
			List<MethodNode> bridges) {
		if (!injector.desc.equals(MixinNames.INJECT) || (mixin.access & Opcodes.ACC_INTERFACE) != 0 || (handler.access & Opcodes.ACC_STATIC) == 0
				|| Annotations.value(injector, "locals") != null || Annotations.value(injector, "slice") != null || Annotations.value(injector, "target") != null
				|| Annotations.value(injector, "constraints") != null || !(Annotations.value(injector, "method") instanceof List<?> selectors)
				|| selectors.size() != 1 || !(selectors.get(0) instanceof String raw) || hasParameterAnnotations(handler)
				|| Type.getReturnType(handler.desc) != Type.VOID_TYPE) return List.of();
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		if (ats.isEmpty()) return List.of();
		for (AnnotationNode at : ats) {
			String point = InjectionPoints.pointOf(at);
			if (!point.equals("RETURN") || at.values == null || at.values.size() != 2) return List.of(); // every return, nothing else
		}
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy() || ref.name() == null) return List.of();
		MethodNode method = null;
		for (MethodNode m : target.methods) {
			if (ref.matchesMethod(m.name, m.desc)) {
				method = m;
				break;
			}
		}
		if (method == null || (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) return List.of();
		Type result = Type.getReturnType(method.desc);
		if (result.getSort() != Type.OBJECT && result.getSort() != Type.ARRAY) return List.of();
		// The handler takes the callback info, or the method's parameters and it.
		Type[] args = Type.getArgumentTypes(handler.desc);
		Type[] params = Type.getArgumentTypes(method.desc);
		if (args.length == 0 || !args[args.length - 1].getDescriptor().equals(MixinNames.CALLBACK_INFO_RETURNABLE)
				|| args.length != 1 && !Arrays.equals(Arrays.copyOf(args, args.length - 1), params)) return List.of();
		ClassNode vanilla = vanillaClass(target.name);
		MethodNode vanillaMethod = vanilla == null ? null : PreflightAsm.declared(vanilla, method.name, method.desc);
		if (!PreflightAsm.deprecated(method) || vanillaMethod == null || PreflightAsm.deprecated(vanillaMethod) || target.nestHostClass != null) {
			return List.of();
		}
		List<ClassNode> nest = new ArrayList<>(List.of(target));
		if (target.nestMembers != null) {
			for (String member : target.nestMembers) {
				ClassNode node = gameTarget(member);
				if (node == null) return List.of(); // a nest member's code unknown: it may call the method
				nest.add(node);
			}
		}
		for (ClassNode node : nest) {
			if (calls(node, target.name, method.name, method.desc) > 0) return List.of();
		}
		// Each of vanilla's callers, and what NeoForge's build calls there instead.
		List<String> callers = new ArrayList<>();
		String replacement = null;
		for (MethodNode caller : vanilla.methods) {
			int made = calls(caller, vanilla.name, method.name, method.desc);
			if (made == 0) continue;
			MethodNode patched = PreflightAsm.declared(target, caller.name, caller.desc);
			if (patched == null || (patched.access & Opcodes.ACC_STATIC) == 0) return List.of();
			java.util.Map<String, Integer> before = callsOfDescriptor(caller, method.desc);
			java.util.Map<String, Integer> after = callsOfDescriptor(patched, method.desc);
			before.merge(vanilla.name + "." + method.name, -made, Integer::sum);
			String added = null;
			for (var e : after.entrySet()) {
				int extra = e.getValue() - before.getOrDefault(e.getKey(), 0);
				if (extra < 0) return List.of(); // a call of that descriptor vanilla makes there is gone too
				if (extra == 0) continue;
				if (added != null || extra != made) return List.of();
				added = e.getKey();
			}
			for (var e : before.entrySet()) {
				if (e.getValue() > after.getOrDefault(e.getKey(), 0)) return List.of();
			}
			if (added == null || replacement != null && !replacement.equals(added)) return List.of();
			replacement = added;
			callers.add(patched.name + patched.desc);
		}
		if (replacement == null) return List.of();
		int dot = replacement.lastIndexOf('.');
		String owner = replacement.substring(0, dot);
		String name = replacement.substring(dot + 1);
		if (owner.equals(target.name) && name.equals(method.name)) return List.of();
		// The wrapper: (the call's arguments, the operation) -> its result, as the handler leaves it.
		List<Type> wrapperParams = new ArrayList<>(List.of(params));
		wrapperParams.add(Type.getType(MixinNames.OPERATION));
		MethodNode bridge = HandlerBridges.bridgeMethod(true, HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated"), wrapperParams, result);
		InsnList code = bridge.instructions;
		int operation = HandlerBridges.slotOf(true, wrapperParams, params.length);
		int resultSlot = HandlerBridges.slotOf(true, wrapperParams, wrapperParams.size());
		code.add(new VarInsnNode(Opcodes.ALOAD, operation));
		code.add(new LdcInsnNode(params.length));
		code.add(new TypeInsnNode(Opcodes.ANEWARRAY, "java/lang/Object"));
		for (int i = 0; i < params.length; i++) {
			code.add(new InsnNode(Opcodes.DUP));
			code.add(new LdcInsnNode(i));
			code.add(new VarInsnNode(params[i].getOpcode(Opcodes.ILOAD), HandlerBridges.slotOf(true, wrapperParams, i)));
			HandlerBridges.box(code, params[i]);
			code.add(new InsnNode(Opcodes.AASTORE));
		}
		code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, Type.getType(MixinNames.OPERATION).getInternalName(), "call", "([Ljava/lang/Object;)Ljava/lang/Object;", true));
		// new CallbackInfoReturnable(name, cancellable, result), kept in a local
		String cir = Type.getType(MixinNames.CALLBACK_INFO_RETURNABLE).getInternalName();
		code.add(new VarInsnNode(Opcodes.ASTORE, resultSlot));
		code.add(new TypeInsnNode(Opcodes.NEW, cir));
		code.add(new InsnNode(Opcodes.DUP));
		code.add(new LdcInsnNode(method.name));
		code.add(new InsnNode(Boolean.TRUE.equals(Annotations.value(injector, "cancellable")) ? Opcodes.ICONST_1 : Opcodes.ICONST_0));
		code.add(new VarInsnNode(Opcodes.ALOAD, resultSlot));
		code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, cir, "<init>", "(Ljava/lang/String;ZLjava/lang/Object;)V", false));
		code.add(new VarInsnNode(Opcodes.ASTORE, resultSlot + 1));
		int stack = 0;
		if (args.length > 1) {
			for (int i = 0; i < params.length; i++) {
				code.add(new VarInsnNode(params[i].getOpcode(Opcodes.ILOAD), HandlerBridges.slotOf(true, wrapperParams, i)));
				stack += params[i].getSize();
			}
		}
		code.add(new VarInsnNode(Opcodes.ALOAD, resultSlot + 1));
		code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, mixin.name, handler.name, handler.desc, false));
		code.add(new VarInsnNode(Opcodes.ALOAD, resultSlot + 1));
		code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, cir, "getReturnValue", "()Ljava/lang/Object;", false));
		code.add(new TypeInsnNode(Opcodes.CHECKCAST, result.getSort() == Type.ARRAY ? result.getDescriptor() : result.getInternalName()));
		code.add(new InsnNode(Opcodes.ARETURN));
		// Filling the arguments' array (the operation, the array twice, an index and a value of up to two slots), making
		// the callback info (two references, a name, a flag, the result) or passing the handler its arguments.
		bridge.maxStack = Math.max(6, Math.max(5, stack + 1));
		bridge.maxLocals = resultSlot + 2;
		AnnotationNode wrapper = new AnnotationNode(MixinNames.WRAP_OPERATION);
		Annotations.put(wrapper, "method", new ArrayList<>(callers));
		AnnotationNode wrappedAt = new AnnotationNode(MixinNames.AT);
		Annotations.put(wrappedAt, "value", "INVOKE");
		Annotations.put(wrappedAt, "target", "L" + owner + ";" + name + method.desc);
		Annotations.put(wrapper, "at", new ArrayList<>(List.of(wrappedAt)));
		if (Annotations.value(injector, "remap") != null) Annotations.put(wrapper, "remap", Annotations.value(injector, "remap"));
		HandlerBridges.replaceInjector(handler, injector, wrapper, bridge);
		bridges.add(bridge);
		return List.of(method.name + method.desc + ", which " + loader + " deprecated and no longer calls: where vanilla's class calls it ("
				+ String.join(", ", callers) + "), " + loader + "'s calls " + owner.replace('/', '.') + "." + name + method.desc
				+ "; the injector wraps that call, handing the handler its result as at the method's return");
	}

	/** How many calls of {@code owner.name desc} {@code node}'s methods make. */
	private static int calls(ClassNode node, String owner, String name, String desc) {
		int count = 0;
		for (MethodNode m : node.methods) count += calls(m, owner, name, desc);
		return count;
	}

	/** How many calls of {@code owner.name desc} {@code method} makes. */
	private static int calls(MethodNode method, String owner, String name, String desc) {
		int count = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name) && call.desc.equals(desc)) count++;
		}
		return count;
	}

	/** The static calls of methods with descriptor {@code desc} {@code method} makes, counted by {@code owner.name}. */
	private static java.util.Map<String, Integer> callsOfDescriptor(MethodNode method, String desc) {
		java.util.Map<String, Integer> found = new java.util.TreeMap<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC && call.desc.equals(desc)) {
				found.merge(call.owner + "." + call.name, 1, Integer::sum);
			}
		}
		return found;
	}

	/** Whether any parameter of {@code handler} carries an annotation (MixinExtras sugar, {@code @Coerce}). */
	static boolean hasParameterAnnotations(MethodNode handler) {
		for (int i = 0; i < Type.getArgumentTypes(handler.desc).length; i++) {
			if (!Annotations.ofParameter(handler, i).isEmpty()) return true;
		}
		return false;
	}

	/** The first local variable slot past {@code method}'s parameters (and {@code this}). */
	static int firstLocalSlot(MethodNode method) {
		int slot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		for (Type t : Type.getArgumentTypes(method.desc)) slot += t.getSize();
		return slot;
	}

	/**
	 * The types of {@code method}'s locals past its parameters in scope at the instruction at {@code position}, by slot,
	 * as a capturing handler takes them; null without a local variable table, or where two locals share a slot there or
	 * a slot before the last is no named local's.
	 */
	private static List<Type> localsAt(MethodNode method, int position) {
		if (method.localVariables == null || method.localVariables.isEmpty()) return null;
		int first = firstLocalSlot(method);
		java.util.TreeMap<Integer, LocalVariableNode> bySlot = new java.util.TreeMap<>();
		for (LocalVariableNode lv : method.localVariables) {
			if (lv.index < first || !PreflightAsm.inScope(method, lv, position)) continue;
			if (bySlot.put(lv.index, lv) != null) return null;
		}
		List<Type> types = new ArrayList<>();
		int next = first;
		for (var e : bySlot.entrySet()) {
			if (e.getKey() != next) return null;
			Type type = Type.getType(e.getValue().desc);
			types.add(type);
			next += type.getSize();
		}
		return types;
	}

	/**
	 * Points a {@code @ModifyConstant} whose constants are in none of the methods it targets at the code NeoForge's
	 * patches split off from one ({@link #splitOff}), when they all are there: Carpet's update flag in
	 * {@code Level.setBlock}, now in {@code markAndNotifyBlock} (SPLIT-2). Only a handler taking the constant alone moves
	 * (others take the method's parameters too), and one sharing none of its mixin's state with its other injectors.
	 * Returns a description of each move.
	 */
	List<String> constantSplitRepairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx) {
		if (!injector.desc.equals(MixinNames.MODIFY_CONSTANT) || !(Annotations.value(injector, "method") instanceof List<?> selectors)
				|| Annotations.value(injector, "slice") != null || PreflightAsm.handlerArgs(handler) == null || PreflightAsm.handlerArgs(handler).size() != 1) return List.of();
		List<AnnotationNode> constants = Annotations.list(Annotations.value(injector, "constant"));
		if (constants.isEmpty() || constants.stream().anyMatch(c -> Annotations.value(c, "ordinal") != null || Annotations.value(c, "slice") != null
				|| InjectionPoints.constantDescription(c) == null)) return List.of();
		List<String> moved = new ArrayList<>();
		for (int i = 0; i < selectors.size(); i++) {
			if (!(selectors.get(i) instanceof String raw)) continue;
			MemberRef ref = MemberRef.parse(ctx.resolve(raw));
			if (ref.fuzzy() || ref.name() == null) continue;
			MethodNode chosen = null;
			for (MethodNode m : target.methods) {
				if (ref.matchesMethod(m.name, m.desc)) {
					chosen = m;
					break;
				}
			}
			MethodNode from = chosen;
			if (from == null || constants.stream().anyMatch(c -> InjectionPoints.constantVerdict(c, from) != Verdict.MISSING)) continue;
			MethodNode split = splitOff(from, target, m -> constants.stream().allMatch(c -> InjectionPoints.constantVerdict(c, m) == Verdict.FOUND));
			if (split == null || (split.access & Opcodes.ACC_STATIC) != (from.access & Opcodes.ACC_STATIC)
					|| !independentOf(mixin).contains(handler.name + handler.desc)) continue;
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) selectors;
			values.set(i, split.name + split.desc);
			moved.add(from.name + from.desc + ", the code of which there " + loader + " split off into " + split.name + split.desc
					+ "; the injector is pointed there");
		}
		return moved;
	}

	/**
	 * The one method of the class {@code method} calls in which the injection points are, when none of them is anywhere
	 * in {@code method} (no ordinal, no slice) and nothing else in the class calls it: code NeoForge's patches split off
	 * into a method of their own, as {@code Level.setBlock}'s neighbour updates into {@code markAndNotifyBlock}
	 * (SPLIT-1). Null when none or several are.
	 */
	private static MethodNode splitOff(MethodNode method, ClassNode target, List<AnnotationNode> ats, List<AnnotationNode> slices, Context ctx) {
		if (!slices.isEmpty() || ats.stream().anyMatch(at -> Annotations.value(at, "ordinal") != null)) return null;
		return splitOff(method, target, callee -> InjectionPoints.pointsIn(ats, slices, callee, ctx) == Verdict.FOUND);
	}

	/**
	 * The one method of the class {@code method} calls that {@code holds} the injection points, when nothing else in the
	 * class calls it but methods that only pass their parameters on to it: NeoForge's way of keeping an entry point that
	 * skips its event, as {@code PersistentEntitySectionManager.addNewEntityWithoutEvent} next to {@code addEntity}, whose
	 * code it split off into {@code addEntityWithoutEvent} (SPLIT-2). Such a method is how this game build gets to the code
	 * a vanilla method of the class did. Null when none or several are.
	 */
	private static MethodNode splitOff(MethodNode method, ClassNode target, Predicate<MethodNode> holds) {
		MethodNode found = null;
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof MethodInsnNode call) || !call.owner.equals(target.name)) continue;
			MethodNode callee = PreflightAsm.declared(target, call.name, call.desc);
			if (callee == null || callee == method || callee == found || callee.name.startsWith("<") || !holds.test(callee)) continue;
			if (found != null) return null;
			found = callee;
		}
		if (found == null) return null;
		int calls = 0;
		for (MethodNode m : target.methods) {
			if (m != method && onlyCalls(m, target, found)) continue;
			for (AbstractInsnNode insn : m.instructions) {
				if (insn instanceof MethodInsnNode call && call.owner.equals(target.name) && call.name.equals(found.name) && call.desc.equals(found.desc)) calls++;
			}
		}
		return calls == 1 ? found : null;
	}

	/** Whether {@code method} does nothing but call {@code callee} of its class, with its parameters and constants, and return. */
	private static boolean onlyCalls(MethodNode method, ClassNode target, MethodNode callee) {
		boolean called = false;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() < 0) continue; // labels, line numbers, frames
			if (called) return PreflightAsm.isReturn(insn.getOpcode());
			if (insn instanceof MethodInsnNode call) {
				if (!call.owner.equals(target.name) || !call.name.equals(callee.name) || !call.desc.equals(callee.desc)) return false;
				called = true;
			} else if (!(insn instanceof VarInsnNode load && load.getOpcode() >= Opcodes.ILOAD && load.getOpcode() <= Opcodes.ALOAD)
					&& !(insn.getOpcode() >= Opcodes.ACONST_NULL && insn.getOpcode() <= Opcodes.LDC)) {
				return false;
			}
		}
		return false;
	}

	/**
	 * The method NeoForge's build replaced {@code method} with: the one method of the class it calls taking its parameters
	 * and one more, when NeoForge marks {@code method} deprecated, which vanilla's methods never are (DEPRECATED-1).
	 * {@code BoneMealItem.growCrop}'s code is in {@code applyBonemeal} there, which also takes the player. Where it calls
	 * none, the one other method of its name taking them and one more: Forge 52's {@code ParticleEngine.render} calls
	 * itself where Forge meant its overload taking a frustum, which the game calls instead (IRIS-2). Null otherwise.
	 */
	static MethodNode replacementOf(MethodNode method, ClassNode target) {
		if (!PreflightAsm.deprecated(method)) return null;
		MethodNode found = null;
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof MethodInsnNode call) || !call.owner.equals(target.name) || CallRepairs.insertedArgument(method.desc, call.desc) < 0) continue;
			MethodNode callee = PreflightAsm.declared(target, call.name, call.desc);
			if (callee == null || callee == found || (callee.access & Opcodes.ACC_STATIC) != (method.access & Opcodes.ACC_STATIC)) continue;
			if (found != null) return null;
			found = callee;
		}
		if (found != null) return found;
		for (MethodNode m : target.methods) {
			if (!m.name.equals(method.name) || CallRepairs.insertedArgument(method.desc, m.desc) < 0
					|| (m.access & Opcodes.ACC_STATIC) != (method.access & Opcodes.ACC_STATIC)) continue;
			if (found != null) return null;
			found = m;
		}
		return found;
	}

	/**
	 * The method of its class that {@code method}, which the platform marks deprecated, hands everything to: its body
	 * passes its parameters in order and then defaults to that one and returns its result
	 * ({@link ConstructorRepairs#forwardsItsParameters}), and the platform added that one
	 * ({@link ConstructorRepairs#platformAdded}). The platform's code calls it in {@code method}'s place, so an injection
	 * at the end of {@code method} runs only where something else still calls that, while the end of the other one is
	 * the same moment for both: NeoForge 21.1 keeps {@code HumanoidArmorLayer.renderArmorPiece} as a call of an overload
	 * that also takes the limb animation's values, which its {@code render} calls instead (Figura's armour hooks,
	 * PRE-20). Vanilla's own deprecated methods that pass their parameters on call a method vanilla has. Null otherwise.
	 */
	static MethodNode deprecatedDelegate(MethodNode method, ClassNode target, ClassNode vanilla) {
		if (method.name.startsWith("<") || !PreflightAsm.deprecated(method)) return null;
		MethodInsnNode call = null;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode m) call = m;
		}
		MethodNode delegate = call == null || !call.owner.equals(target.name) ? null : PreflightAsm.declared(target, call.name, call.desc);
		return delegate != null && ConstructorRepairs.forwardsItsParameters(method, delegate) && ConstructorRepairs.platformAdded(method, delegate, vanilla)
				? delegate : null;
	}

	/** Whether every injection point is {@code RETURN} with no ordinal: all of the method's returns. */
	private static boolean atReturns(List<AnnotationNode> ats) {
		for (AnnotationNode at : ats) {
			if (!(Annotations.value(at, "value") instanceof String v) || !v.equalsIgnoreCase("RETURN") || Annotations.value(at, "ordinal") != null) return false;
		}
		return true;
	}

	/** Whether every injection point is {@code HEAD}, not shifted: the method's start. */
	private static boolean atStart(List<AnnotationNode> ats) {
		for (AnnotationNode at : ats) {
			if (!(Annotations.value(at, "value") instanceof String v) || !v.equalsIgnoreCase("HEAD") || Annotations.value(at, "shift") != null) return false;
		}
		return true;
	}

	/**
	 * Whether the platform's class calls {@code overload}, which {@code method} only passes its parameters on to
	 * ({@link #deprecatedDelegate}), in place of each of vanilla's calls of {@code method} (in {@code vanilla}, its class
	 * there), so that {@code overload} starts where, and as often as, vanilla's {@code method} did: {@code method} is
	 * private in vanilla's class and {@code overload} in the platform's, so no other class calls them but the classes of
	 * their nests, which are counted too; each method there calls them (the platform's {@code method} or
	 * {@code overload}, as the one calls the other) as many times as vanilla's calls {@code method}, at least once in
	 * all, each call inside as many backward jumps (loops); and no method handle names them, which may be called from
	 * anywhere. NeoForge 21.1's {@code HumanoidArmorLayer.render} calls the overload of {@code renderArmorPiece} taking
	 * the limb animation's values four times, where vanilla's calls {@code renderArmorPiece} four times (ARMOR-1).
	 * {@code ModelBlockRenderer.tesselateBlock} is public, for the other classes that call it (NeoForge 21.1's section
	 * compiler, once per render type of a block), so Indigo's hook at its start stays (FRAPI-5).
	 */
	private boolean calledInItsPlace(MethodNode method, MethodNode overload, ClassNode target, ClassNode vanilla) {
		MethodNode before = vanilla == null ? null : PreflightAsm.declared(vanilla, method.name, method.desc);
		if (before == null || (before.access & Opcodes.ACC_PRIVATE) == 0 || (overload.access & Opcodes.ACC_PRIVATE) == 0) return false;
		java.util.Map<String, List<Integer>> made = callsByMethod(vanilla, method, method, this::vanillaClass);
		return made != null && !made.isEmpty() && made.equals(callsByMethod(target, method, overload, this::gameTarget));
	}

	/**
	 * The calls of {@code method} or {@code overload} of {@code node} that the methods of {@code node} (but
	 * {@code method}) and of its nest members make, by class and method: each call's count of backward jumps around it,
	 * in order. Null where {@code node} is another class's nest member, a nest member can't be read, or a method handle
	 * names either method.
	 */
	static java.util.Map<String, List<Integer>> callsByMethod(ClassNode node, MethodNode method, MethodNode overload,
			java.util.function.Function<String, ClassNode> classes) {
		if (node.nestHostClass != null) return null;
		List<ClassNode> nest = new ArrayList<>(List.of(node));
		for (String member : node.nestMembers == null ? List.<String>of() : node.nestMembers) {
			ClassNode read = classes.apply(member);
			if (read == null) return null;
			nest.add(read);
		}
		Predicate<String> named = nameAndDesc -> nameAndDesc.equals(method.name + method.desc) || nameAndDesc.equals(overload.name + overload.desc);
		java.util.Map<String, List<Integer>> calls = new java.util.TreeMap<>();
		for (ClassNode c : nest) {
			for (MethodNode m : c.methods) {
				if (c == node && m.name.equals(method.name) && m.desc.equals(method.desc)) continue;
				List<Integer> jumps = new ArrayList<>();
				for (int i = 0; i < m.instructions.size(); i++) {
					AbstractInsnNode insn = m.instructions.get(i);
					Object[] constants = insn instanceof InvokeDynamicInsnNode indy ? indy.bsmArgs
							: insn instanceof LdcInsnNode ldc ? new Object[] {ldc.cst} : new Object[0];
					for (Object constant : constants) {
						if (constant instanceof Handle handle && handle.getOwner().equals(node.name) && named.test(handle.getName() + handle.getDesc())) {
							return null;
						}
					}
					if (insn instanceof MethodInsnNode call && call.owner.equals(node.name) && named.test(call.name + call.desc)) jumps.add(backwardJumpsAround(m, i));
				}
				if (!jumps.isEmpty()) calls.put(c.name + "." + m.name + m.desc, jumps);
			}
		}
		return calls;
	}

	/** How many jumps of {@code method} after the instruction at {@code index} go back to it or before it. */
	private static int backwardJumpsAround(MethodNode method, int index) {
		int jumps = 0;
		for (int i = index + 1; i < method.instructions.size(); i++) {
			if (method.instructions.get(i) instanceof JumpInsnNode jump && method.instructions.indexOf(jump.label) <= index) jumps++;
		}
		return jumps;
	}

	/** The one other overload of the same name {@code method} calls, or null (none, or several). */
	static MethodNode calledOverload(MethodNode method, ClassNode target) {
		MethodNode overload = null;
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof MethodInsnNode call) || !call.owner.equals(target.name) || !call.name.equals(method.name)
					|| call.desc.equals(method.desc)) continue;
			MethodNode candidate = PreflightAsm.declared(target, call.name, call.desc);
			if (candidate == null || candidate == overload) continue;
			if (overload != null) return null; // several overloads: ambiguous
			overload = candidate;
		}
		return overload;
	}

	/**
	 * The index of the one parameter {@code overload} has that {@code method} doesn't, when {@code method} only calls
	 * {@code overload} with its own parameters in order and a value it works out for that one (no stores or jumps), and
	 * returns the result: NeoForge's way of adding a parameter while keeping vanilla's signature, as
	 * {@code MappedRegistry.register(key, value, info)} calling {@code register(this.byId.size(), key, value, info)}. -1
	 * otherwise.
	 */
	static int insertedParameter(MethodNode method, MethodNode overload) {
		if ((overload.access & Opcodes.ACC_STATIC) != (method.access & Opcodes.ACC_STATIC)) return -1;
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() >= 0) code.add(insn); // not labels, line numbers or frames
		}
		if (code.size() < 3 || !(code.get(code.size() - 2) instanceof MethodInsnNode call) || !call.name.equals(overload.name)
				|| !call.desc.equals(overload.desc) || code.get(code.size() - 1).getOpcode() != Type.getReturnType(method.desc).getOpcode(Opcodes.IRETURN)) return -1;
		for (int i = 0; i < code.size() - 2; i++) {
			int op = code.get(i).getOpcode();
			boolean stores = op >= Opcodes.ISTORE && op <= Opcodes.SASTORE || op == Opcodes.PUTFIELD || op == Opcodes.PUTSTATIC || op == Opcodes.IINC;
			if (stores || code.get(i) instanceof JumpInsnNode || code.get(i) instanceof TableSwitchInsnNode || code.get(i) instanceof LookupSwitchInsnNode
					|| PreflightAsm.isReturn(op) || op == Opcodes.ATHROW) return -1;
		}
		return passedOnWith(method, call);
	}

	/**
	 * The index of the one argument of {@code call}, a call of a method taking {@code method}'s parameters and one more,
	 * that isn't one of {@code method}'s parameters as {@code method} has it: each other argument is a plain load of the
	 * parameter in its place (a receiver, {@code this}), which no instruction of {@code method} stores into, as
	 * {@link #pushedBy} tells which instruction pushed each. -1 otherwise.
	 */
	static int passedOnWith(MethodNode method, MethodInsnNode call) {
		Type[] own = Type.getArgumentTypes(method.desc);
		Type[] all = Type.getArgumentTypes(call.desc);
		boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
		if (all.length != own.length + 1 || isStatic != (call.getOpcode() == Opcodes.INVOKESTATIC)) return -1;
		int[] slots = new int[own.length];
		int slot = isStatic ? 0 : 1;
		for (int i = 0; i < own.length; i++) {
			slots[i] = slot;
			slot += own[i].getSize();
		}
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof VarInsnNode var && var.getOpcode() >= Opcodes.ISTORE && var.getOpcode() <= Opcodes.ASTORE && var.var < slot
					|| insn instanceof IincInsnNode inc && inc.var < slot) return -1;
		}
		AbstractInsnNode[] pushed = pushedBy(method, call);
		if (pushed == null) return -1;
		int offset = isStatic ? 0 : 1;
		if (!isStatic && !isLoad(pushed[0], Type.getObjectType("java/lang/Object"), 0)) return -1;
		int inserted = -1;
		int j = 0;
		for (int k = 0; k < all.length; k++) {
			if (j < own.length && own[j].equals(all[k]) && isLoad(pushed[offset + k], own[j], slots[j])) {
				j++;
			} else if (inserted < 0) {
				inserted = k;
			} else {
				return -1;
			}
		}
		return j == own.length && inserted >= 0 && !isAnyParameterLoad(pushed[offset + inserted], own, slots) ? inserted : -1;
	}

	/** Whether {@code insn} loads one of the parameters ({@code own}, in {@code slots}). */
	private static boolean isAnyParameterLoad(AbstractInsnNode insn, Type[] own, int[] slots) {
		for (int j = 0; j < own.length; j++) {
			if (isLoad(insn, own[j], slots[j])) return true;
		}
		return false;
	}

	/**
	 * The instruction that pushed each value {@code call} takes (its receiver first), found walking back from it over
	 * instructions that only take and push values: loads, constants, field reads, calls, casts, array reads, arithmetic and
	 * comparisons, each pushing at most one. Null where another instruction comes first, or one of the method's jumps,
	 * switches or exception handlers leads among them.
	 */
	static AbstractInsnNode[] pushedBy(MethodNode method, MethodInsnNode call) {
		Set<LabelNode> entered = PreflightAsm.jumpTargets(method);
		int values = Type.getArgumentTypes(call.desc).length + (call.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1);
		AbstractInsnNode[] pushed = new AbstractInsnNode[values];
		// The stack before the instruction looked at, top last: the index of the call's value each entry is, or -1.
		List<Integer> stack = new ArrayList<>();
		for (int i = 0; i < values; i++) stack.add(i);
		int open = values;
		for (AbstractInsnNode insn = call.getPrevious(); open > 0; insn = insn.getPrevious()) {
			if (insn == null || entered.contains(insn)) return null;
			if (insn.getOpcode() < 0) continue;
			int[] effect = stackEffect(insn);
			if (effect == null || stack.size() < effect[1]) return null;
			if (effect[1] == 1) {
				int value = stack.remove(stack.size() - 1);
				if (value >= 0) {
					pushed[value] = insn;
					open--;
				}
			}
			for (int i = 0; i < effect[0]; i++) stack.add(-1);
		}
		return pushed;
	}

	/** How many values {@code insn} takes and pushes ({@link #pushedBy}'s instructions), or null for another. */
	private static int[] stackEffect(AbstractInsnNode insn) {
		int op = insn.getOpcode();
		if (op >= Opcodes.ACONST_NULL && op <= Opcodes.LDC || op >= Opcodes.ILOAD && op <= Opcodes.ALOAD || op == Opcodes.GETSTATIC) return new int[] {0, 1};
		if (op >= Opcodes.IALOAD && op <= Opcodes.SALOAD || op >= Opcodes.IADD && op <= Opcodes.DREM || op >= Opcodes.ISHL && op <= Opcodes.LXOR
				|| op >= Opcodes.LCMP && op <= Opcodes.DCMPG) return new int[] {2, 1};
		if (op >= Opcodes.INEG && op <= Opcodes.DNEG || op >= Opcodes.I2L && op <= Opcodes.I2S || op == Opcodes.GETFIELD || op == Opcodes.CHECKCAST
				|| op == Opcodes.INSTANCEOF || op == Opcodes.ARRAYLENGTH) return new int[] {1, 1};
		if (insn instanceof MethodInsnNode m && !m.name.startsWith("<")) {
			return new int[] {Type.getArgumentTypes(m.desc).length + (op == Opcodes.INVOKESTATIC ? 0 : 1), Type.getReturnType(m.desc) == Type.VOID_TYPE ? 0 : 1};
		}
		if (insn instanceof InvokeDynamicInsnNode indy) {
			return new int[] {Type.getArgumentTypes(indy.desc).length, Type.getReturnType(indy.desc) == Type.VOID_TYPE ? 0 : 1};
		}
		return null;
	}

	private static boolean isLoad(AbstractInsnNode insn, Type type, int slot) {
		return insn instanceof VarInsnNode load && load.getOpcode() == type.getOpcode(Opcodes.ILOAD) && load.var == slot;
	}

	/**
	 * How many of {@code method}'s first parameters a handler that isn't an {@code @Inject}'s may take after its own,
	 * before any MixinExtras sugar, as Mixin passes them: the most its own end with, which may count some of its own too
	 * (never too few). 0 when they end with none. Only ever a bound that keeps a handler from moving, never a place a bridge
	 * takes the parameters from: too many only refuses a move that would have been sound.
	 */
	private static int capturedPrefix(MethodNode handler, MethodNode method) {
		Type[] own = Type.getArgumentTypes(handler.desc);
		List<Type> args = new ArrayList<>();
		for (int i = 0; i < own.length; i++) {
			if (Annotations.ofParameter(handler, i).stream().noneMatch(a -> a.desc.startsWith("Lcom/llamalad7/mixinextras/sugar/"))) args.add(own[i]);
		}
		List<Type> params = List.of(Type.getArgumentTypes(method.desc));
		for (int k = Math.min(params.size(), args.size()); k > 0; k--) {
			if (args.subList(args.size() - k, args.size()).equals(params.subList(0, k))) return k;
		}
		return 0;
	}

	/**
	 * Whether each of {@code method}'s calls of {@code overload} of {@code target} (one at least) passes it
	 * {@code method}'s parameters and, at {@code inserted}, a value of its own ({@link #passedOnWith}).
	 * {@code BoneMealItem.growCrop} calls {@code applyBonemeal(stack, level, pos, null)} so, on a server level.
	 */
	static boolean passesItsParameters(MethodNode method, ClassNode target, MethodNode overload, int inserted) {
		if (inserted < 0 || (method.access & Opcodes.ACC_STATIC) != (overload.access & Opcodes.ACC_STATIC)) return false;
		int calls = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof MethodInsnNode call) || !call.owner.equals(target.name) || !call.name.equals(overload.name) || !call.desc.equals(overload.desc)) {
				continue;
			}
			if (passedOnWith(method, call) != inserted) return false;
			calls++;
		}
		return calls > 0;
	}

	/**
	 * How the handler's {@code @Local}s find their locals in {@code overload}, an injector moved there from {@code chosen},
	 * whose code moved there: by type, when one local of that type besides the parameter the method inserted
	 * ({@code inserted}) is in scope at each instruction the injection point picks ({@link #pointPositions}), which the
	 * {@code @Local} then names by its ordinal (MixinExtras counts the parameters too): architectury's explosion hook takes
	 * the entities' list in {@code ServerExplosion.hurtEntities}, whose overload takes the exploded blocks' list too; by
	 * its ordinal, which Mixin reads before a slot or a name, as {@link #vanillasOrdinalThere} works it out, where
	 * {@code passedOn} says {@code chosen} passes its own parameters on to the overload with the inserted one; by name,
	 * when the overload has a local of that name; or, as {@link LocalRepairs#localsFit} allows, a parameter. The changes to
	 * make, or null when one can't be found that way.
	 */
	private List<Runnable> localsInOverload(MethodNode handler, ClassNode target, MethodNode chosen, MethodNode overload, int inserted, boolean passedOn,
			List<AnnotationNode> ats, Context ctx) {
		Type[] types = Type.getArgumentTypes(handler.desc);
		Type[] params = Type.getArgumentTypes(overload.desc);
		boolean isStatic = (overload.access & Opcodes.ACC_STATIC) != 0;
		int insertedSlot = -1;
		int slot = isStatic ? 0 : 1;
		for (int i = 0; i < params.length; i++) {
			if (i == inserted) insertedSlot = slot;
			slot += params[i].getSize();
		}
		List<Runnable> changes = new ArrayList<>();
		for (int i = 0; i < types.length; i++) {
			for (AnnotationNode a : Annotations.ofParameter(handler, i)) {
				if (!a.desc.equals(MixinNames.LOCAL)) continue;
				Type type = types[i];
				if (Boolean.TRUE.equals(Annotations.value(a, "argsOnly"))) {
					if (List.of(params).stream().filter(type::equals).count() != 1) return null;
				} else if (type.getDescriptor().startsWith("Lcom/llamalad7/mixinextras/sugar/ref/")) {
					return null;
				} else if (Annotations.value(a, "ordinal") != null) {
					ClassNode vanilla = passedOn ? vanillaClass(target.name) : null;
					MethodNode original = vanilla == null ? null : PreflightAsm.declared(vanilla, chosen.name, chosen.desc);
					int ordinal = original == null || !(Annotations.value(a, "ordinal") instanceof Integer nth) ? -1
							: vanillasOrdinalThere(original, target, overload, inserted, type.getDescriptor(), nth, ats, ctx);
					if (ordinal < 0) return null;
					changes.add(() -> Annotations.put(a, "ordinal", ordinal));
				} else if (Annotations.value(a, "index") != null) {
					return null;
				} else if (Annotations.value(a, "name") instanceof List<?> names && !names.isEmpty()) {
					if (overload.localVariables == null || overload.localVariables.stream().noneMatch(lv -> names.contains(lv.name))) return null;
				} else {
					List<Integer> positions = pointPositions(ats, overload, ctx);
					int ordinal = positions == null ? -1 : ordinalAt(overload, type, insertedSlot, positions);
					if (ordinal < 0) return null;
					changes.add(() -> {
						a.values = a.values == null ? new ArrayList<>() : a.values;
						a.values.add("ordinal");
						a.values.add(ordinal);
					});
				}
			}
		}
		return changes;
	}

	/**
	 * The ordinal an {@code @Local(ordinal = nth)} of type {@code desc} needs in {@code overload}, where the code of
	 * vanilla's {@code original} (VANILLA-1) moved, its parameters passed on with one inserted ({@code inserted},
	 * {@link #passedOnWith}), to take the local it takes in vanilla's code (OVERLOAD-3: FrozenLib's bone meal hook takes
	 * {@code @Local(ordinal = 0) BlockState} at the {@code getBlock} call in {@code BoneMealItem.growCrop}, whose code
	 * NeoForge 21.1 and Forge 52 moved into {@code applyBonemeal}, after their bone meal events). Only where no two locals
	 * made alike need telling apart, which an alignment of the two methods' code can get wrong however sure it is: the
	 * points pick as many instructions in each method, and the locals of the type each local variable table has in scope
	 * are the same at each of its method's; vanilla's parameters among them are the overload's, each in its parameter's
	 * place, the inserted one aside; and the local the ordinal takes is one of those parameters, or vanilla's one local of
	 * the type there that isn't a parameter, where the overload has one such too, whose scope starts after the instruction
	 * the alignment of the two methods' code ({@link PatchAlignment}) places, with certainty, where vanilla's store before
	 * its own scope is. The ordinal is that local's among all of the overload's of the type in scope (Mixin counts the
	 * parameters, and {@code this}, too). No stack map frame may drop one of those up to it ({@link #droppedByAFrame}), and
	 * where the running Mixin keeps locals once their scope has ended (PRE-26), it must keep them as {@link #keptAsInScope}
	 * says. -1 otherwise.
	 */
	private int vanillasOrdinalThere(MethodNode original, ClassNode target, MethodNode overload, int inserted, String desc, int nth, List<AnnotationNode> ats,
			Context ctx) {
		if (nth < 0 || (original.access & Opcodes.ACC_STATIC) != (overload.access & Opcodes.ACC_STATIC)) return -1;
		Type[] own = Type.getArgumentTypes(original.desc);
		Type[] all = Type.getArgumentTypes(overload.desc);
		if (inserted < 0 || all.length != own.length + 1) return -1;
		// Each of vanilla's parameter slots, and this, to the overload's.
		Map<Integer, Integer> parameterSlots = new HashMap<>();
		int base = (original.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		if (base == 1) parameterSlots.put(0, 0);
		int[] overloadSlots = new int[all.length];
		int slot = base;
		for (int i = 0; i < all.length; i++) {
			overloadSlots[i] = slot;
			slot += all[i].getSize();
		}
		slot = base;
		for (int i = 0; i < own.length; i++) {
			if (!own[i].equals(all[i < inserted ? i : i + 1])) return -1;
			parameterSlots.put(slot, overloadSlots[i < inserted ? i : i + 1]);
			slot += own[i].getSize();
		}
		Set<Integer> overloadParameterSlots = new HashSet<>(parameterSlots.values());
		overloadParameterSlots.add(overloadSlots[inserted]);
		List<Integer> before = pointPositions(ats, original, ctx);
		List<Integer> after = pointPositions(ats, overload, ctx);
		MethodNode framed = classes.withFrames(target.name, overload);
		List<Integer> framedAt = framed == null || framed.localVariables == null ? null : pointPositions(ats, framed, ctx);
		if (before == null || after == null || framedAt == null || before.size() != after.size() || framedAt.size() != after.size()) return -1;
		List<LocalVariableNode> vanillas = null;
		List<LocalVariableNode> patched = null;
		for (int k = 0; k < before.size(); k++) {
			List<LocalVariableNode> v = inScope(original, desc, before.get(k));
			List<LocalVariableNode> p = inScope(overload, desc, after.get(k));
			if (v == null || p == null || vanillas != null && !v.equals(vanillas) || patched != null && !p.equals(patched)) return -1;
			vanillas = v;
			patched = p;
		}
		if (vanillas.size() <= nth) return -1;
		// The parameters among them, in the overload's slots, and the other locals.
		Set<Integer> vanillasParameters = new TreeSet<>();
		List<LocalVariableNode> vanillasLocals = new ArrayList<>();
		for (LocalVariableNode lv : vanillas) {
			if (isParameterEntry(original, lv, parameterSlots.keySet())) {
				vanillasParameters.add(parameterSlots.get(lv.index));
			} else {
				vanillasLocals.add(lv);
			}
		}
		Set<Integer> theirParameters = new TreeSet<>();
		List<LocalVariableNode> theirLocals = new ArrayList<>();
		for (LocalVariableNode lv : patched) {
			if (!isParameterEntry(overload, lv, overloadParameterSlots)) {
				theirLocals.add(lv);
			} else if (lv.index != overloadSlots[inserted]) {
				theirParameters.add(lv.index);
			}
		}
		if (!vanillasParameters.equals(theirParameters)) return -1;
		LocalVariableNode taken = vanillas.get(nth);
		int chosen;
		if (isParameterEntry(original, taken, parameterSlots.keySet())) {
			chosen = parameterSlots.get(taken.index);
		} else {
			if (vanillasLocals.size() != 1 || theirLocals.size() != 1) return -1;
			int store = LocalRepairs.storeBefore(original, taken);
			PatchAlignment alignment = store < 0 ? null : PatchAlignment.of(original, overload);
			int place = alignment == null ? -1 : alignment.placeOf(store);
			if (place < 0 || LocalRepairs.storeBefore(overload, theirLocals.get(0)) != place) return -1;
			chosen = theirLocals.get(0).index;
		}
		int ordinal = 0;
		for (LocalVariableNode lv : patched) {
			if (lv.index < chosen) ordinal++;
		}
		for (int at : framedAt) {
			for (LocalVariableNode lv : patched) {
				if (lv.index <= chosen && droppedByAFrame(framed, lv.index, at)) return -1;
			}
		}
		return !keepsLocalsPastScope || keptAsInScope(target, framed, framedAt, desc, chosen) ? ordinal : -1;
	}

	/**
	 * Whether, at each of the instructions at {@code points} in {@code framed} (an overload with the frames its bytes
	 * have), the running Mixin, which keeps locals once their scope has ended (PRE-26, {@link MixinPreflight#keptLocalTypes}),
	 * keeps the local in {@code chosen} as one of type {@code desc}, and as such below it only those in scope: a slot it
	 * may look up again at a frame is told only where it is a parameter of another type, covered by its one entry.
	 */
	private static boolean keptAsInScope(ClassNode target, MethodNode framed, List<Integer> points, String desc, int chosen) {
		for (int at : points) {
			List<LocalVariableNode> inScope = inScope(framed, desc, at);
			String[] kept = MixinPreflight.keptLocalTypes(framed, target.name, at);
			if (inScope == null || chosen >= kept.length || !desc.equals(kept[chosen])) return false;
			Set<Integer> scoped = new TreeSet<>();
			for (LocalVariableNode lv : inScope) scoped.add(lv.index);
			for (int s = 0; s < chosen; s++) {
				boolean ofType = MixinPreflight.UNTOLD.equals(kept[s]) ? !isParameterOfAnotherType(framed, s, desc) : desc.equals(kept[s]);
				if (ofType != scoped.contains(s)) return false;
			}
		}
		return true;
	}

	/**
	 * Whether a stack map frame of {@code method} (with the frames its bytes have) before the instruction at
	 * {@code point} holds a null or an uninitialised {@code this} in {@code slot}, or nothing, with no load or store of
	 * the slot between it and the point: Mixin's {@code Locals.getLocalsAt} drops a slot's local at a frame where it holds
	 * a null or an uninitialised {@code this}, until the slot is loaded or stored again.
	 */
	static boolean droppedByAFrame(MethodNode method, int slot, int point) {
		List<Object> locals = new ArrayList<>();
		if ((method.access & Opcodes.ACC_STATIC) == 0) locals.add(method.name.equals("<init>") ? Opcodes.UNINITIALIZED_THIS : "java/lang/Object");
		for (Type arg : Type.getArgumentTypes(method.desc)) locals.add(arg.getSize() == 2 ? Opcodes.LONG : Opcodes.INTEGER);
		boolean dropped = false;
		for (int i = 0; i < point && i < method.instructions.size(); i++) {
			AbstractInsnNode insn = method.instructions.get(i);
			if (insn instanceof VarInsnNode var && var.var == slot || insn instanceof IincInsnNode inc && inc.var == slot) {
				dropped = false;
			} else if (insn instanceof FrameNode frame) {
				if (frame.type == Opcodes.F_NEW || frame.type == Opcodes.F_FULL) {
					locals = new ArrayList<>(frame.local);
				} else if (frame.type == Opcodes.F_APPEND) {
					locals.addAll(frame.local);
				} else if (frame.type == Opcodes.F_CHOP) {
					locals = new ArrayList<>(locals.subList(0, Math.max(0, locals.size() - frame.local.size())));
				}
				Object held = null;
				for (int k = 0, s = 0; k < locals.size() && s <= slot; k++) {
					if (s == slot) held = locals.get(k);
					s += Opcodes.LONG.equals(locals.get(k)) || Opcodes.DOUBLE.equals(locals.get(k)) ? 2 : 1;
				}
				if (held == null || Opcodes.NULL.equals(held) || Opcodes.UNINITIALIZED_THIS.equals(held)) {
					dropped = true;
				} else if (!Opcodes.TOP.equals(held)) {
					dropped = false;
				}
			}
		}
		return dropped;
	}

	/** Whether {@code lv} is {@code this} or a parameter of {@code method}: in one of its {@code slots}, its scope starting with the method. */
	private static boolean isParameterEntry(MethodNode method, LocalVariableNode lv, Set<Integer> slots) {
		return slots.contains(lv.index) && LocalRepairs.storeBefore(method, lv) < 0;
	}

	/** Whether the slot is {@code this} or a parameter of {@code method}, of a type other than {@code desc}, with one entry in its local variable table, covering the method. */
	private static boolean isParameterOfAnotherType(MethodNode method, int slot, String desc) {
		if (slot >= firstLocalSlot(method)) return false;
		LocalVariableNode only = null;
		for (LocalVariableNode lv : method.localVariables) {
			if (lv.index != slot) continue;
			if (only != null) return false;
			only = lv;
		}
		return only != null && !only.desc.equals(desc) && LocalRepairs.storeBefore(method, only) < 0
				&& method.instructions.indexOf(only.end) >= lastRealInstruction(method);
	}

	/** The index of {@code method}'s last instruction that isn't a label, line number or frame. */
	private static int lastRealInstruction(MethodNode method) {
		for (int i = method.instructions.size() - 1; i >= 0; i--) {
			if (method.instructions.get(i).getOpcode() >= 0) return i;
		}
		return -1;
	}

	/** The locals of type {@code desc} {@code method}'s local variable table has in scope at the instruction at {@code index}, by slot; null without a table, or where two share a slot. */
	private static List<LocalVariableNode> inScope(MethodNode method, String desc, int index) {
		if (method.localVariables == null || method.localVariables.isEmpty()) return null;
		java.util.TreeMap<Integer, LocalVariableNode> bySlot = new java.util.TreeMap<>();
		for (LocalVariableNode lv : method.localVariables) {
			if (!lv.desc.equals(desc) || !PreflightAsm.inScope(method, lv, index)) continue;
			if (bySlot.put(lv.index, lv) != null) return null;
		}
		return new ArrayList<>(bySlot.values());
	}

	/**
	 * The instructions of {@code method}, by index, at which an injector's points inject: each return, for points at the
	 * end; for one point naming a call, field access or construction (not shifted after it), each instruction it
	 * matches, or its ordinal-th. Null for any other point, or when it matches none.
	 */
	private static List<Integer> pointPositions(List<AnnotationNode> ats, MethodNode method, Context ctx) {
		if (ConstructorRepairs.atEndOnly(ats)) {
			List<Integer> returns = PreflightAsm.returns(method);
			return returns.isEmpty() ? null : returns;
		}
		if (ats.size() != 1) return null;
		AnnotationNode at = ats.get(0);
		String point = InjectionPoints.pointOf(at);
		if (!List.of("INVOKE", "FIELD", "NEW").contains(point) || !(Annotations.value(at, "target") instanceof String raw)
				|| Annotations.value(at, "shift") != null || Annotations.value(at, "by") != null) return null;
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy()) return null;
		List<Integer> positions = PreflightAsm.matching(method, point, ref, InjectionPoints.opcodeOf(at));
		int ordinal = InjectionPoints.ordinalOf(at);
		if (ordinal >= 0) return ordinal < positions.size() ? List.of(positions.get(ordinal)) : null;
		return positions.isEmpty() ? null : positions;
	}

	/**
	 * The ordinal, among the locals of {@code type} in scope (parameters first, by slot), of the one besides the parameter
	 * at {@code insertedSlot} that is in scope at each of {@code positions} in {@code method}; -1 when there is no such
	 * single local (or no local variable table).
	 */
	private static int ordinalAt(MethodNode method, Type type, int insertedSlot, List<Integer> positions) {
		if (method.localVariables == null || method.localVariables.isEmpty()) return -1;
		int found = -1;
		for (int i : positions) {
			TreeSet<Integer> inScope = new TreeSet<>();
			for (LocalVariableNode lv : method.localVariables) {
				if (lv.desc.equals(type.getDescriptor()) && PreflightAsm.inScope(method, lv, i)) {
					inScope.add(lv.index);
				}
			}
			TreeSet<Integer> others = new TreeSet<>(inScope);
			others.remove(insertedSlot);
			if (others.size() != 1) return -1;
			int ordinal = inScope.headSet(others.first()).size();
			if (found >= 0 && found != ordinal) return -1;
			found = ordinal;
		}
		return found;
	}
}
