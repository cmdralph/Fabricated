package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.mixin.InjectionPoints.Verdict;
import io.github.cmdralph.fabricated.core.mixin.InjectionPoints.Range;
import io.github.cmdralph.fabricated.core.mixin.MixinPreflight.Context;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Injector repairs for lambdas the game builds differently: lambda bodies NeoForge's build numbers otherwise, calls
 * inside lambdas, and the values a lambda captures in another order or with one added.
 */
final class LambdaRepairs extends PreflightPart {
	LambdaRepairs(PreflightClasses classes) {
		super(classes);
	}

	/**
	 * Points the selectors of an injector that name a missing lambda ({@code lambda$enclosing$N}) at the only lambda of
	 * the same enclosing method and descriptor that every target has under one other name, and returns the selectors'
	 * original names. A selector without a descriptor is matched by the parameters an {@code @Inject} handler takes,
	 * which are the lambda's (Ledger's portal hook on 1.21.11, whose lambdas NeoForge's recompiled build numbers
	 * otherwise; LAMBDA-4); one taking none isn't judged.
	 */
	static List<String> lambdaRepairs(MethodNode handler, AnnotationNode injector, List<ClassNode> targets, Context ctx) {
		if (!(Annotations.value(injector, "method") instanceof List<?> selectors)) return List.of();
		List<String> repaired = new ArrayList<>();
		next:
		for (int i = 0; i < selectors.size(); i++) {
			if (!(selectors.get(i) instanceof String raw)) continue;
			MemberRef ref = MemberRef.parse(ctx.resolve(raw));
			Matcher lambda = ref.fuzzy() || ref.name() == null ? null : MixinNames.LAMBDA.matcher(ref.name());
			if (lambda == null || !lambda.matches()) continue;
			List<Type> params = ref.desc() == null ? lambdaParameters(handler, injector) : null;
			if (ref.desc() == null && params == null) continue;
			String prefix = "lambda$" + lambda.group(1) + "$";
			MethodNode renamed = null;
			for (ClassNode target : targets) {
				if (ref.desc() == null && target.methods.stream().anyMatch(m -> m.name.equals(ref.name()))) continue next;
				MethodNode only = null;
				for (MethodNode m : target.methods) {
					if (ref.desc() != null ? !m.desc.equals(ref.desc()) : !List.of(Type.getArgumentTypes(m.desc)).equals(params)
							|| Type.getReturnType(m.desc).equals(Type.VOID_TYPE) == returnsValue(handler)) continue;
					if (m.name.equals(ref.name())) continue next; // present: nothing to repair
					if (!m.name.startsWith(prefix) || !MixinNames.LAMBDA.matcher(m.name).matches()) continue;
					if (only != null) {
						only = null;
						break; // ambiguous
					}
					only = m;
				}
				if (only == null || (renamed != null && !(renamed.name + renamed.desc).equals(only.name + only.desc))) {
					renamed = null;
					break;
				}
				renamed = only;
			}
			if (renamed == null) continue;
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) selectors;
			values.set(i, renamed.name + renamed.desc);
			repaired.add(ref.name() + (ref.desc() != null ? ref.desc() : ""));
		}
		return repaired;
	}

	/**
	 * Points the selectors of an injector that name a lambda ({@code lambda$enclosing$N}) by vanilla's numbering at the
	 * lambda this game build creates in its place, when vanilla's code is at hand (VANILLA-1), and returns the selectors'
	 * original names. NeoForge's patches add lambdas, which numbers the class's later ones otherwise: its {@code Blocks}
	 * patch makes the powered rail's constructor reference a lambda, so Wilder Wild's hooks into the ice blocks' spawn
	 * predicates named lambdas of another shape on every version, and a hook into one of the same shape would have
	 * applied to the wrong lambda without a word (LAMBDA-5). Forge 47 names vanilla's lambdas by their SRG names, which
	 * its patched classes, compiled from Forge's sources, don't keep: theirs carry javac's names, so a hook naming
	 * vanilla's ({@code m_289088_}) found nothing, or another lambda, which Forge's build named as vanilla's where javac
	 * numbered it as Mojang's names number vanilla's (LAMBDA-6). The lambdas the creating method makes are aligned with
	 * vanilla's by their shape and code ({@link PatchAlignment#places}); a lambda that another lambda creates isn't
	 * followed, nor one whose place the alignment can't tell. A lambda of vanilla's under its SRG name, which no lambda
	 * of this build carries, is also found where Forge changed its code or what it captures: by its place where the
	 * creating method makes lambdas of the same interfaces in the same order in vanilla's class and in this build's, or
	 * as the one lambda of its interface and signature there; and in a lambda found so in its turn. A lambda named as
	 * javac names it that Forge changed is found by its place in the same way where this build's keeps its name, which a
	 * hook naming it with vanilla's descriptor then names with this build's (LAMBDA-8).
	 */
	List<String> vanillaLambdaRepairs(AnnotationNode injector, List<ClassNode> targets, Context ctx) {
		if (!(Annotations.value(injector, "method") instanceof List<?> selectors)) return List.of();
		List<String> repaired = new ArrayList<>();
		next:
		for (int i = 0; i < selectors.size(); i++) {
			if (!(selectors.get(i) instanceof String raw)) continue;
			MemberRef ref = MemberRef.parse(ctx.resolve(raw));
			if (ref.fuzzy() || ref.name() == null || ref.name().startsWith("<")) continue;
			// A name of another form is followed where this build lacks it or gives it a lambda of its own: a lambda of
			// vanilla's under its SRG name, which Forge 47's build gives the lambda its javac numbering names as vanilla's.
			if (!MixinNames.LAMBDA.matcher(ref.name()).matches() && targets.stream().anyMatch(t -> namesOtherThanLambda(t, ref))) continue;
			MethodNode placed = null;
			for (ClassNode target : targets) {
				MethodNode here = lambdaInVanillasPlace(target, ref);
				if (here == null || placed != null && !(placed.name + placed.desc).equals(here.name + here.desc)) continue next;
				placed = here;
			}
			if (placed == null || placed.name.equals(ref.name()) && (ref.desc() == null || placed.desc.equals(ref.desc()))) continue;
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) selectors;
			values.set(i, placed.name + placed.desc);
			repaired.add(ref.name() + (ref.desc() != null ? ref.desc() : ""));
		}
		return repaired;
	}

	/**
	 * The lambda of {@code target} that this game build creates where vanilla's version of the class creates the one
	 * {@code ref} names, or null when that can't be told.
	 */
	private MethodNode lambdaInVanillasPlace(ClassNode target, MemberRef ref) {
		ClassNode original = vanillaClass(target.name);
		MethodNode lambda = original == null ? null : vanillasLambda(original, ref);
		if (lambda == null) return null;
		return lambdaPlace(original, target, lambda, !MixinNames.LAMBDA.matcher(ref.name()).matches(), 0);
	}

	/** The one method of {@code original} that {@code ref} names, where it is a lambda's body; null otherwise. */
	private static MethodNode vanillasLambda(ClassNode original, MemberRef ref) {
		MethodNode lambda = null;
		for (MethodNode m : original.methods) {
			if (!m.name.equals(ref.name()) || ref.desc() != null && !m.desc.equals(ref.desc())) continue;
			if (lambda != null) return null;
			lambda = m;
		}
		return lambda != null && isLambdaBody(lambda) ? lambda : null;
	}

	/**
	 * The lambda of {@code target} in the place of vanilla's {@code lambda} in {@code original}, or null when that can't
	 * be told. Only a lambda {@code renamed} (vanilla's under its SRG name, LAMBDA-6) is found by its interface alone or
	 * in a lambda that another lambda creates, a few levels deep; another that the patch changed only where it keeps
	 * vanilla's name in vanilla's place (LAMBDA-8).
	 */
	private MethodNode lambdaPlace(ClassNode original, ClassNode target, MethodNode lambda, boolean renamed, int depth) {
		MethodNode creator = creatorOf(original, lambda);
		if (creator == null) return null;
		MethodNode patched = null;
		if (!isLambdaBody(creator)) {
			patched = patchedCreator(original, target, creator);
		} else if (renamed && depth < 3) {
			patched = lambdaPlace(original, target, creator, true, depth + 1);
		}
		if (patched == null) return null;
		List<CreatedLambda> vanillas = createdLambdas(original, creator);
		List<CreatedLambda> games = createdLambdas(target, patched);
		int index = 0;
		while (index < vanillas.size() && vanillas.get(index).body() != lambda) index++;
		int[] places = PatchAlignment.places(vanillas.stream().map(CreatedLambda::shape).toArray(String[]::new),
				games.stream().map(CreatedLambda::shape).toArray(String[]::new));
		if (index == vanillas.size()) return null;
		if (places != null && places[index] >= 0) return games.get(places[index]).body();
		boolean sameFaces = vanillas.stream().map(CreatedLambda::face).toList().equals(games.stream().map(CreatedLambda::face).toList());
		if (!renamed) {
			// One the patch changed, where the creating method makes lambdas of the same interfaces in the same order and this
			// build's in vanilla's place keeps vanilla's name: the same lambda, which takes more or other values (Forge 61's
			// SimpleJsonResourceReloadListener.scanDirectory lambda, which also takes the codec, for Fabric API's resource
			// conditions, whose hook names vanilla's lambda with its descriptor; LAMBDA-8).
			MethodNode same = sameFaces && places != null && places[index] == -1 ? games.get(index).body() : null;
			return same != null && same.name.equals(lambda.name) ? same : null;
		}
		if (sameFaces) return games.get(index).body();
		CreatedLambda only = onlyOfInterface(games, vanillas.get(index).face());
		return onlyOfInterface(vanillas, vanillas.get(index).face()) != null && only != null ? only.body() : null;
	}

	/** The one method of {@code owner} that creates {@code lambda}, or null when none or several do. */
	private static MethodNode creatorOf(ClassNode owner, MethodNode lambda) {
		MethodNode creator = null;
		for (MethodNode m : owner.methods) {
			if (!createsLambda(m, lambda)) continue;
			if (creator != null) return null;
			creator = m;
		}
		return creator;
	}

	/** The method of {@code target} that is vanilla's {@code creator} of {@code original}, or null. */
	private static MethodNode patchedCreator(ClassNode original, ClassNode target, MethodNode creator) {
		MethodNode patched = null;
		for (MethodNode m : target.methods) {
			if (m.name.equals(creator.name) && m.desc.equals(creator.desc)) patched = m;
		}
		// The creating method the patch gave other parameters, and its lambda with them: the one method of its name in
		// both classes (NeoForge 26.2's LevelRenderer.addMainPass, which also takes the model view matrix; LAMBDA-9),
		// or the one the method with vanilla's descriptor only calls, creating no lambda itself (as NeoForge keeps one).
		if (patched == null && onlyNamed(original, creator.name) == creator) patched = onlyNamed(target, creator.name);
		if (patched != null && createdLambdas(target, patched).isEmpty()) {
			MethodNode overload = OverloadRepairs.calledOverload(patched, target);
			if (overload != null && !createdLambdas(target, overload).isEmpty()) patched = overload;
		}
		return patched;
	}

	/**
	 * The lambda of {@code target} that vanilla's {@code lambda} became, where the patch changed its code, so that no
	 * alignment places it, and gave the lambda another number (LAMBDA-15): of the lambdas the same creating method makes
	 * that the alignment leaves without a partner, on each side the one of its interface method and parameters, where
	 * there is only one on each, and this build's makes all of vanilla's calls, in vanilla's order. Null otherwise, and
	 * where vanilla's may have become something else than the one found: this build's creating method makes, for the same
	 * interface method, a method reference vanilla's doesn't, or a lambda of parameters none of vanilla's unpaired ones
	 * has (vanilla's, capturing one value more).
	 */
	private static MethodNode changedLambda(ClassNode original, ClassNode target, MethodNode lambda) {
		MethodNode creator = creatorOf(original, lambda);
		MethodNode patched = creator == null || isLambdaBody(creator) ? null : patchedCreator(original, target, creator);
		if (patched == null) return null;
		List<CreatedLambda> vanillas = createdLambdas(original, creator);
		List<CreatedLambda> games = createdLambdas(target, patched);
		int[] places = PatchAlignment.places(vanillas.stream().map(CreatedLambda::shape).toArray(String[]::new),
				games.stream().map(CreatedLambda::shape).toArray(String[]::new));
		if (places == null) return null;
		Set<Integer> aligned = new HashSet<>();
		CreatedLambda wanted = null;
		for (int i = 0; i < places.length; i++) {
			if (places[i] >= 0) aligned.add(places[i]);
			else if (vanillas.get(i).body() == lambda) wanted = vanillas.get(i);
		}
		if (wanted == null) return null;
		for (int i = 0; i < places.length; i++) {
			if (places[i] < 0 && vanillas.get(i).body() != lambda && alike(vanillas.get(i), wanted)) return null;
		}
		String implemented = implemented(wanted);
		Set<String> parameters = new HashSet<>();
		for (int i = 0; i < places.length; i++) {
			if (places[i] < 0) parameters.add(vanillas.get(i).body().desc);
		}
		MethodNode only = null;
		for (int j = 0; j < games.size(); j++) {
			if (aligned.contains(j) || !implemented(games.get(j)).equals(implemented)) continue;
			if (!parameters.contains(games.get(j).body().desc)) return null;
			if (!alike(games.get(j), wanted)) continue;
			if (only != null) return null;
			only = games.get(j).body();
		}
		if (only == null || !references(original, creator, implemented).containsAll(references(target, patched, implemented))) return null;
		return keepsCalls(lambda, only) ? only : null;
	}

	/** The interface method a lambda implements, with the signature it takes there. */
	private static String implemented(CreatedLambda lambda) {
		return lambda.face().replaceFirst("^static ", "");
	}

	/** The method references {@code method} of {@code owner} makes for the interface method {@code implemented}. */
	private static Set<String> references(ClassNode owner, MethodNode method, String implemented) {
		Set<String> references = new HashSet<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof InvokeDynamicInsnNode indy) || indy.bsmArgs.length < 3 || !(indy.bsmArgs[1] instanceof Handle h)
					|| !implemented.equals(Type.getReturnType(indy.desc) + "." + indy.name + indy.bsmArgs[2])) continue;
			boolean lambda = h.getOwner().equals(owner.name)
					&& owner.methods.stream().anyMatch(m -> m.name.equals(h.getName()) && m.desc.equals(h.getDesc()) && isLambdaBody(m));
			if (!lambda) references.add(h.getTag() + " " + h.getOwner() + "." + h.getName() + h.getDesc());
		}
		return references;
	}

	/**
	 * Whether the values {@code vanilla} and {@code here} capture reach them in one order: no two are of one type, or both
	 * creating methods load them from the same parameters of theirs. javac orders captured values by their first use in
	 * the lambda, which a patch may change without changing the lambda's descriptor.
	 */
	private static boolean capturesInPlace(ClassNode original, ClassNode target, MethodNode vanilla, MethodNode here) {
		MethodNode creator = creatorOf(original, vanilla);
		MethodNode patched = patchedCreator(original, target, creator);
		InvokeDynamicInsnNode made = creationOf(creator, vanilla);
		Type[] captured = Type.getArgumentTypes(made.desc);
		if (new HashSet<>(List.of(captured)).size() == captured.length) return true;
		List<Integer> loaded = parametersLoaded(creator, made);
		return loaded != null && creator.desc.equals(patched.desc) && loaded.equals(parametersLoaded(patched, creationOf(patched, here)));
	}

	/** The {@code invokedynamic} of {@code method} that creates {@code lambda}. */
	private static InvokeDynamicInsnNode creationOf(MethodNode method, MethodNode lambda) {
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof InvokeDynamicInsnNode indy)) continue;
			for (Object arg : indy.bsmArgs) {
				if (arg instanceof Handle h && h.getName().equals(lambda.name) && h.getDesc().equals(lambda.desc)) return indy;
			}
		}
		return null;
	}

	/** The local slots of the parameters {@code method} loads for {@code made}'s captured values, or null where others reach it. */
	private static List<Integer> parametersLoaded(MethodNode method, InvokeDynamicInsnNode made) {
		int parameters = (Type.getArgumentsAndReturnSizes(method.desc) >> 2) - ((method.access & Opcodes.ACC_STATIC) != 0 ? 1 : 0);
		List<Integer> slots = new ArrayList<>();
		AbstractInsnNode insn = made;
		for (int i = Type.getArgumentTypes(made.desc).length; i > 0; i--) {
			insn = insn.getPrevious();
			if (!(insn instanceof VarInsnNode load) || load.var >= parameters) return null;
			slots.add(load.var);
		}
		return slots;
	}

	/** Whether two lambdas implement the same interface method and take the same parameters, a receiver aside. */
	private static boolean alike(CreatedLambda one, CreatedLambda other) {
		return one.body().desc.equals(other.body().desc) && one.face().replaceFirst("^static ", "").equals(other.face().replaceFirst("^static ", ""));
	}

	/** Whether {@code here} makes every call {@code vanilla} makes, in vanilla's order (with others among them or not). */
	private static boolean keepsCalls(MethodNode vanilla, MethodNode here) {
		List<String> wanted = calls(vanilla);
		int next = 0;
		for (String call : calls(here)) {
			if (next < wanted.size() && wanted.get(next).equals(call)) next++;
		}
		return next == wanted.size();
	}

	private static List<String> calls(MethodNode method) {
		List<String> calls = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
		}
		return calls;
	}

	/** The one method of {@code owner} named {@code name}, or null when it has none or several. */
	private static MethodNode onlyNamed(ClassNode owner, String name) {
		MethodNode only = null;
		for (MethodNode m : owner.methods) {
			if (!m.name.equals(name)) continue;
			if (only != null) return null;
			only = m;
		}
		return only;
	}

	/** The one lambda of {@code lambdas} with {@code face}, or null when there are none or several. */
	private static CreatedLambda onlyOfInterface(List<CreatedLambda> lambdas, String face) {
		CreatedLambda only = null;
		for (CreatedLambda lambda : lambdas) {
			if (!lambda.face().equals(face)) continue;
			if (only != null) return null;
			only = lambda;
		}
		return only;
	}

	/**
	 * A lambda a method creates: its body, its face (whether it is static, the interface, its method and the signature
	 * it takes there, which values the lambda captures leave alone) and its shape as alignment compares it (the creating
	 * instruction's type, its descriptor and code).
	 */
	private record CreatedLambda(MethodNode body, String face, String shape) {
	}

	/** The lambdas of {@code owner} that {@code method} creates, in the order it creates them. */
	private static List<CreatedLambda> createdLambdas(ClassNode owner, MethodNode method) {
		List<CreatedLambda> created = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof InvokeDynamicInsnNode indy)) continue;
			for (Object arg : indy.bsmArgs) {
				if (!(arg instanceof Handle h) || !h.getOwner().equals(owner.name)) continue;
				for (MethodNode m : owner.methods) {
					if (m.name.equals(h.getName()) && m.desc.equals(h.getDesc()) && isLambdaBody(m)) {
						Object instantiated = indy.bsmArgs.length > 2 ? indy.bsmArgs[2] : m.desc;
						String kind = (m.access & Opcodes.ACC_STATIC) != 0 ? "static " : "";
						created.add(new CreatedLambda(m, kind + Type.getReturnType(indy.desc) + "." + indy.name + instantiated,
								indy.name + indy.desc + " " + m.desc + "\n" + PatchAlignment.code(m)));
					}
				}
			}
		}
		return created;
	}

	/**
	 * Whether a method an {@code invokedynamic} names is a lambda's body: named as javac names one, or synthetic, as a
	 * lambda renamed by obfuscation and SRG's names is ({@code m_289088_} on Forge 47; LAMBDA-6). A method reference
	 * names a method of the class's own, which isn't synthetic.
	 */
	private static boolean isLambdaBody(MethodNode method) {
		return MixinNames.LAMBDA.matcher(method.name).matches() || (method.access & Opcodes.ACC_SYNTHETIC) != 0;
	}

	/** Whether {@code owner} has a method {@code ref} names (by its descriptor too, where it has one) that isn't a lambda's body. */
	private static boolean namesOtherThanLambda(ClassNode owner, MemberRef ref) {
		for (MethodNode m : owner.methods) {
			if (m.name.equals(ref.name()) && (ref.desc() == null || m.desc.equals(ref.desc())) && !isLambdaBody(m)) return true;
		}
		return false;
	}

	/** Whether an {@code @Inject} handler takes a returnable callback info: its target returns a value. */
	private static boolean returnsValue(MethodNode handler) {
		List<Type> args = PreflightAsm.handlerArgs(handler);
		return args != null && !args.isEmpty() && args.get(args.size() - 1).getDescriptor().equals(MixinNames.CALLBACK_INFO_RETURNABLE);
	}

	/** The parameters an {@code @Inject} handler takes before its callback info (and any sugar), or null when it takes none. */
	private static List<Type> lambdaParameters(MethodNode handler, AnnotationNode injector) {
		List<Type> args = injector.desc.equals(MixinNames.INJECT) ? PreflightAsm.handlerArgs(handler) : null;
		if (args == null || args.size() < 2 || !PreflightAsm.isCallbackInfo(args.get(args.size() - 1))) return null;
		return args.subList(0, args.size() - 1);
	}

	/**
	 * Gives an {@code @Inject} into a lambda a bridge taking the lambda's parameters as this game build has them, when
	 * NeoForge's build captures the same values in another order, or more of them: javac orders a lambda's captured values
	 * by their first use in it, which NeoForge's patches change (Wover's hook into {@code WorldLoader}'s registry load,
	 * FrozenLib's into {@code RegistryDataLoader}'s; LAMBDA-3). The bridge passes each of the handler's parameters the
	 * lambda's of its type: in order, when the handler's types occur in the lambda's that way only once; otherwise by
	 * type, where a type the lambda has more than once is only passed to a parameter the handler never uses; otherwise by
	 * how vanilla's lambda and this build's use them ({@link #byUse}); failing those, in order, a parameter of this build's
	 * passed for one of the handler's that is a supertype of it, where the handler takes exactly what vanilla's method
	 * takes ({@link #vanillaParameters}), as Fabric's Mixin requires of it (the screen Forge's and NeoForge 21.1's
	 * {@code KeyboardHandler.charTyped} lambdas pass where vanilla's pass a {@code GuiEventListener}: JEI's and owo-lib's
	 * char typed hooks; LAMBDA-11). A method NeoForge gave more parameters gets the
	 * same bridge, in order only (Ledger's hooks into {@code FireBlock.checkBurnOut}, which takes a face too; SIG-1), as
	 * does one a selector names by vanilla's full descriptor ({@link #widenedMethods}, SIG-3). Where
	 * the running Mixin refuses a static handler on a method that takes {@code this}, and this build's lambda takes it
	 * where vanilla's doesn't, the bridge takes {@code this} (Forge 47's {@code MouseHandler}, whose patch reads the
	 * client in its screen lambdas; LAMBDA-7); one whose values need no placing gets {@link #staticHandlerRepairs}' bridge
	 * instead. Where it takes a static handler there, a lambda whose values the build also
	 * reorders gets the same bridge, which then passes the handler the values only (Forge 66's
	 * {@code SimpleJsonResourceReloadListener.prepare} lambda, which reads the listener's codec, for Fabric API's resource
	 * conditions; LAMBDA-8). A {@code @ModifyArgs} handler, which takes Mixin's {@code Args} and then all of its target's
	 * parameters or none, gets the same bridge, taking the {@code Args} first, where it is static exactly where the
	 * method is: Ledger's anvil hook into {@code AnvilMenu.onTake}'s lambda, which NeoForge's build gives the break chance
	 * too (CORPUS-58). Returns a description of the bridged method.
	 *
	 * @param declared the injector's selectors as the mod declares them
	 */
	List<String> capturedValueRepairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx,
			List<MethodNode> bridges, List<?> declared) {
		boolean modifyArgs = injector.desc.equals(MixinNames.MODIFY_ARGS);
		if (!injector.desc.equals(MixinNames.INJECT) && !modifyArgs || Annotations.value(injector, "locals") != null || (mixin.access & Opcodes.ACC_INTERFACE) != 0
				|| !(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.isEmpty()
				|| annotatedParameters(handler.visibleParameterAnnotations) || annotatedParameters(handler.invisibleParameterAnnotations)) return List.of();
		// Several selectors may name the one method (a lambda by javac's name and vanilla's): Mixin injects into it once.
		List<MethodNode> methods = PreflightAsm.selectedMethods(injector, target, ctx).stream().distinct().toList();
		if (methods.isEmpty()) methods = widenedMethods(injector, target, ctx);
		if (methods.size() != 1 || methods.get(0).name.startsWith("<")) return List.of();
		MethodNode lambda = methods.get(0);
		boolean isLambda = MixinNames.LAMBDA.matcher(lambda.name).matches();
		boolean handlerStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
		boolean lambdaStatic = (lambda.access & Opcodes.ACC_STATIC) != 0;
		Type[] own = Type.getArgumentTypes(handler.desc);
		// The values the handler takes: after the Args of a @ModifyArgs, before the callback info of an @Inject.
		int first = modifyArgs ? 1 : 0;
		int end = modifyArgs ? own.length : own.length - 1;
		if (own.length < 2 || (modifyArgs ? !own[0].getDescriptor().equals(MixinNames.ARGS) || handlerStatic != lambdaStatic
				: !PreflightAsm.isCallbackInfo(own[own.length - 1]))) return List.of();
		// No handler that takes this takes a static method. A static one on a method that takes this, where the values need
		// placing, gets a bridge that takes this, whether the running Mixin refuses it (LAMBDA-7) or not (LAMBDA-8).
		if (!handlerStatic && lambdaStatic) return List.of();
		List<Type> wanted = List.of(own).subList(first, end);
		List<Type> captured = List.of(Type.getArgumentTypes(lambda.desc));
		// A patch captures a value or two more; a lambda taking many more is more likely another one under that name.
		if (wanted.equals(captured) || captured.size() > wanted.size() + 2) return List.of();
		int[] from = inOrder(wanted, captured, Type::equals);
		if (from == null && isLambda) from = byType(handler, first, wanted, captured);
		if (from == null && isLambda) from = byUse(vanillaLambdaTaking(target.name, wanted, lambda), lambda, wanted, captured);
		boolean upcast = from == null;
		if (upcast && wanted.equals(vanillaParameters(declared, target, ctx))) {
			from = inOrder(wanted, captured, (type, value) -> type.equals(value)
					|| type.getSort() == Type.OBJECT && value.getSort() == Type.OBJECT && isSubtype(value.getInternalName(), type.getInternalName()));
		}
		if (from == null) return List.of();

		// The bridge takes what the method takes, with the handler's Args before it or its callback info after it.
		List<Type> params = new ArrayList<>(captured);
		if (modifyArgs) params.add(0, own[0]);
		else params.add(own[own.length - 1]);
		MethodNode bridge = HandlerBridges.bridgeMethod(lambdaStatic, HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated"), params,
				Type.getReturnType(handler.desc));
		int stack = 0;
		if (!handlerStatic) {
			bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
			stack++;
		}
		if (modifyArgs) {
			bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, HandlerBridges.slotOf(lambdaStatic, params, 0)));
			stack++;
		}
		for (int index : from) {
			int at = index + first;
			bridge.instructions.add(new VarInsnNode(params.get(at).getOpcode(Opcodes.ILOAD), HandlerBridges.slotOf(lambdaStatic, params, at)));
			stack += params.get(at).getSize();
		}
		if (!modifyArgs) {
			bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, HandlerBridges.slotOf(lambdaStatic, params, params.size() - 1)));
			stack++;
		}
		HandlerBridges.callHandler(bridge, mixin.name, handler, stack);
		@SuppressWarnings("unchecked")
		List<Object> values = (List<Object>) selectors;
		values.clear();
		values.add(lambda.name + lambda.desc);
		HandlerBridges.moveInjector(handler, injector, bridge);
		bridges.add(bridge);
		if (upcast && wanted.size() == captured.size()) {
			List<String> narrowed = new ArrayList<>();
			for (int i = 0; i < from.length; i++) {
				if (!wanted.get(i).equals(captured.get(from[i]))) narrowed.add(captured.get(from[i]).getClassName() + " for " + wanted.get(i).getClassName());
			}
			return List.of(lambda.name + lambda.desc + ", which this game build declares taking a subtype of what the handler takes ("
					+ String.join(", ", narrowed) + "); a bridge passes the handler the values it takes");
		}
		return List.of(lambda.name + lambda.desc + (isLambda ? ", whose captured values this game build passes in another order or with more"
				: ", which this game build declares with more parameters") + (handlerStatic && !lambdaStatic ? ", taking this" : "")
				+ "; a bridge passes the handler the ones it takes");
	}

	/**
	 * Gives a static {@code @Inject} handler a bridge taking {@code this} ({@link HandlerBridges#instanceBridge}), where the
	 * running Mixin refuses a static handler on a method that takes {@code this}, as SpongePowered's 0.8.5 (Forge 47's)
	 * does, and every method the injector selects takes it. Fabric's Mixin, and SpongePowered's from 0.8.6, take such a
	 * handler and call it without {@code this}; a static handler can't use it, and none declares it (Mixin passes it to
	 * none). Forge 47's {@code MouseHandler} patch made the screen click and release lambdas take {@code this}, where
	 * vanilla's are static (LAMBDA-7), and Architectury's hooks name them twice, by javac's name and vanilla's
	 * (LAMBDA-12). Returns the methods described, or nothing.
	 */
	List<String> staticHandlerRepairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, List<ClassNode> targets, Context ctx,
			List<MethodNode> bridges) {
		if (!exactStaticInjects || !injector.desc.equals(MixinNames.INJECT) || (handler.access & Opcodes.ACC_STATIC) == 0
				|| (mixin.access & Opcodes.ACC_INTERFACE) != 0 || !(Annotations.value(injector, "method") instanceof List<?> selectors)) return List.of();
		for (Object selector : selectors) {
			// A method the mixin adds may be static: not judged.
			if (!(selector instanceof String raw) || PreflightAsm.addsMethod(mixin, MemberRef.parse(ctx.resolve(raw)))) return List.of();
		}
		List<String> methods = new ArrayList<>();
		for (ClassNode target : targets) {
			for (MethodNode m : PreflightAsm.selectedMethods(injector, target, ctx)) {
				if ((m.access & Opcodes.ACC_STATIC) != 0) return List.of();
				methods.add(m.name + m.desc);
			}
		}
		if (methods.isEmpty()) return List.of();
		bridges.add(HandlerBridges.instanceBridge(mixin.name, handler, injector, HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated")));
		return List.of(String.join(", ", methods) + ", which this game build declares taking this, where " + loader
				+ "'s Mixin refuses a static handler; a bridge taking this calls the handler");
	}

	/**
	 * The parameters of vanilla's method an injector's selectors name, as the mod declares them: by the descriptor one
	 * gives, as the refmap resolves it (a mod compiled against vanilla names vanilla's), or else as vanilla's only method
	 * of that name in {@code target} declares them. Of several selectors (Essential's and Architectury's name a lambda by
	 * javac's name and vanilla's), each that tells must tell the same, and one must; null otherwise.
	 */
	private List<Type> vanillaParameters(List<?> declared, ClassNode target, Context ctx) {
		List<Type> found = null;
		ClassNode original = vanillaClass(target.name);
		for (Object selector : declared) {
			if (!(selector instanceof String raw)) return null;
			MemberRef ref = MemberRef.parse(ctx.resolve(raw));
			if (ref.fuzzy() || ref.name() == null) return null;
			List<Type> told;
			if (ref.desc() != null) {
				if (!ref.desc().startsWith("(")) return null;
				told = List.of(Type.getArgumentTypes(ref.desc()));
			} else {
				List<MethodNode> named = original == null ? List.of() : original.methods.stream().filter(m -> m.name.equals(ref.name())).toList();
				if (named.size() > 1) return null;
				told = named.isEmpty() ? null : List.of(Type.getArgumentTypes(named.get(0).desc));
			}
			if (told == null) continue;
			if (found != null && !found.equals(told)) return null;
			found = told;
		}
		return found;
	}

	/**
	 * Vanilla's lambda in {@code owner} taking {@code params} and returning what {@code lambda} returns, when it has one
	 * only; null otherwise, or without vanilla's class.
	 */
	private MethodNode vanillaLambdaTaking(String owner, List<Type> params, MethodNode lambda) {
		ClassNode original = vanillaClass(owner);
		if (original == null) return null;
		String desc = Type.getMethodDescriptor(Type.getReturnType(lambda.desc), params.toArray(Type[]::new));
		MethodNode only = null;
		for (MethodNode m : original.methods) {
			if (!m.desc.equals(desc) || !isLambdaBody(m)) continue;
			if (only != null) return null;
			only = m;
		}
		return only;
	}

	/**
	 * Where each of {@code wanted}, the parameters of {@code vanilla}'s lambda, is in {@code captured}, this build's
	 * {@code lambda}'s, by how the two bodies use them: a type each has once is placed by type; one they have more than once,
	 * where the same use of it is in both (passed as the same argument of the same call, or compared with the same
	 * constant) and in no other parameter of that type of this build's (Forge 47's {@code KeyboardHandler.keyPress}
	 * lambda, whose patch reordered the screen and the result array around four {@code int}s; LAMBDA-7). Null unless every
	 * parameter is placed, one to one.
	 */
	private static int[] byUse(MethodNode vanilla, MethodNode lambda, List<Type> wanted, List<Type> captured) {
		if (vanilla == null || wanted.size() != captured.size()) return null;
		List<Set<String>> before = parameterUses(vanilla);
		List<Set<String>> after = parameterUses(lambda);
		int[] from = new int[wanted.size()];
		boolean[] taken = new boolean[captured.size()];
		for (int i = 0; i < wanted.size(); i++) {
			Type type = wanted.get(i);
			boolean once = Collections.frequency(wanted, type) == 1 && Collections.frequency(captured, type) == 1;
			int found = -1;
			for (int j = 0; j < captured.size(); j++) {
				if (!captured.get(j).equals(type) || !once && Collections.disjoint(before.get(i), after.get(j))) continue;
				if (found >= 0) return null;
				found = j;
			}
			if (found < 0 || taken[found]) return null;
			taken[found] = true;
			from[i] = found;
		}
		return from;
	}

	/**
	 * For each parameter of {@code method}, the uses of its value seen where it is loaded right before what takes it: an
	 * argument of a call (its opcode, {@code owner.name desc} and the argument's place) or an operand of a comparison, with
	 * the other operand where that is a constant. A parameter the method stores to has none.
	 */
	private static List<Set<String>> parameterUses(MethodNode method) {
		Type[] args = Type.getArgumentTypes(method.desc);
		Map<Integer, Integer> bySlot = new HashMap<>();
		int slot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		for (int i = 0; i < args.length; i++) {
			bySlot.put(slot, i);
			slot += args[i].getSize();
		}
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof VarInsnNode v && v.getOpcode() >= Opcodes.ISTORE && v.getOpcode() <= Opcodes.ASTORE) bySlot.remove(v.var);
			if (insn instanceof IincInsnNode inc) bySlot.remove(inc.var);
		}
		List<Set<String>> uses = new ArrayList<>();
		for (int i = 0; i < args.length; i++) uses.add(new HashSet<>());
		for (AbstractInsnNode insn : method.instructions) {
			String use;
			int operands;
			if (insn instanceof MethodInsnNode call) {
				use = call.getOpcode() + " " + call.owner + "." + call.name + call.desc;
				operands = Type.getArgumentTypes(call.desc).length + (call.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1);
			} else if (insn instanceof JumpInsnNode jump && jump.getOpcode() >= Opcodes.IFEQ && jump.getOpcode() <= Opcodes.IF_ACMPNE) {
				use = Integer.toString(jump.getOpcode());
				operands = jump.getOpcode() >= Opcodes.IF_ICMPEQ ? 2 : 1;
			} else {
				continue;
			}
			AbstractInsnNode[] pushed = pushedBefore(insn, operands);
			for (int n = 0; n < operands; n++) {
				if (!(pushed[n] instanceof VarInsnNode load) || load.getOpcode() > Opcodes.ALOAD || !bySlot.containsKey(load.var)) continue;
				String other = operands == 2 && !(insn instanceof MethodInsnNode) ? " " + constant(pushed[1 - n]) : "";
				uses.get(bySlot.get(load.var)).add(use + " #" + n + other);
			}
		}
		return uses;
	}

	/**
	 * The instructions pushing the last of {@code operands} values {@code insn} takes, each a load or a constant right before
	 * it (null where another instruction pushes it, and for those before).
	 */
	private static AbstractInsnNode[] pushedBefore(AbstractInsnNode insn, int operands) {
		AbstractInsnNode[] pushed = new AbstractInsnNode[operands];
		AbstractInsnNode at = insn.getPrevious();
		for (int n = operands - 1; n >= 0; n--) {
			while (at != null && at.getOpcode() < 0) at = at.getPrevious();
			if (at == null || !(at instanceof VarInsnNode v && v.getOpcode() <= Opcodes.ALOAD) && constant(at) == null) break;
			pushed[n] = at;
			at = at.getPrevious();
		}
		return pushed;
	}

	/** The value an instruction pushing a constant pushes, as text; null for another instruction. */
	private static String constant(AbstractInsnNode insn) {
		if (insn == null) return null;
		int op = insn.getOpcode();
		if (op == Opcodes.ACONST_NULL) return "null";
		if (op >= Opcodes.ICONST_M1 && op <= Opcodes.ICONST_5) return Integer.toString(op - Opcodes.ICONST_0);
		if (op >= Opcodes.LCONST_0 && op <= Opcodes.DCONST_1) return "const" + op;
		if (insn instanceof IntInsnNode push && (op == Opcodes.BIPUSH || op == Opcodes.SIPUSH)) return Integer.toString(push.operand);
		if (insn instanceof LdcInsnNode ldc) return String.valueOf(ldc.cst);
		return null;
	}

	/**
	 * The method an injector's one selector means when it names vanilla's full descriptor, which a mod's refmap gives, and
	 * this game build declares the method with one or two more parameters (SIG-3): the one method of that name and return
	 * type whose parameters hold the selector's, in order one way only. Forge 61's {@code LevelRenderer.extractBlockOutline}
	 * also takes whether to draw the outline, and Fabric API's refmap names vanilla's, so its outline hook found no method
	 * where a selector naming the method alone would have been bridged. Empty when the selector names no descriptor, when
	 * a method has it, or when no method or more than one fits.
	 */
	private static List<MethodNode> widenedMethods(AnnotationNode injector, ClassNode target, Context ctx) {
		if (!(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.size() != 1 || !(selectors.get(0) instanceof String raw)) {
			return List.of();
		}
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy() || ref.name() == null || ref.desc() == null || !ref.desc().startsWith("(") || ref.desc().endsWith(")")) return List.of();
		List<Type> named = List.of(Type.getArgumentTypes(ref.desc()));
		Type returned = Type.getReturnType(ref.desc());
		MethodNode found = null;
		for (MethodNode method : target.methods) {
			if (!method.name.equals(ref.name())) continue;
			if (method.desc.equals(ref.desc())) return List.of();
			List<Type> params = List.of(Type.getArgumentTypes(method.desc));
			if (!Type.getReturnType(method.desc).equals(returned) || params.size() <= named.size() || params.size() > named.size() + 2
					|| inOrder(named, params, Type::equals) == null) continue;
			if (found != null) return List.of();
			found = method;
		}
		return found == null ? List.of() : List.of(found);
	}

	/**
	 * Where each of {@code wanted} is in {@code captured}, taken in order, when they occur in it that way only once; else
	 * null. A value of {@code captured} takes the place of one of {@code wanted} where {@code fits} holds of the two.
	 */
	static int[] inOrder(List<Type> wanted, List<Type> captured, BiPredicate<Type, Type> fits) {
		int n = wanted.size();
		int m = captured.size();
		// ways[i][j]: in how many ways (up to 2) wanted from i on occurs in order in captured from j on.
		int[][] ways = new int[n + 1][m + 1];
		for (int j = 0; j <= m; j++) ways[n][j] = 1;
		for (int i = n - 1; i >= 0; i--) {
			for (int j = m - 1; j >= 0; j--) {
				ways[i][j] = Math.min(2, ways[i][j + 1] + (fits.test(wanted.get(i), captured.get(j)) ? ways[i + 1][j + 1] : 0));
			}
		}
		if (ways[0][0] != 1) return null;
		int[] from = new int[n];
		for (int i = 0, j = 0; i < n; j++) {
			if (fits.test(wanted.get(i), captured.get(j)) && ways[i + 1][j + 1] == 1) from[i++] = j;
		}
		return from;
	}

	/**
	 * Where each of {@code wanted}, the handler's parameters from {@code first} on, is in {@code captured} by its type:
	 * the k-th parameter of a type goes to the lambda's k-th of that type, which is only certain where the lambda has one;
	 * a type it has more than once only for a parameter the handler never uses. Null when a type is missing, or such a
	 * parameter is used.
	 */
	private static int[] byType(MethodNode handler, int first, List<Type> wanted, List<Type> captured) {
		int[] from = new int[wanted.size()];
		Map<Type, Integer> seen = new HashMap<>();
		int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		Type[] own = Type.getArgumentTypes(handler.desc);
		for (int i = 0; i < first; i++) slot += own[i].getSize();
		for (int i = 0; i < wanted.size(); i++) {
			Type type = wanted.get(i);
			int k = seen.merge(type, 1, Integer::sum) - 1;
			List<Integer> at = new ArrayList<>();
			for (int j = 0; j < captured.size(); j++) {
				if (captured.get(j).equals(type)) at.add(j);
			}
			if (at.size() <= k || at.size() > 1 && usesSlot(handler, slot)) return null;
			from[i] = at.get(k);
			slot += type.getSize();
		}
		return from;
	}

	/** Whether {@code method} reads or writes the local variable in {@code slot}. */
	private static boolean usesSlot(MethodNode method, int slot) {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof VarInsnNode v && v.var == slot || insn instanceof IincInsnNode inc && inc.var == slot) return true;
		}
		return false;
	}


	/** The injectors at a call or field access whose handler takes only what that instruction takes and gives. */
	private static final Set<String> CALL_SITE_INJECTORS = Set.of(MixinNames.WRAP_OPERATION, MixinNames.MODIFY_EXPRESSION_VALUE, MixinNames.REDIRECT,
			MixinNames.MODIFY_ARG, MixinNames.MODIFY_ARGS,
			"Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;", "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;");

	/**
	 * Adds to a call-site injector's methods the lambda a target method's call moved into: when the call or field access
	 * it hooks is in none of that method's instructions but in exactly one lambda the method creates, as where NeoForge's
	 * build runs vanilla's code from an {@code Optional} callback (FrozenLib's registry call in
	 * {@code RegistryDataLoader.loadElementFromResource}, on 1.21.11; LAMBDA-2). The handler takes the instruction's own
	 * receiver, arguments or result, which are the same in the lambda; one that takes MixinExtras sugar (the method's
	 * locals), isn't static where the lambda is, or whose point has an ordinal or a slice, isn't moved. A handler taking
	 * MixinExtras' {@code @Cancellable} callback alone of the sugar, which returns from the lambda where it returned from
	 * the method, moves only where that is the return vanilla's code makes there ({@link #cancelsAsVanilla}: Apoli's
	 * sleep hook in {@code ServerPlayer.startSleepInBed}, whose checks NeoForge 21.1 runs in a lambda whose result its
	 * sleep event gets; LAMBDA-13). Returns a description of each lambda added.
	 * <p>
	 * An injector naming a lambda of vanilla's whose name this build gives to another, which lacks the call, is pointed
	 * instead at the lambda vanilla's became ({@link #changedLambda}): JEI's wrapper of the {@code setKey} call of
	 * {@code KeyBindsList}'s reset button, to which NeoForge 26.2 and later add a lambda of their own before it
	 * (LAMBDA-15). Its one selector moves where its point is a call without an ordinal, a slice or sugar, both lambdas
	 * have it equally often, and Mixin takes the handler there: it must not be an instance handler on a static lambda, nor,
	 * for {@code @ModifyArg}, which Mixin holds to the target's modifier, a static one on a lambda that takes {@code this}.
	 * It stays too where the handler takes the lambda's parameters and its captured values may have changed places
	 * ({@link #capturesInPlace}), and where the mod already hooks that lambda's call ({@link #namedByAnother}).
	 */
	List<String> lambdaCallRepairs(AnnotationNode injector, MethodNode handler, ClassNode target, Context ctx) {
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		int cancellable = cancellableParameter(handler);
		if (!CALL_SITE_INJECTORS.contains(injector.desc) || Annotations.value(injector, "slice") != null || ats.size() != 1 || cancellable == -2
				|| !(Annotations.value(injector, "method") instanceof List<?> selectors)) return List.of();
		AnnotationNode at = ats.get(0);
		String point = InjectionPoints.pointOf(at);
		if (!Set.of("INVOKE", "INVOKE_ASSIGN", "FIELD", "NEW").contains(point) || Annotations.value(at, "ordinal") != null
				|| !(Annotations.value(at, "target") instanceof String raw)) return List.of();
		String resolved = ctx.resolve(raw);
		int opcode = InjectionPoints.opcodeOf(at);
		if (point.equals("INVOKE") && cancellable == -1) {
			List<String> moved = changedLambdaRepairs(injector, handler, target, resolved, opcode, ctx);
			if (!moved.isEmpty()) return moved;
		}
		List<String> added = new ArrayList<>();
		for (MethodNode method : PreflightAsm.selectedMethods(injector, target, ctx)) {
			if (InjectionPoints.count(point, resolved, -1, opcode, Range.ALL, method) != 0) continue;
			MethodNode only = null;
			for (MethodNode lambda : target.methods) {
				if (!lambda.name.startsWith("lambda$" + method.name + "$") || !createsLambda(method, lambda)
						|| InjectionPoints.count(point, resolved, -1, opcode, Range.ALL, lambda) <= 0) continue;
				if (only != null) {
					only = null;
					break; // in two lambdas: not judged
				}
				only = lambda;
			}
			if (only == null || (only.access & Opcodes.ACC_STATIC) != 0 && (handler.access & Opcodes.ACC_STATIC) == 0) continue;
			if (cancellable >= 0 && !cancelsAsVanilla(handler, cancellable, target, method, only, point, MemberRef.parse(resolved), opcode)) continue;
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) selectors;
			values.add(only.name + only.desc);
			added.add(MemberRef.parse(resolved).name() + " in " + method.name + ", which this game build makes in its lambda " + only.name
					+ (cancellable >= 0 ? ", vanilla's code there, whose returns the lambda makes as vanilla's method made them; a cancelled callback returns"
							+ " from the lambda the value it sets, built as vanilla's returns there are built" : "")
					+ "; the lambda is added to its methods");
		}
		return added;
	}

	/** {@link #lambdaCallRepairs}' pointing of a selector at the lambda vanilla's became (LAMBDA-15). */
	private List<String> changedLambdaRepairs(AnnotationNode injector, MethodNode handler, ClassNode target, String call, int opcode, Context ctx) {
		@SuppressWarnings("unchecked")
		List<Object> selectors = (List<Object>) Annotations.value(injector, "method");
		if (selectors.size() != 1 || !(selectors.get(0) instanceof String raw)) return List.of();
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy() || ref.name() == null || !MixinNames.LAMBDA.matcher(ref.name()).matches()
				|| PreflightAsm.selectedMethods(injector, target, ctx).stream()
						.anyMatch(m -> InjectionPoints.count("INVOKE", call, -1, opcode, Range.ALL, m) != 0)) return List.of();
		ClassNode original = vanillaClass(target.name);
		MethodNode lambda = original == null ? null : vanillasLambda(original, ref);
		MethodNode here = lambda == null ? null : changedLambda(original, target, lambda);
		if (here == null) return List.of();
		int vanillas = InjectionPoints.count("INVOKE", call, -1, opcode, Range.ALL, lambda);
		if (vanillas <= 0 || InjectionPoints.count("INVOKE", call, -1, opcode, Range.ALL, here) != vanillas) return List.of();
		boolean handlerStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
		if (handlerStatic != ((here.access & Opcodes.ACC_STATIC) != 0) && (!handlerStatic || injector.desc.equals(MixinNames.MODIFY_ARG))) return List.of();
		if (takesLambdasParameters(injector, handler, call, opcode, here) && !capturesInPlace(original, target, lambda, here)
				|| namedByAnother(here, call, target, ctx)) return List.of();
		selectors.set(0, here.name + here.desc);
		return List.of("to " + MemberRef.parse(call).name() + " in vanilla's " + lambda.name + ", which this game build numbers " + here.name
				+ " and changed, giving the name to another lambda or none: it is the one lambda of its kind there that keeps vanilla's calls,"
				+ " and the injector is pointed at it");
	}

	/** Whether {@code method} creates {@code lambda} (its {@code invokedynamic} names the lambda's body). */
	private static boolean createsLambda(MethodNode method, MethodNode lambda) {
		return creationOf(method, lambda) != null;
	}

	/** Whether the handler takes, after what its injector gets from the {@code call} in {@code here}, parameters of the lambda's own. */
	private static boolean takesLambdasParameters(AnnotationNode injector, MethodNode handler, String call, int opcode, MethodNode here) {
		List<Type> taken = List.of(Type.getArgumentTypes(handler.desc));
		if (injector.desc.equals(MixinNames.WRAP_OPERATION)) return taken.indexOf(Type.getType(MixinNames.OPERATION)) < taken.size() - 1;
		if (injector.desc.equals(MixinNames.MODIFY_EXPRESSION_VALUE) || injector.desc.equals(MixinNames.MODIFY_ARGS)) return taken.size() > 1;
		MethodInsnNode made = (MethodInsnNode) here.instructions.get(InjectionPoints.indexes("INVOKE", call, -1, opcode, Range.ALL, here).get(0));
		return taken.size() > Type.getArgumentTypes(made.desc).length + (made.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1);
	}

	/**
	 * Whether another injector of the mod already names {@code lambda} of {@code target} at the {@code call}: the mod has
	 * one of its own for this build's lambda (a hook for each of two builds), so that both would end on it.
	 */
	private boolean namedByAnother(MethodNode lambda, String call, ClassNode target, Context ctx) {
		String mixin = ctx.mixinDotted().replace('.', '/');
		MemberRef called = MemberRef.parse(call);
		Set<String> names = new HashSet<>(classes.ownClasses);
		names.add(mixin);
		for (String name : names) {
			ClassNode node = modClasses.readNode(name, ClassReader.SKIP_CODE);
			if (node == null || !PhaseHooks.gameTargets(node).contains(target.name)) continue;
			for (MethodNode method : node.methods) {
				for (AnnotationNode injector : Annotations.all(method)) {
					if (!(Annotations.value(injector, "method") instanceof List<?> selectors)) continue;
					boolean named = selectors.stream()
							.anyMatch(s -> MemberRef.parse(ctx.refmap().resolve(name, String.valueOf(s))).matchesMethod(lambda.name, lambda.desc));
					if (named && Annotations.list(Annotations.value(injector, "at")).stream().anyMatch(at -> {
						if (!InjectionPoints.pointOf(at).equals("INVOKE") || !(Annotations.value(at, "target") instanceof String raw)) return false;
						MemberRef ref = MemberRef.parse(ctx.refmap().resolve(name, raw));
						return Objects.equals(ref.name(), called.name()) && Objects.equals(ref.desc(), called.desc());
					})) return true;
				}
			}
		}
		return false;
	}

	private static boolean annotatedParameters(List<AnnotationNode>[] byParameter) {
		if (byParameter == null) return false;
		for (List<AnnotationNode> annotations : byParameter) {
			if (annotations != null && !annotations.isEmpty()) return true;
		}
		return false;
	}

	private static final String RETURNABLE = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";

	/**
	 * The index of the handler's one annotated parameter where it is MixinExtras' {@code @Cancellable} returnable
	 * callback info; -1 where none is annotated, -2 where another is, or the callback isn't returnable.
	 */
	private static int cancellableParameter(MethodNode handler) {
		Type[] params = Type.getArgumentTypes(handler.desc);
		int found = -1;
		for (int i = 0; i < params.length; i++) {
			for (AnnotationNode a : Annotations.ofParameter(handler, i)) {
				if (!a.desc.equals(MixinNames.CANCELLABLE) || found != -1 || !params[i].getInternalName().equals(RETURNABLE)) return -2;
				found = i;
			}
		}
		return found;
	}

	/**
	 * Whether a {@code @Cancellable} callback info the handler takes as its parameter {@code parameter}, at the point
	 * {@code ref} names in {@code lambda}, cancels as it cancels at vanilla's: returning from the lambda the value it
	 * sets, which {@code method}'s code then takes as it takes the returns vanilla's code there makes, where it returned
	 * from vanilla's method (LAMBDA-13). So:
	 * <ul>
	 * <li>{@code method} creates the lambda once, and the lambda returns the type it returns, a reference. How the
	 * platform's code then runs the lambda (once, as NeoForge's sleep checks, or again, in a loop, or dropping its
	 * result) isn't told: whatever it does with one of vanilla's returns there, it does with the cancelled one;</li>
	 * <li>the lambda's code is vanilla's method's there, as an alignment of the two tells ({@link PatchAlignment}): the
	 * lambda has vanilla's code from the method's start on, every instruction of it, up to the first one an alignment
	 * leaves without a place there, where the lambda stops and the method goes on ({@link #coveredBy}); each
	 * instruction the point picks in vanilla's method, as many as the lambda has, is in that code and placed, with
	 * certainty, at one the point picks in the lambda; and a return of vanilla's is the lambda's where it is in that code
	 * and it and the call building its value are placed there with certainty. A return of vanilla's past that code
	 * isn't the lambda's, whatever the alignment pairs it with: the lambda's last return, the platform's own for
	 * vanilla's code going on, may be built as a later return of vanilla's is ({@code return true} for
	 * {@code return test(x)});</li>
	 * <li>each value the handler sets is built by a call of the one static method that builds the value of each of
	 * vanilla's returns placed in the lambda, and builds none of the lambda's other returns, each built by a static call
	 * too: the platform tells what vanilla's code returns from what its own code returns by how each is built
	 * ({@code Either.left} for a problem, {@code Either.right} for none, as NeoForge's sleep checks have it), and a value
	 * built another way could be taken as the platform's own;</li>
	 * <li>the handler only sets the callback's return value, with {@code setReturnValue}, loading the callback for that
	 * alone and never storing into it: {@code cancel()} alone would return null, and the callback passed on could be
	 * cancelled anywhere.</li>
	 * </ul>
	 * Where the method returns the lambda's result unchanged, this is no stronger than needed; nothing else is told.
	 */
	private boolean cancelsAsVanilla(MethodNode handler, int parameter, ClassNode target, MethodNode method, MethodNode lambda, String point, MemberRef ref,
			int opcode) {
		Type value = Type.getReturnType(lambda.desc);
		if (!value.equals(Type.getReturnType(method.desc)) || value.getSort() != Type.OBJECT && value.getSort() != Type.ARRAY || ref.fuzzy() || ref.desc() == null
				|| !point.equals("INVOKE") && !point.equals("INVOKE_ASSIGN")) return false;
		int created = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof InvokeDynamicInsnNode indy) {
				for (Object arg : indy.bsmArgs) {
					if (arg instanceof Handle h && h.getName().equals(lambda.name) && h.getDesc().equals(lambda.desc)) created++;
				}
			}
		}
		ClassNode vanilla = vanillaClass(target.name);
		MethodNode original = vanilla == null ? null : PreflightAsm.declared(vanilla, method.name, method.desc);
		PatchAlignment alignment = created != 1 || original == null ? null : PatchAlignment.of(original, lambda);
		if (alignment == null) return false;
		// The point's instructions: vanilla's, each placed at one of the lambda's.
		List<Integer> before = PreflightAsm.matching(original, point, ref, opcode);
		List<Integer> after = PreflightAsm.matching(lambda, point, ref, opcode);
		if (before.isEmpty() || before.size() != after.size()) return false;
		int covered = coveredBy(original, alignment);
		for (int index : before) {
			if (index >= covered || !after.contains(alignment.placeOf(index))) return false;
		}
		// How the values of vanilla's returns in the lambda are built, and how those of the lambda's own returns are. A
		// return of vanilla's is the lambda's where it is in the code the lambda has and it and the call building its value
		// both are placed there.
		Set<Integer> vanillasReturns = new HashSet<>();
		Set<String> vanillaBuilds = new HashSet<>();
		for (int i = 0; i < covered; i++) {
			if (original.instructions.get(i).getOpcode() != Opcodes.ARETURN) continue;
			int place = alignment.placeOf(i);
			int builder = builtBy(original, i);
			if (builder >= 0 && (place == PatchAlignment.UNCERTAIN || alignment.placeOf(builder) == PatchAlignment.UNCERTAIN)) return false;
			if (place < 0 || builder < 0 || alignment.placeOf(builder) < 0 || builtBy(lambda, place) != alignment.placeOf(builder)) continue;
			vanillasReturns.add(place);
			vanillaBuilds.add(PatchAlignment.token(original.instructions.get(builder)));
		}
		if (vanillaBuilds.size() != 1) return false;
		for (int i = 0; i < lambda.instructions.size(); i++) {
			if (lambda.instructions.get(i).getOpcode() != Opcodes.ARETURN || vanillasReturns.contains(i)) continue;
			int builder = builtBy(lambda, i);
			if (builder < 0 || vanillaBuilds.contains(PatchAlignment.token(lambda.instructions.get(builder)))) return false;
		}
		// The handler's callback: loaded only to set its return value, to one built as vanilla's returns are.
		int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		Type[] params = Type.getArgumentTypes(handler.desc);
		for (int i = 0; i < parameter; i++) slot += params[i].getSize();
		int loads = 0;
		int sets = 0;
		for (AbstractInsnNode insn : handler.instructions) {
			if (insn instanceof VarInsnNode var && var.var == slot) {
				if (var.getOpcode() != Opcodes.ALOAD) return false;
				loads++;
			} else if (insn instanceof MethodInsnNode call && call.owner.equals(RETURNABLE) && call.name.equals("setReturnValue")
					&& call.desc.equals("(Ljava/lang/Object;)V")) {
				AbstractInsnNode[] pushed = OverloadRepairs.pushedBy(handler, call);
				if (pushed == null || !(pushed[0] instanceof VarInsnNode load) || load.var != slot || !(pushed[1] instanceof MethodInsnNode made)
						|| made.getOpcode() != Opcodes.INVOKESTATIC || !vanillaBuilds.contains(PatchAlignment.token(made))) return false;
				sets++;
			} else if (insn instanceof IincInsnNode inc && inc.var == slot) {
				return false;
			}
		}
		return sets > 0 && loads == sets;
	}

	/**
	 * Where the code of vanilla's method that a lambda has ends ({@link #cancelsAsVanilla}): the index of the first
	 * instruction of {@code original} that one of the alignments with the lambda's code leaves without a place. Up to
	 * there the lambda has every instruction of vanilla's, in order (which copy of a repeated one, as where the
	 * platform's own check before vanilla's reads what vanilla's first reads, needn't be told).
	 */
	private static int coveredBy(MethodNode original, PatchAlignment alignment) {
		for (int i = 0; i < original.instructions.size(); i++) {
			if (original.instructions.get(i).getOpcode() >= 0 && !alignment.placedByBoth(i)) return i;
		}
		return original.instructions.size();
	}

	/**
	 * The index of the static call that builds the value {@code method}'s return at {@code index} returns: the instruction
	 * just before it, where no jump, switch or exception handler leads past it; -1 otherwise.
	 */
	private static int builtBy(MethodNode method, int index) {
		AbstractInsnNode ret = method.instructions.get(index);
		Set<LabelNode> entered = PreflightAsm.jumpTargets(method);
		for (AbstractInsnNode insn = ret.getPrevious(); insn != null; insn = insn.getPrevious()) {
			if (insn instanceof LabelNode label && entered.contains(label)) return -1;
			if (insn.getOpcode() < 0) continue;
			return insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC ? method.instructions.indexOf(insn) : -1;
		}
		return -1;
	}

	/**
	 * Bridges an {@code @Inject} handler taking the parameters vanilla's method has, then the callback info and MixinExtras
	 * sugar, into the one method its selector picks, which NeoForge's build declares with one more parameter: the bridge
	 * takes the method's parameters, and the sugar, and calls the handler without the added one, which Mixin would refuse.
	 * {@link #capturedValueRepairs} bridges such a handler without sugar (SIG-1); Ledger's hooks into
	 * {@code FireBlock.checkBurnOut}, which NeoForge's build gives the side the fire burns from, take a {@code @Local}
	 * after the callback info. The injection points must be in that method. Returns a description of the bridge.
	 */
	static List<String> addedParameterRepairs(ClassNode mixin, MethodNode handler, AnnotationNode injector, ClassNode target, Context ctx,
			List<MethodNode> bridges) {
		if (!injector.desc.equals(MixinNames.INJECT) || Annotations.value(injector, "locals") != null || (mixin.access & Opcodes.ACC_INTERFACE) != 0
				|| !(Annotations.value(injector, "method") instanceof List<?> selectors) || selectors.size() != 1
				|| !(selectors.get(0) instanceof String raw)) return List.of();
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null || args.size() < 2 || !PreflightAsm.isCallbackInfo(args.get(args.size() - 1))) return List.of();
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy() || ref.name() == null) return List.of();
		MethodNode chosen = target.methods.stream().filter(m -> ref.matchesMethod(m.name, m.desc)).findFirst().orElse(null);
		List<MethodNode> widened = chosen == null ? widenedMethods(injector, target, ctx) : List.of();
		if (chosen == null && widened.size() == 1) chosen = widened.get(0);
		if (chosen == null) return List.of();
		List<Type> own = args.subList(0, args.size() - 1);
		// The sugar follows the callback info, where the bridge takes it over.
		if (!List.of(Type.getArgumentTypes(handler.desc)).subList(0, args.size()).equals(args)) return List.of();
		String vanilla = Type.getMethodDescriptor(Type.getReturnType(chosen.desc), own.toArray(Type[]::new));
		int inserted = CallRepairs.insertedArgument(vanilla, chosen.desc);
		if (inserted < 0 || InjectionPoints.pointsIn(Annotations.list(Annotations.value(injector, "at")),
				Annotations.list(Annotations.value(injector, "slice")), chosen, ctx) != Verdict.FOUND) return List.of();
		bridges.add(HandlerBridges.insertedParameterBridge(mixin.name, handler, injector, 0, own.size(), chosen, inserted,
				HandlerBridges.freeName(mixin, bridges, handler.name + "$fabricated")));
		if (!widened.isEmpty()) {
			@SuppressWarnings("unchecked")
			List<Object> values = (List<Object>) selectors;
			values.set(0, chosen.name + chosen.desc);
		}
		return List.of(chosen.name + vanilla + ", which this game build declares with one more parameter, " + chosen.name + chosen.desc
				+ "; the handler is called through a bridge taking it");
	}
}
