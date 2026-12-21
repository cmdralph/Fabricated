package io.github.cmdralph.fabricated.core.mixin;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.bytecode.GamePackages;
import io.github.cmdralph.fabricated.core.bytecode.InstalledClasses;
import io.github.cmdralph.fabricated.core.bytecode.SeamConflicts;
import io.github.cmdralph.fabricated.core.bytecode.VanillaSeams;
import io.github.cmdralph.fabricated.core.mixin.PreflightFinding.Severity;
import io.github.cmdralph.fabricated.core.mixin.InjectionPoints.Verdict;
import io.github.cmdralph.fabricated.core.mixin.InjectionPoints.Range;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.AnalyzerAdapter;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Static verification of a mixin config against the runtime game bytecode, before any mod code runs.
 *
 * <p>The verifier only reports what it can prove. A finding of severity {@link Severity#FAIL} means the
 * mixin would make Mixin throw during class loading: a missing target class (non-{@code @Pseudo}) or
 * missing {@code @Shadow}/{@code @Overwrite}/{@code @Accessor}/{@code @Invoker} target in a
 * {@code required} config, or an injector whose effective {@code require} is at least 1 and whose
 * target method or injection point does not exist (inside its {@code @Slice}, computed as Mixin does), or a
 * target class that NeoForge loads without mixin support (the JDK, libraries such as DataFixerUpper), where
 * the mixin would silently never apply. Targets in the jars installed next to the Fabric mods (Fabricated's Fabric
 * API, NeoForge mods: an addon's mixins into the NeoForge build of the mod it extends) are checked as game classes are,
 * except that a missing one is not reported (it may be in another Fabric mod). Selectors and injection points it cannot
 * evaluate (wildcards, slice bounds other than member references or {@code HEAD}, custom points, targets in other
 * Fabric mods) are never reported as failures. When the config declares a plugin, which may disable mixins at runtime,
 * a failure is {@link Severity#LEFT_OUT} instead: the failing injector (or the mixin) is left out rather than the mod
 * disabled. So is a failure of a self-contained mixin, one nothing outside it can call (it adds no interface to its
 * target and has no accessor or invoker) (LEAVE-1): only the failing injector is left out when the mixin keeps no state
 * of its own (it adds no fields), the whole mixin otherwise, so that injectors sharing its fields apply all or none. An
 * enum mixin adding constants to one of NeoForge's extensible enums always fails: the
 * mod's own classes read those constants. So does any enum mixin where the running Mixin applies none, as before 0.17.1
 * (ENUM-7): translation turns those it can into ordinary mixins first.
 */
public final class MixinPreflight extends PreflightPart {
	private final MixinRepairs repairer;
	private final ReplacedMethods replacedMethods;
	/** Whether a method the platform gave a parameter vanilla's never had serves vanilla's invokers (LEAVE-6), shared with the repairs. */
	final AddedParameters addedParameters;
	/** The invokers pointed at a bridge Fabricated declares ({@link InvokerBridge}), across the mod's configs. */
	private final List<BridgedInvoker> bridgedInvokers = new ArrayList<>();
	/** Every invoker the repairs pointed at a bridge, of either kind ({@code "<mixin> @Invoker <method>"}), and the bridge's name. */
	private final Map<String, String> pointedInvokers = new LinkedHashMap<>();
	/** The hooks of seams put back noted so far ({@link #noteRestoredSeams}), across the mod's configs. */
	private final List<SeamNote> seamNotes = new ArrayList<>();
	/**
	 * The injectors left out so far, across the mod's configs, as {@link #handlerKey}s: those the checks leave out, the
	 * mixins Mixin rejects whole ({@link #rejected}) and those translation leaves out after the check
	 * ({@link #leftOutAfterCheck}).
	 */
	private final Set<String> leftOutHandlers = new HashSet<>();
	/** {@link #shadowRefusal} of each field a mixin of the config checked shadows in a target with a bridge of it, worked out once (SEC-12). */
	private final Map<String, Optional<String>> shadowRefusals = new HashMap<>();
	/** The mixins (dotted) Mixin rejects whole as it applies them, their configs not required ({@link Context#classLevel}). */
	private final Set<String> rejected = new HashSet<>();

	/** A hook of a seam put back: its mixin, its handler, and the class to rewrite for it. */
	private record SeamNote(String mixin, String handler, String target) {
	}

	/** An invoker pointed at a bridge Fabricated declares: its mixin (dotted), its method, and the bridge. */
	private record BridgedInvoker(String mixin, String invoker, InvokerBridge bridge) {
	}

	/** Where the running Mixin takes an {@code @Inject} into a constructor (CTOR-2). */
	public enum ConstructorInjects {
		/** Anywhere after the call to the delegate constructor, as Fabric's Mixin does; not judged. */
		AFTER_DELEGATE,
		/** At a return, or at a point marked {@code unsafe} (SpongePowered's 0.8.6 and 0.8.7). */
		UNSAFE_POINTS,
		/** At a return only (SpongePowered's 0.8.5, whose points take no {@code unsafe}). */
		RETURNS_ONLY
	}

	/**
	 * @param game                runtime game classes (Minecraft as patched by NeoForge), and {@code installed}'s classes
	 * @param installed           the classes of the jars installed next to the Fabric mods (Fabricated's Fabric API,
	 *                            NeoForge mods): mixins targeting them are checked as those into the game are
	 * @param modClasses          the mod's own classes (already remapped to runtime names)
	 * @param untransformable     classes that exist at runtime but are loaded outside NeoForge's transforming class
	 *                            loader (the JDK and libraries such as DataFixerUpper); mixins into them never apply
	 * @param clientSide          whether the physical side is the client
	 * @param missingTargetsFatal whether Mixin rejects a mixin whose target class doesn't exist (in a required config),
	 *                            as it does from compatibility level 0.17.4; before, it only skips that target
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, "NeoForge");
	}

	/** @param loader the platform's loader, as messages name it ({@code NeoForge}, {@code Forge}) */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, true);
	}

	/**
	 * @param interfaceInjectors whether the running Mixin applies injectors in interface mixins and takes their
	 *                           non-public methods, as it does from 0.8.6 (INTERFACE-1)
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				ConstructorInjects.AFTER_DELEGATE);
	}

	/** @param constructorInjects where the running Mixin takes an {@code @Inject} into a constructor (CTOR-2) */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, true);
	}

	/**
	 * @param argumentNames whether the running Mixin knows a method's arguments by their names where a
	 *                      {@code @ModifyVariable} takes arguments only, as Fabric's does from 0.17.0 (ARGS-1)
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, argumentNames, false);
	}

	/**
	 * @param exactStaticInjects whether the running Mixin refuses an {@code @Inject} whose handler is static where its
	 *                           target isn't, as SpongePowered's 0.8.5 does (LAMBDA-6); every Mixin refuses one that isn't
	 *                           static where its target is
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames, boolean exactStaticInjects) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, argumentNames, exactStaticInjects, true);
	}

	/**
	 * @param enumMixins whether the running Mixin applies enum mixins, as Fabric's does from 0.17.1 (ENUM-7); where it
	 *                   doesn't, an enum mixin that translation couldn't turn into an ordinary one fails
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames, boolean exactStaticInjects, boolean enumMixins) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, argumentNames, exactStaticInjects, enumMixins, false);
	}

	/**
	 * @param readsLocalTypes whether the running Mixin stops on a local variable of a mixin's method whose class it can't
	 *                        find, as SpongePowered's and Fabric's before 0.17.0 do (LVT-1): repairs then leave such
	 *                        locals out of the methods' debug tables
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames, boolean exactStaticInjects, boolean enumMixins,
			boolean readsLocalTypes) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, argumentNames, exactStaticInjects, enumMixins, readsLocalTypes, true);
	}

	/**
	 * @param seesMixinFields whether the running Mixin sees the fields other mixins add to the same target as it
	 *                        prepares a mixin, as Fabric's does: it binds a {@code @Shadow} to one (CORPUS-74) and
	 *                        renames a {@code @Unique} field of the same name (CORPUS-95); where it doesn't, repairs
	 *                        declare such a shadow as the field the other mixin adds ({@link MixinRepairs#sharedFieldRepair}),
	 *                        and a shadow they can't fails, and rename such a unique field
	 *                        ({@link MixinRepairs#uniqueFieldRepair})
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames, boolean exactStaticInjects, boolean enumMixins,
			boolean readsLocalTypes, boolean seesMixinFields) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, argumentNames, exactStaticInjects, enumMixins, readsLocalTypes, seesMixinFields, false);
	}

	/**
	 * @param handsOffConstructorArguments whether the platform has the constructors a translated mixin's field names
	 *                                     hand their arguments to the one they call, once Mixin has applied the
	 *                                     class's mixins ({@link ConstructorHandoffs}, IRIS-1); repairs then point an
	 *                                     injector into a constructor the platform keeps only to call another one at
	 *                                     that one ({@link ConstructorRepairs#handoffRepairs})
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames, boolean exactStaticInjects, boolean enumMixins,
			boolean readsLocalTypes, boolean seesMixinFields, boolean handsOffConstructorArguments) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, argumentNames, exactStaticInjects, enumMixins, readsLocalTypes, seesMixinFields,
				handsOffConstructorArguments, false);
	}

	/**
	 * @param overlapsWideArguments whether the running Mixin may store a long or double over another local where it reuses
	 *                              an earlier injector's locals for an injector's values, as SpongePowered's releases do
	 *                              (PRE-22): a MixinExtras wrapper whose value would overwrite one of its mixin's
	 *                              shared locals so fails ({@link ArgumentLocals})
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames, boolean exactStaticInjects, boolean enumMixins,
			boolean readsLocalTypes, boolean seesMixinFields, boolean handsOffConstructorArguments, boolean overlapsWideArguments) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, argumentNames, exactStaticInjects, enumMixins, readsLocalTypes, seesMixinFields,
				handsOffConstructorArguments, overlapsWideArguments, false);
	}

	/**
	 * @param keepsLocalsPastScope whether the running Mixin keeps a local among those it finds at a point once the local's
	 *                             scope has ended, through the same frames it skips (PRE-26): a MixinExtras {@code @Local}
	 *                             taking a local by its type is then judged among the locals it keeps
	 *                             ({@link #keptLocalTypes}), and named by its ordinal among them where it can be
	 *                             ({@link LocalRepairs#keptLocalRepairs})
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames, boolean exactStaticInjects, boolean enumMixins,
			boolean readsLocalTypes, boolean seesMixinFields, boolean handsOffConstructorArguments, boolean overlapsWideArguments,
			boolean keepsLocalsPastScope) {
		this(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader, interfaceInjectors,
				constructorInjects, argumentNames, exactStaticInjects, enumMixins, readsLocalTypes, seesMixinFields,
				handsOffConstructorArguments, overlapsWideArguments, keepsLocalsPastScope, false);
	}

	/**
	 * @param restrictsInitialisers whether the running Mixin refuses a mixin whose initialiser branches or loads or stores an
	 *                              array element, as SpongePowered's releases do (PRE-28): such a mixin then fails
	 *                              ({@link #checkInitialiser})
	 */
	public MixinPreflight(ClassIndex game, InstalledClasses installed, ClassBytesSource modClasses, ClassBytesSource untransformable,
			boolean clientSide, boolean missingTargetsFatal, ClassBytesSource vanilla, String loader, boolean interfaceInjectors,
			ConstructorInjects constructorInjects, boolean argumentNames, boolean exactStaticInjects, boolean enumMixins,
			boolean readsLocalTypes, boolean seesMixinFields, boolean handsOffConstructorArguments, boolean overlapsWideArguments,
			boolean keepsLocalsPastScope, boolean restrictsInitialisers) {
		super(new PreflightClasses(game, installed, modClasses, untransformable, clientSide, missingTargetsFatal, vanilla, loader,
				interfaceInjectors, constructorInjects, argumentNames, exactStaticInjects, enumMixins, readsLocalTypes, seesMixinFields,
				handsOffConstructorArguments, overlapsWideArguments, keepsLocalsPastScope, restrictsInitialisers));
		this.replacedMethods = new ReplacedMethods(classes);
		this.addedParameters = new AddedParameters(classes, replacedMethods);
		this.repairer = new MixinRepairs(classes, this);
	}

	/**
	 * @param configName file name of the config (for messages)
	 * @param skip       mixin names (relative to the package) the user disabled
	 */
	public List<PreflightFinding> check(String configName, MixinConfigFile config, Refmap refmap, Set<String> skip) {
		shadowRefusals.clear();
		List<PreflightFinding> out = new ArrayList<>();
		boolean hasPlugin = config.plugin() != null && !config.plugin().isBlank();
		Map<String, Optional<ClassNode>> modClassCache = new HashMap<>();
		List<Sharer> checked = new ArrayList<>(), skipped = new ArrayList<>();
		List<String> mixinNames = config.mixinsFor(clientSide).stream().map(config::internalName).toList();
		PhaseHooks phaseHooks = new PhaseHooks(classes);
		for (String mixin : config.mixinsFor(clientSide)) {
			String internal = config.internalName(mixin);
			if (skip.contains(mixin)) {
				skipped.addAll(sharers(configName, internal, modClasses.readNode(internal, ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES), refmap));
				continue;
			}
			ClassNode node = modClasses.readNode(internal, ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);
			boolean selfContained = node != null && selfContained(node);
			boolean addsFields = selfContained && addsFields(node);
			ClassNode code = node != null && (!selfContained || addsFields) ? modClasses.readNode(internal, ClassReader.SKIP_FRAMES) : null;
			Set<String> stateless = node == null || selfContained ? Set.of() : statelessHandlers(code);
			Context ctx = new Context(configName, internal.replace('/', '.'), config, refmap, hasPlugin, selfContained, addsFields,
					addsFields ? stateGroups(code) : Map.of(), stateless, out, null, loader, rejected);
			if (node == null) {
				ctx.classLevel("Mixin class " + ctx.mixinDotted() + " listed in " + configName + " is missing from the mod jar",
						"The mod jar is incomplete or corrupted; re-download it.");
				continue;
			}
			int from = out.size();
			if (restrictsInitialisers) checkInitialiser(code != null ? code : modClasses.readNode(internal, ClassReader.SKIP_FRAMES), ctx);
			checkMixin(node, ctx);
			int grouped = out.size();
			// What one grouping takes may be what another groups by (IRIS-3), so they run until none adds an injector.
			long gone;
			do {
				gone = leftOutCount(out);
				ctx.leaveOutStateGroups(from);
				phaseHooks.leaveOut(ctx, from, internal, mixinNames);
				leaveOutSharers(out, from, configName, ctx.mixinDotted(), shares(node));
				ctx.leaveOutThreadLocalSharers(from, node, () -> threadLocalShares(code != null ? code : modClasses.readNode(internal, ClassReader.SKIP_FRAMES),
						modClassCache));
			} while (gone != leftOutCount(out));
			// A second round says again why an injector stays.
			List<PreflightFinding> said = out.subList(grouped, out.size());
			List<PreflightFinding> once = said.stream().distinct().toList();
			said.clear();
			out.addAll(once);
			checked.addAll(sharers(configName, internal, node, refmap));
			// Last, so no grouping takes these readers' groups with them (SEAM-2).
			ctx.leaveOutReadersOfSkippedCaptures(from, code, shares(node), () -> threadLocalShares(code != null ? code
					: modClasses.readNode(internal, ClassReader.SKIP_FRAMES), modClassCache));
		}
		// A mixin Mixin rejects whole is out as one left out is.
		for (String mixin : rejected) leftOutHandlers.add(handlerKey(mixin, null));
		leaveOutNamespacedSharers(out, checked, skipped);
		for (PreflightFinding f : out) {
			if (f.severity() == Severity.LEFT_OUT && f.mixin() != null) leftOutHandlers.add(handlerKey(f.mixin(), f.handler()));
		}
		withoutSeamNotesOfLeftOut(out);
		if (hasPlugin && out.stream().anyMatch(f -> f.severity() == Severity.LEFT_OUT)) {
			out.add(new PreflightFinding(Severity.INFO, configName, null, "This config uses a mixin plugin (" + config.plugin()
					+ ") that may disable mixins at runtime, so an injector that would crash the game is left out instead of disabling the mod.", ""));
		}
		return out;
	}

	private static long leftOutCount(List<PreflightFinding> findings) {
		return findings.stream().filter(f -> f.severity() == Severity.LEFT_OUT).count();
	}

	/**
	 * Mixins that Mixin would reject but that can be pointed at what the game really has, before pre-flight checks them.
	 * Returns the mixin classes rewritten, by class file name; each repair is reported as a warning.
	 * <ul>
	 * <li>An accessor or invoker that every target already declares publicly, with the same descriptor (typically a
	 * method NeoForge added): Mixin cannot generate it, but the existing method does the job, so it becomes a
	 * synthetic {@code @Shadow} of it. (Synthetic, because Mixin treats an interface with any other non-accessor
	 * method as an interface mixin, which may only target interfaces.) Where a target declares it without public access
	 * (vanilla's {@code EditBox.isEditable()}, which JourneyMap's accessor of the field of that name clashes with), the
	 * mod's access transformer makes it public ({@link #accessTransformers}), and the same applies (ACC-1).</li>
	 * <li>An {@code @Accessor} of a local variable an anonymous class captured ({@code val$name}), where the game names
	 * that field after the decompiled variable instead (NeoForge's 1.21.11 build, for example): it is pointed at the
	 * one captured field of the same type in each target.</li>
	 * <li>An {@code @Inject} that names an overloaded method without a descriptor, whose handler takes the parameters of
	 * exactly one of the overloads, while the first one (the one Mixin picks) has others: NeoForge's build orders methods
	 * differently. The selector is pinned to the overload the handler was written for.</li>
	 * <li>An injector whose method NeoForge turned into a delegate to a new overload of the same name that now holds the
	 * code (NeoForge keeps vanilla's signature that way): when the injection points occur only in that overload and the
	 * handler doesn't depend on the method's parameters, the injector is pointed at the overload.</li>
	 * <li>An injector at the end of a constructor NeoForge kept for vanilla's signature (only calling {@code this(...)}
	 * with NeoForge's defaults, and deprecated or appending arguments of NeoForge's types, as {@code BakedQuad}'s), which
	 * the game no longer calls: it is pointed at the constructor that one calls, which every caller now goes through. An
	 * {@code @Inject} handler taking the constructor's parameters gets them from a bridge taking the other one's.</li>
	 * <li>An {@code @Inject} or {@code @ModifyExpressionValue} at a call this game build makes through a subtype of the
	 * class named (the same inherited method, as NeoForge's conditional {@code Codec} for vanilla's {@code Decoder}):
	 * the injection point is pointed at that call.</li>
	 * <li>An injector at a call this game build makes to an overload taking one more argument (NeoForge's patches pass an
	 * item stack along that way), or at a constructor call that takes one more (a record NeoForge gave a component):
	 * the injection point is pointed at that call, with a bridge for a handler that takes the call's arguments.</li>
	 * <li>An {@code @Inject} that captures local variables and would crash when they differ
	 * ({@code CAPTURE_FAILHARD}, {@code CAPTURE_FAILEXCEPTION}): NeoForge's patches often add locals, so it is made to
	 * skip itself with Mixin's warning instead ({@code CAPTURE_FAILSOFT}, {@code require = 0}). Where the locals
	 * match, nothing changes.</li>
	 * <li>An injector targeting a lambda ({@code lambda$enclosing$3}) that the game numbers differently (NeoForge's
	 * 1.21.11 build is compiled from decompiled code, and NeoForge's patches add lambdas): it is pointed at the lambda
	 * created where vanilla's code creates the one named, or else at the one lambda of the same enclosing method with the
	 * same descriptor.</li>
	 * <li>A {@code @Redirect}, {@code @ModifyArg}, {@code @ModifyArgs} or {@code @ModifyVariable} whose {@code at} is an
	 * array of one ({@link MixinRepairs#singleInjectionPoints}).</li>
	 * </ul>
	 */
	public Map<String, byte[]> repairs(String configName, MixinConfigFile config, Refmap refmap, Set<String> skip,
			List<PreflightFinding> out) {
		return repairer.repairs(configName, config, refmap, skip, out);
	}

	/**
	 * The installed classes {@link #check} read (the targets in installed jars, and their supertypes there), and the
	 * targets no installed jar has, with their {@link InstalledClasses#fingerprint}s (empty for an absent class): its
	 * results hold while those are the same.
	 */
	public Map<String, String> installedClasses() {
		return Collections.unmodifiableMap(new TreeMap<>(installedRead));
	}

	/**
	 * The access transformer lines the mixins {@link #repairs} rewrote need: game methods made public, which their
	 * accessors and invokers now use.
	 */
	public Set<String> accessTransformers() {
		return Collections.unmodifiableSet(new TreeSet<>(widened));
	}

	/**
	 * The decision the game's classes were made by ({@link SeamConflicts}, which the pipeline makes once a launch and caches):
	 * the classes whose seams aren't put back, with the native mod's mixin keeping each. Pre-flight tells it itself without.
	 */
	public MixinPreflight keptSeams(Map<String, SeamConflicts.Conflict> kept) {
		classes.decidedSeams = Map.copyOf(kept);
		return this;
	}

	/**
	 * The mod's own classes, by internal name, which {@link #repairs} and {@link #check} look through for one that uses a
	 * mixin's members beside the mixin itself ({@link RetypedShadows}).
	 */
	public MixinPreflight ownClasses(Collection<String> names) {
		classes.ownClasses = Set.copyOf(names);
		return this;
	}

	/**
	 * The game classes the mixins {@link #check} read target that have vanilla's methods or calls put back
	 * ({@link VanillaSeams}) a hook left in names: the game must have them put back as those classes load (SEAM-1, SEAM-3).
	 * Only those are rewritten, so a native mod's mixin of the platform's code there still finds it where no Fabric mod's
	 * hook needs a seam (Lithium's mixin of the resolver hooks none), nor where the hooks needing one are left out.
	 */
	public Set<String> restoredSeams() {
		Set<String> restored = new TreeSet<>();
		for (SeamNote note : seamNotes) {
			if (!leftOut(leftOutHandlers, note.mixin(), note.handler())) restored.add(note.target());
		}
		return Collections.unmodifiableSet(restored);
	}

	/** Notes an invoker the repairs pointed at a bridge Fabricated declares in a game class as it loads (LEAVE-6). */
	void bridgedInvoker(String mixin, String invoker, InvokerBridge bridge) {
		bridgedInvokers.add(new BridgedInvoker(mixin, invoker, bridge));
	}

	/** Notes an invoker the repairs pointed at the bridge named {@code bridge}, the in-game mod's (LEAVE-5) or one declared (LEAVE-6). */
	void pointedInvoker(String mixin, String invoker, String bridge) {
		pointedInvokers.put(mixin + " @Invoker " + invoker, bridge);
	}

	/**
	 * Every invoker the repairs pointed at a bridge ({@code "<mixin> @Invoker <method>"}), with the bridge's name, left out
	 * or not: what the translated mixins say, which a translation cache entry is checked against.
	 */
	public Map<String, String> pointedInvokers() {
		return Collections.unmodifiableMap(new LinkedHashMap<>(pointedInvokers));
	}


	/**
	 * The bridges the game classes must declare as they load ({@link InvokerBridge}, LEAVE-6), each with its invokers
	 * ({@code "<mixin> @Invoker <method>"}, for the error where a class can't take it): those of the invokers the repairs
	 * pointed at one, but of an invoker left out with its mixin or alone, which nothing would call.
	 */
	public Map<InvokerBridge, List<String>> invokerBridges() {
		Map<InvokerBridge, List<String>> bridges = new LinkedHashMap<>();
		for (BridgedInvoker b : bridgedInvokers) {
			if (leftOut(leftOutHandlers, b.mixin(), b.invoker())) continue;
			List<String> invokers = bridges.computeIfAbsent(b.bridge(), k -> new ArrayList<>());
			String invoker = b.mixin() + " @Invoker " + b.invoker();
			if (!invokers.contains(invoker)) invokers.add(invoker);
		}
		bridges.replaceAll((bridge, invokers) -> List.copyOf(invokers));
		return Collections.unmodifiableMap(bridges);
	}

	/**
	 * Takes out the notes of hooks of seams put back ({@link #noteRestoredSeams}) whose injector is out, with its mixin or
	 * alone: by the findings, or with a mixin Mixin rejects or translation left out after the check. The hook doesn't
	 * apply, whatever was put back. A config's check does so for its own; translation, once it has left out all it does.
	 */
	public void withoutSeamNotesOfLeftOut(List<PreflightFinding> findings) {
		Set<String> gone = new HashSet<>();
		for (PreflightFinding f : findings) {
			if (f.severity() == Severity.LEFT_OUT && f.mixin() != null) gone.add(handlerKey(f.mixin(), f.handler()));
		}
		// Whole mixins by their name, which a relocated MixinExtras doesn't change.
		for (String key : leftOutHandlers) if (key.endsWith("#")) gone.add(key);
		if (!gone.isEmpty()) findings.removeIf(f -> isSeamNote(f) && leftOut(gone, f.mixin(), f.handler()));
	}

	/**
	 * The mixins (dotted) translation leaves out whole after their config's check: those using an interface only a mixin
	 * left out adds, those left with accessors only. Nothing is rewritten for their hooks of seams, and those of the mod's
	 * other mixins reading a local they may set go with them (SHARE-2), which this returns, for translation to leave out
	 * in turn. A mixin it was told of before adds nothing again, so translation calls it again with what that leaves out
	 * whole until it returns nothing.
	 */
	public List<PreflightFinding> leftOutAfterCheck(Collection<String> mixins) {
		List<Sharer> from = new ArrayList<>();
		for (String mixin : mixins) {
			if (!leftOutHandlers.add(handlerKey(mixin, null))) continue;
			for (Sharer s : sharers) {
				if (s.mixin().equals(mixin) && goneSharers.add(s)) from.add(s);
			}
		}
		List<PreflightFinding> out = new ArrayList<>();
		goWith(out, from);
		for (PreflightFinding f : out) leftOutHandlers.add(handlerKey(f.mixin(), f.handler()));
		return out;
	}

	private static boolean isSeamNote(PreflightFinding f) {
		return f.severity() == Severity.INFO && f.handler() != null && f.mixin() != null
				&& (f.message().endsWith("(SEAM-1)") || f.message().endsWith("(SEAM-3)") || f.message().endsWith("(SEAM-4)") || f.message().endsWith("(SEAM-6)")
						|| f.message().endsWith("(SEAM-8)") || f.message().endsWith("(SEAM-13)"));
	}

	/** A left-out injector's key: its mixin and handler, or its mixin alone where all of it is. */
	private static String handlerKey(String mixin, String handler) {
		return mixin + "#" + (handler == null ? "" : handler);
	}

	private static boolean leftOut(Set<String> gone, String mixin, String handler) {
		return gone.contains(handlerKey(mixin, null)) || gone.contains(handlerKey(mixin, handler));
	}

	/**
	 * The name a {@code @ModifyVariable} taking arguments only asks for, where the running Mixin doesn't know arguments by
	 * their names (ARGS-1) and no repair gave it the slot instead; null otherwise.
	 */
	private String argumentNameRejected(AnnotationNode injector) {
		if (argumentNames || !injector.desc.equals(MixinNames.MODIFY_VARIABLE) || !Boolean.TRUE.equals(Annotations.value(injector, "argsOnly"))
				|| Annotations.value(injector, "index") != null || Annotations.value(injector, "ordinal") != null
				|| !(Annotations.value(injector, "name") instanceof List<?> names) || names.isEmpty()) return null;
		return String.valueOf(names.get(0));
	}

	/**
	 * The name the first MixinExtras {@code @Local(argsOnly = true)} of a handler asks for, where the running Mixin
	 * doesn't know arguments by their names (PRE-18, as ARGS-1) and no repair gave it the slot instead; null otherwise.
	 */
	private String localArgumentNameRejected(MethodNode handler) {
		if (argumentNames) return null;
		int params = Type.getArgumentTypes(handler.desc).length;
		for (int p = 0; p < params; p++) {
			for (AnnotationNode local : Annotations.ofParameter(handler, p)) {
				if (LocalRepairs.takesArgumentByName(local)) return String.valueOf(((List<?>) Annotations.value(local, "name")).get(0));
			}
		}
		return null;
	}

	/**
	 * The name the first {@code @Local(argsOnly = true)} a handler's MixinExtras expression defines asks for, where the
	 * running Mixin doesn't know arguments by their names and no repair gave it the slot instead (PRE-21, as PRE-18);
	 * null otherwise.
	 */
	private String definitionArgumentNameRejected(MethodNode handler) {
		if (argumentNames) return null;
		for (AnnotationNode local : InjectionPoints.definitionLocals(handler)) {
			if (LocalRepairs.takesArgumentByName(local)) return String.valueOf(((List<?>) Annotations.value(local, "name")).get(0));
		}
		return null;
	}

	/**
	 * The first point of an {@code @Inject} into a constructor that SpongePowered's Mixin rejects (CTOR-2: it throws as it
	 * applies the mixin, whatever the config's {@code required}): any but a return that isn't marked {@code unsafe}, or,
	 * on 0.8.5, any but a return that isn't Fabricated's {@link ConstructorPoint}. Mixin judges only the instructions a
	 * point finds, so a call, field or construction point that finds none in the constructors isn't one: the check of the
	 * points reports it as missing (CTOR-7: owo's hooks after Fabric Loader's and Quilt's client start hooks in
	 * {@code Minecraft}'s constructor, which neither Forge's nor NeoForge's constructor calls). Null when it takes them
	 * all, or on Fabric's Mixin.
	 */
	private String constructorPointRejected(AnnotationNode injector, List<MethodNode> matched, Context ctx) {
		if (constructorInjects == ConstructorInjects.AFTER_DELEGATE || !injector.desc.equals(MixinNames.INJECT)
				|| matched.stream().noneMatch(m -> m.name.equals("<init>"))) return null;
		List<AnnotationNode> slices = Annotations.list(Annotations.value(injector, "slice"));
		for (AnnotationNode at : Annotations.list(Annotations.value(injector, "at"))) {
			String point = Annotations.value(at, "value") instanceof String v ? v.toUpperCase(Locale.ROOT) : "";
			if (ConstructorRepairs.RETURN_POINTS.contains(point)) continue;
			if (constructorInjects == ConstructorInjects.UNSAFE_POINTS && Boolean.TRUE.equals(Annotations.value(at, "unsafe"))) continue;
			if (constructorInjects == ConstructorInjects.RETURNS_ONLY && point.equals(ConstructorPoint.AT)) continue;
			if (findsNothing(at, point, slices, matched, ctx)) continue;
			return point;
		}
		return null;
	}

	/** Whether a call, field or construction point finds no instruction in any of the constructors among {@code methods}. */
	private static boolean findsNothing(AnnotationNode at, String point, List<AnnotationNode> slices, List<MethodNode> methods, Context ctx) {
		if (!List.of("INVOKE", "INVOKE_ASSIGN", "INVOKE_STRING", "FIELD", "NEW").contains(point) || !(Annotations.value(at, "target") instanceof String raw)) {
			return false;
		}
		AnnotationNode slice = InjectionPoints.sliceFor(at, slices);
		for (MethodNode m : methods) {
			if (!m.name.equals("<init>")) continue;
			Range range = slice == null ? Range.ALL : InjectionPoints.sliceRange(slice, m, ctx);
			if (InjectionPoints.evaluate(point, ctx.resolve(raw), Annotations.value(at, "ordinal") instanceof Integer n ? n : -1,
					Annotations.value(at, "opcode") instanceof Integer n ? n : -1, range, m) != Verdict.MISSING) return false;
		}
		return true;
	}

	/**
	 * Whether nothing outside a mixin can call into what it adds to its target, so the mod's own code doesn't depend on
	 * it applying: it adds no interface (the mod's classes cast targets to those) and has no accessor or invoker. An enum
	 * mixin (its constants) never is; a mixin that is itself an interface only when it has no abstract method (its
	 * accessors, invokers and shadows are), as owo's handlers into DataFixerUpper's {@code DataResult}.
	 */
	static boolean selfContained(ClassNode mixin) {
		if ((mixin.access & Opcodes.ACC_ENUM) != 0 || !mixin.interfaces.isEmpty()) return false;
		boolean itf = (mixin.access & Opcodes.ACC_INTERFACE) != 0;
		for (MethodNode method : mixin.methods) {
			if (Annotations.find(method, MixinNames.ACCESSOR) != null || Annotations.find(method, MixinNames.INVOKER) != null) return false;
			if (itf && (method.access & Opcodes.ACC_ABSTRACT) != 0) return false;
		}
		return true;
	}

	/**
	 * Whether a mixin adds fields to its target (any but its {@code @Shadow}s and the compiler's synthetic ones): state its
	 * injectors may share.
	 */
	static boolean addsFields(ClassNode mixin) {
		for (FieldNode field : mixin.fields) {
			if ((field.access & Opcodes.ACC_SYNTHETIC) == 0 && Annotations.find(field, MixinNames.SHADOW) == null) return true;
		}
		return false;
	}

	/**
	 * The handlers (name and descriptor) of a mixin that use none of its own fields and call none of its own methods
	 * (LEAVE-3). When the mixin adds an interface or accessors, which the mod's code uses, such a handler failing is left
	 * out alone: the interface and the mixin's other members still apply, and nothing the handler does is kept for them.
	 * owo-lib's {@code GuiRendererMixin}, which adds an interface, hooks a field read NeoForge's {@code GuiRenderer.close}
	 * doesn't make, only to keep its own renderer from closing shared ones.
	 */
	static Set<String> statelessHandlers(ClassNode mixin) {
		if (mixin == null) return Set.of();
		Set<String> own = new HashSet<>();
		for (FieldNode field : mixin.fields) {
			if (Annotations.find(field, MixinNames.SHADOW) == null) own.add(field.name + ":" + field.desc);
		}
		for (MethodNode method : mixin.methods) {
			if (Annotations.find(method, MixinNames.SHADOW) == null) own.add(method.name + method.desc);
		}
		Set<String> stateless = new HashSet<>();
		for (MethodNode method : mixin.methods) {
			if (method.instructions == null || method.instructions.size() == 0) continue; // no code to judge
			boolean usesOwn = false;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode field && field.owner.equals(mixin.name) && own.contains(field.name + ":" + field.desc)
						|| insn instanceof MethodInsnNode call && call.owner.equals(mixin.name) && own.contains(call.name + call.desc)
						|| insn instanceof InvokeDynamicInsnNode indy && List.of(indy.bsmArgs).stream()
								.anyMatch(arg -> arg instanceof Handle handle && handle.getOwner().equals(mixin.name))) {
					usesOwn = true;
					break;
				}
			}
			if (!usesOwn) stateless.add(method.name + method.desc);
		}
		return stateless;
	}

	/**
	 * The handlers (name and descriptor) of a mixin that keep no state with its other injectors: none of the fields they
	 * use, themselves or through the mixin's own methods, is used by another injector's handler. A private field only the
	 * mixin's constructors and static initialiser write is no state between them where what it holds can't change: a
	 * primitive or a string, set as the target is made, wherever the others inject, or a game object the game itself holds
	 * in a static field ({@link #theGames}), which each handler reaches anyway (FancyMenu's mouse hooks read the client they
	 * keep in a final field, {@code Minecraft.getInstance()}; LAMBDA-14). Any other object may hold the mixin's state: one
	 * the mixin makes ({@code new BlockPos.MutableBlockPos()}, a {@code ThreadLocal}, owo-lib's of the key modifiers, which
	 * one hook sets for another) or the game makes for it ({@code NonNullList.create()}).
	 *
	 * @param game the game's classes by internal name, to read a static getter's code ({@link #theGames}); null for none
	 */
	static Set<String> independentHandlers(ClassNode mixin, Function<String, ClassNode> game) {
		if (mixin == null) return Set.of();
		Set<String> written = new HashSet<>();
		for (MethodNode method : mixin.methods) {
			if (method.instructions == null || method.name.equals("<init>") || method.name.equals("<clinit>")) continue;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode field && field.owner.equals(mixin.name)
						&& (field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC)) {
					written.add(field.name + ":" + field.desc);
				} else if (insn instanceof InvokeDynamicInsnNode indy) {
					for (Object arg : indy.bsmArgs) {
						if (arg instanceof Handle handle && handle.getOwner().equals(mixin.name)) written.add(handle.getName() + ":" + handle.getDesc());
					}
				}
			}
		}
		Set<String> ownFields = new HashSet<>();
		for (FieldNode field : mixin.fields) {
			if (Annotations.find(field, MixinNames.SHADOW) == null && (written.contains(field.name + ":" + field.desc) || !constant(mixin, field, game))) {
				ownFields.add(field.name + ":" + field.desc);
			}
		}
		Map<String, MethodNode> ownMethods = new HashMap<>();
		for (MethodNode method : mixin.methods) {
			if (Annotations.find(method, MixinNames.SHADOW) == null) ownMethods.put(method.name + method.desc, method);
		}
		Map<MethodNode, Set<String>> used = new LinkedHashMap<>();
		for (MethodNode method : mixin.methods) {
			if (Annotations.all(method).stream().anyMatch(a -> PreflightAsm.isInjector(a.desc))) {
				used.put(method, fieldsUsed(mixin, method, ownFields, ownMethods, new HashSet<>()));
			}
		}
		Set<String> independent = new HashSet<>();
		used.forEach((handler, fields) -> {
			if (handler.instructions == null || handler.instructions.size() == 0) return; // no code to judge
			if (used.entrySet().stream().noneMatch(other -> other.getKey() != handler && !Collections.disjoint(fields, other.getValue()))) {
				independent.add(handler.name + handler.desc);
			}
		});
		return independent;
	}

	/**
	 * Whether a private field of a mixin, which only its constructors and static initialiser write, holds a value that can't
	 * keep the mixin's state: a primitive, a string, or a game class's object each write takes from the game, the object the
	 * game holds ({@link #theGames}) or null, pushed right before the write, with no way into the code between them (a
	 * condition's other branch, {@code cond ? new MutableBlockPos() : null}, joins there).
	 */
	private static boolean constant(ClassNode mixin, FieldNode field, Function<String, ClassNode> game) {
		if ((field.access & Opcodes.ACC_PRIVATE) == 0) return false;
		Type type = Type.getType(field.desc);
		if (type.getSort() < Type.ARRAY || type.getDescriptor().equals("Ljava/lang/String;")) return true;
		if (type.getSort() != Type.OBJECT || !PreflightAsm.isGameClass(type.getInternalName())) return false;
		boolean any = false;
		for (MethodNode method : mixin.methods) {
			if (method.instructions == null || !method.name.equals("<init>") && !method.name.equals("<clinit>")) continue;
			Set<LabelNode> entered = null;
			for (AbstractInsnNode insn : method.instructions) {
				if (!(insn instanceof FieldInsnNode put) || put.getOpcode() != Opcodes.PUTFIELD && put.getOpcode() != Opcodes.PUTSTATIC
						|| !put.owner.equals(mixin.name) || !put.name.equals(field.name) || !put.desc.equals(field.desc)) continue;
				if (entered == null) entered = PreflightAsm.jumpTargets(method);
				AbstractInsnNode value = put.getPrevious();
				while (value != null && value.getOpcode() < 0) {
					if (value instanceof LabelNode label && entered.contains(label) || value instanceof FrameNode) return false;
					value = value.getPrevious();
				}
				if (value == null || value.getOpcode() != Opcodes.ACONST_NULL && !theGames(value, game)) return false;
				any = true;
			}
		}
		return any;
	}

	/**
	 * Whether an instruction pushes an object the game holds in a static field: a read of a game class's static field, or a
	 * call of a game class's static method without arguments whose code only returns one (a singleton's getter, as
	 * {@code Minecraft.getInstance()}). A method making a new object ({@code NonNullList.create()}) is none.
	 */
	private static boolean theGames(AbstractInsnNode insn, Function<String, ClassNode> game) {
		if (insn instanceof FieldInsnNode read) return read.getOpcode() == Opcodes.GETSTATIC && PreflightAsm.isGameClass(read.owner);
		if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC || !PreflightAsm.isGameClass(call.owner)
				|| Type.getArgumentTypes(call.desc).length > 0 || game == null) return false;
		ClassNode owner = game.apply(call.owner);
		MethodNode getter = owner == null ? null : PreflightAsm.declared(owner, call.name, call.desc);
		if (getter == null || getter.instructions == null) return false;
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode each : getter.instructions) {
			if (each.getOpcode() >= 0) code.add(each);
		}
		return code.size() == 2 && code.get(0) instanceof FieldInsnNode held && held.getOpcode() == Opcodes.GETSTATIC
				&& PreflightAsm.isGameClass(held.owner) && code.get(1).getOpcode() == Opcodes.ARETURN;
	}

	/**
	 * The locals each injector handler of a mixin shares with others through MixinExtras' {@code @Share} (SHARE-1), by
	 * handler (name and descriptor), each as its namespace and name; handlers sharing none are absent.
	 */
	static Map<String, Set<String>> shares(ClassNode mixin) {
		Map<String, Set<String>> shares = new TreeMap<>();
		if (mixin == null) return shares;
		for (MethodNode method : mixin.methods) {
			Set<String> keys = new TreeSet<>();
			for (int i = 0; i < Type.getArgumentTypes(method.desc).length; i++) {
				for (AnnotationNode ann : Annotations.ofParameter(method, i)) {
					if (ann.desc.equals(MixinNames.SHARE) && Annotations.value(ann, "value") instanceof String name) {
						keys.add((Annotations.value(ann, "namespace") instanceof String namespace ? namespace : "") + ":" + name);
					}
				}
			}
			if (!keys.isEmpty()) shares.put(method.name + method.desc, keys);
		}
		return shares;
	}

	/**
	 * The injectors sharing a local ({@code @Share}) with those of this mixin left out by the findings from {@code from}
	 * on, left out with them (SHARE-1), unless the whole mixin is: one left alone would read the shared value without the
	 * other's writing it, which Mixin's own skipping of an injector never does to a required one. Balm's crop growth hooks
	 * on Forge 61: the first captures the block state below into a shared local, which pre-flight left out where Forge's
	 * build has no such state (CORPUS-54), and the second, reading it, then failed its own injection check (Forge's build
	 * has no second float where it applies) and stopped the corpus client (extended run 41569829683).
	 */
	static void leaveOutSharers(List<PreflightFinding> out, int from, String configName, String mixinDotted, Map<String, Set<String>> shares) {
		if (shares.size() < 2) return;
		Set<String> leftOut = new LinkedHashSet<>();
		for (PreflightFinding f : out.subList(from, out.size())) {
			if (f.severity() != Severity.LEFT_OUT || !mixinDotted.equals(f.mixin())) continue;
			if (f.handler() == null) return;
			leftOut.add(f.handler());
		}
		ArrayDeque<String> next = new ArrayDeque<>(leftOut);
		while (!next.isEmpty()) {
			String with = next.pop();
			Set<String> keys = shares.get(with);
			if (keys == null) continue;
			shares.forEach((other, theirs) -> {
				if (leftOut.contains(other) || Collections.disjoint(keys, theirs)) return;
				leftOut.add(other);
				next.add(other);
				List<String> names = theirs.stream().filter(keys::contains).map(k -> k.substring(k.indexOf(':') + 1)).toList();
				out.add(new PreflightFinding(Severity.LEFT_OUT, configName, mixinDotted, "The injector of " + other + " goes with that of " + with
						+ ", which can't apply: they share the " + (names.size() == 1 ? "local " : "locals ") + String.join(", ", names)
						+ " (@Share), which it would read without the other's value", "", other));
			});
		}
	}

	/**
	 * A handler sharing locals through MixinExtras' {@code @Share}, as SHARE-2 reads it across the mod's configs: where it
	 * is (its config and mixin), the mixin's targets and the methods its injector selects there (MixinExtras keeps a
	 * local for each target method), and, by local ({@code namespace:name}), whether its code may read it and may set it.
	 */
	private record Sharer(String config, String mixin, String handler, List<String> targets, List<MemberRef> methods, Map<String, Use> keys) {
		/** Whether the two inject into a method in common, or it can't be told. */
		boolean meets(Sharer other) {
			if (!targets.isEmpty() && !other.targets.isEmpty() && Collections.disjoint(targets, other.targets)) return false;
			if (methods.isEmpty() || other.methods.isEmpty()) return true;
			for (MemberRef a : methods) {
				for (MemberRef b : other.methods) {
					if (a.fuzzy() || b.fuzzy() || a.name() == null || b.name() == null
							|| a.name().equals(b.name()) && (a.desc() == null || b.desc() == null || a.desc().equals(b.desc()))) return true;
				}
			}
			return false;
		}
	}

	/** How a handler's code uses a shared local: whether it may read it and may set it (both where it can't tell). */
	private record Use(boolean reads, boolean sets) {
		static final Use BOTH = new Use(true, true);

		Use or(Use other) {
			return new Use(reads || other.reads, sets || other.sets);
		}
	}

	/** The handlers of the mod's configs checked so far that share locals, those left out, and those of mixins skipped (SHARE-2). */
	private final List<Sharer> sharers = new ArrayList<>();
	private final Set<Sharer> goneSharers = new HashSet<>();
	private final Set<Sharer> skippedSharers = new HashSet<>();

	/**
	 * The mixin's handlers sharing locals ({@link #shares}), as {@link Sharer}s; none for a mixin not read, or sharing none
	 * with a namespace: SHARE-2 reaches a mixin only through a namespaced local, and SHARE-1 takes the others' sharers.
	 */
	private List<Sharer> sharers(String configName, String internal, ClassNode node, Refmap refmap) {
		Map<String, Set<String>> shares = shares(node);
		if (shares.values().stream().allMatch(keys -> keys.stream().allMatch(k -> k.startsWith(":")))) return List.of();
		ClassNode code = modClasses.readNode(internal, ClassReader.SKIP_FRAMES);
		List<String> targets = InstalledClasses.mixinTargets(node);
		List<Sharer> found = new ArrayList<>();
		for (MethodNode handler : node.methods) {
			if (!shares.containsKey(handler.name + handler.desc)) continue;
			List<MemberRef> methods = new ArrayList<>();
			for (AnnotationNode ann : Annotations.all(handler)) {
				if (!PreflightAsm.isInjector(ann.desc)) continue;
				Object selectors = Annotations.value(ann, "method");
				for (Object o : selectors instanceof List<?> list ? list : selectors == null ? List.of() : List.of(selectors)) {
					methods.add(o instanceof String selector ? MemberRef.parse(refmap.resolve(internal, selector)) : new MemberRef(null, null, null, true));
				}
				if (Annotations.value(ann, "target") instanceof List<?> descs && !descs.isEmpty()) methods.add(new MemberRef(null, null, null, true));
			}
			MethodNode body = code == null ? null : PreflightAsm.declared(code, handler.name, handler.desc);
			Map<String, Use> keys = new TreeMap<>();
			Type[] params = Type.getArgumentTypes(handler.desc);
			int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
			for (int i = 0; i < params.length; slot += params[i].getSize(), i++) {
				for (AnnotationNode ann : Annotations.ofParameter(handler, i)) {
					if (!ann.desc.equals(MixinNames.SHARE) || !(Annotations.value(ann, "value") instanceof String name)) continue;
					String key = (Annotations.value(ann, "namespace") instanceof String namespace ? namespace : "") + ":" + name;
					keys.merge(key, use(body, slot), Use::or);
				}
			}
			found.add(new Sharer(configName, internal.replace('/', '.'), handler.name + handler.desc, targets, methods, keys));
		}
		return found;
	}

	/**
	 * How the code uses the local reference in {@code slot}, each load of it followed on the stack ({@link #useOf}): it
	 * reads it where it calls the reference's {@code get}, and sets it where it calls the reference's {@code set}; where it
	 * stores the reference in its slot, or the code can't be read, it may do both.
	 */
	private static Use use(MethodNode body, int slot) {
		if (body == null || body.instructions == null || body.instructions.size() == 0) return Use.BOTH;
		Use use = new Use(false, false);
		for (AbstractInsnNode insn : body.instructions) {
			if (!(insn instanceof VarInsnNode local) || local.var != slot) continue;
			Use one = local.getOpcode() == Opcodes.ALOAD ? useOf(body, local) : null;
			if (one == null) return Use.BOTH;
			use = use.or(one);
		}
		return use;
	}

	/**
	 * What the code does with the reference {@code load} pushes, followed on the stack and through the locals it is stored
	 * in, as {@link #setsValue} follows a value: calls of its {@code get} and {@code set} with it as their receiver, and a
	 * test or a pop of it; null where anything else takes it (an argument, a field, an array, a return: it may be read or
	 * set elsewhere) or the code past a jump keeps it.
	 */
	private static Use useOf(MethodNode body, VarInsnNode load) {
		Object ref = new Object();
		AnalyzerAdapter flow = new AnalyzerAdapter("", Opcodes.ACC_STATIC, body.name, "()V", null);
		for (int i = 0; i < body.maxLocals; i++) flow.locals.add(Opcodes.TOP);
		for (int i = 0; i < body.maxStack; i++) flow.stack.add(Opcodes.TOP);
		flow.stack.add(ref);
		boolean reads = false, sets = false;
		try {
			for (AbstractInsnNode insn = load.getNext(); insn != null; insn = insn.getNext()) {
				if (insn instanceof FrameNode) continue;
				int before = held(flow, ref), op = insn.getOpcode();
				boolean own = false;
				if (insn instanceof MethodInsnNode call && localRef(call.owner) && (call.name.equals("get") || call.name.equals("set"))) {
					int receiver = flow.stack.size() - (Type.getArgumentsAndReturnSizes(call.desc) >> 2);
					if (receiver >= 0 && flow.stack.get(receiver) == ref) {
						if (flow.stack.subList(receiver + 1, flow.stack.size()).contains(ref)) return null;
						own = true;
						reads |= call.name.equals("get");
						sets |= call.name.equals("set");
					}
				}
				insn.accept(flow);
				int after = flow.stack == null ? 0 : held(flow, ref);
				if (after < before && !own && op != Opcodes.POP && op != Opcodes.POP2 && op != Opcodes.IFNULL && op != Opcodes.IFNONNULL
						&& op != Opcodes.IF_ACMPEQ && op != Opcodes.IF_ACMPNE) return null;
				if (after == 0) return new Use(reads, sets);
				if (flow.stack == null) return null;
			}
		} catch (RuntimeException e) {
			// Code the walk doesn't follow (a subroutine).
		}
		return null;
	}

	/** How many places of the stack and the locals hold {@code value}. */
	private static int held(AnalyzerAdapter flow, Object value) {
		int n = 0;
		for (Object v : flow.stack) if (v == value) n++;
		for (Object v : flow.locals) if (v == value) n++;
		return n;
	}

	private static boolean localRef(String owner) {
		return owner.startsWith("com/llamalad7/mixinextras/sugar/ref/Local");
	}

	/**
	 * SHARE-1 across mixins (SHARE-2): a local MixinExtras' {@code @Share} names with a namespace is one for the injectors of
	 * every mixin naming it there, in each target method. So an injector left out, or one of a mixin left out (skipped, or
	 * by an earlier config of the mod), takes with it those of the mod's other mixins, in any of its configs, that inject
	 * into the same method and may read a namespaced local it may set, and in turn the injectors of their mixins that may
	 * read what they may set (any local), until none is left. One only reading a local takes nothing with it: the others
	 * set it as before. Apoli's {@code ServerPlayerInteractionManagerMixin} reads the block a player breaks from
	 * {@code breakingBlock}, and whether the harvest check was changed from {@code modifiedHarvest} (namespace
	 * {@code apoli}), which its {@code ModifyHarvestPowerTypeMixin$HarvestabilityProxy} keeps with its harvest hook, left
	 * out where the platform asks its own harvest check: once SEAM-3 let the first mixin's hook of the removal apply, its
	 * block-break action would have read no block. The injectors taken from a config checked before are left out from
	 * this config's findings (named with theirs).
	 */
	void leaveOutNamespacedSharers(List<PreflightFinding> out, List<Sharer> checked, List<Sharer> skipped) {
		sharers.addAll(checked);
		sharers.addAll(skipped);
		skippedSharers.addAll(skipped);
		if (sharers.stream().noneMatch(s -> s.keys().keySet().stream().anyMatch(k -> !k.startsWith(":")))) {
			goneSharers.addAll(skipped);
			return;
		}
		// The mod's injectors left out so far, this config's among them: earlier configs' meet this one's anew.
		Set<String> gone = new HashSet<>(leftOutHandlers);
		for (PreflightFinding f : out) {
			if (f.severity() == Severity.LEFT_OUT && f.mixin() != null) gone.add(handlerKey(f.mixin(), f.handler()));
		}
		for (Sharer s : checked) {
			if (leftOut(gone, s.mixin(), s.handler())) goneSharers.add(s);
		}
		goneSharers.addAll(skipped);
		goWith(out, goneSharers);
	}

	/** SHARE-2's walk from the injectors {@code from}, gone: those reading what they may set go, and in turn theirs. */
	private void goWith(List<PreflightFinding> out, Collection<Sharer> from) {
		ArrayDeque<Sharer> next = new ArrayDeque<>(from);
		while (!next.isEmpty()) {
			Sharer with = next.pop();
			for (Sharer other : sharers) {
				if (goneSharers.contains(other)) continue;
				boolean same = other.mixin().equals(with.mixin());
				List<String> common = with.keys().entrySet().stream().filter(e -> e.getValue().sets() && (same || !e.getKey().startsWith(":")))
						.map(Map.Entry::getKey).filter(k -> other.keys().containsKey(k) && other.keys().get(k).reads()).toList();
				if (common.isEmpty() || !with.meets(other)) continue;
				goneSharers.add(other);
				next.add(other);
				List<String> names = common.stream().map(k -> k.substring(k.indexOf(':') + 1) + (k.startsWith(":") ? "" : " (namespace " + k.substring(0, k.indexOf(':')) + ")")).toList();
				out.add(new PreflightFinding(Severity.LEFT_OUT, other.config(), other.mixin(), "The injector of " + other.handler() + " goes with that of "
						+ (same ? "" : with.mixin() + ".") + with.handler() + ", which " + (skippedSharers.contains(with) ? "is left out" : "can't apply") + ": they share the "
						+ (names.size() == 1 ? "local " : "locals ") + String.join(", ", names) + " (@Share), which it would read without the other's value", "",
						other.handler()));
			}
		}
	}

	/**
	 * The static {@code ThreadLocal} fields of the mod's other classes through which the injector handlers of a mixin hand
	 * state to each other (ITEM-2): by handler (name and descriptor), the fields (owner and name, dotted) it uses, itself,
	 * through the mixin's own methods or through the mod's static methods (two calls deep), that another handler uses too
	 * and one of them stores ({@code set}, {@code remove}, or the field replaced). Fabric API's {@code RecipeMixin} stores
	 * each stack's remainder, captured before one call of {@code Recipe.getRemainingItems}, in
	 * {@code RecipeRemainderHandler.REMAINDER_STACK}, which its redirects of the method's other calls read. Handlers that
	 * only read one, a context the mod's other code sets, hand each other nothing (Fabric API 0.116's
	 * {@code FluidRendererMixin}, whose hooks read the fluid render handler {@code FluidRenderingImpl} sets; Carpet's fill
	 * flag), nor do a static field of another type (a config's, a logger) or one only a handler uses.
	 */
	Map<String, Set<String>> threadLocalShares(ClassNode mixin, Map<String, Optional<ClassNode>> modClassCache) {
		Map<String, Set<String>> shares = new TreeMap<>();
		if (mixin == null) return shares;
		Map<String, MethodNode> own = new HashMap<>();
		for (MethodNode method : mixin.methods) own.put(method.name + method.desc, method);
		Map<String, Map<String, Boolean>> uses = new TreeMap<>();
		for (MethodNode method : mixin.methods) {
			if (Annotations.all(method).stream().noneMatch(a -> PreflightAsm.isInjector(a.desc))) continue;
			Map<String, Boolean> found = new TreeMap<>();
			threadLocalsUsed(mixin.name, own, method, 0, found, new HashSet<>(), modClassCache);
			if (!found.isEmpty()) uses.put(method.name + method.desc, found);
		}
		Map<String, Integer> users = new HashMap<>();
		Set<String> stored = new HashSet<>();
		uses.values().forEach(fields -> fields.forEach((f, written) -> {
			users.merge(f, 1, Integer::sum);
			if (written) stored.add(f);
		}));
		uses.forEach((handler, fields) -> {
			Set<String> shared = new TreeSet<>(fields.keySet());
			shared.removeIf(f -> users.get(f) < 2 || !stored.contains(f));
			if (!shared.isEmpty()) shares.put(handler, shared);
		});
		return shares;
	}

	/** {@link #threadLocalShares}' walk: each field the method uses, and whether it stores it. */
	private void threadLocalsUsed(String mixin, Map<String, MethodNode> own, MethodNode method, int depth, Map<String, Boolean> found,
			Set<MethodNode> seen, Map<String, Optional<ClassNode>> modClassCache) {
		if (!seen.add(method) || method.instructions == null) return;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode field && (field.getOpcode() == Opcodes.GETSTATIC || field.getOpcode() == Opcodes.PUTSTATIC)
					&& !field.owner.equals(mixin) && threadLocal(Type.getType(field.desc), modClassCache) && modClass(field.owner, modClassCache) != null) {
				boolean stores = field.getOpcode() == Opcodes.PUTSTATIC || setsValue(method, field);
				found.merge(field.owner.replace('/', '.') + "." + field.name, stores, Boolean::logicalOr);
			} else if (insn instanceof MethodInsnNode call && call.owner.equals(mixin)) {
				MethodNode callee = own.get(call.name + call.desc);
				if (callee != null) threadLocalsUsed(mixin, own, callee, depth, found, seen, modClassCache);
			} else if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC && depth < 2) {
				ClassNode owner = modClass(call.owner, modClassCache);
				MethodNode callee = owner == null ? null : PreflightAsm.declared(owner, call.name, call.desc);
				if (callee != null) threadLocalsUsed(mixin, own, callee, depth + 1, found, seen, modClassCache);
			} else if (insn instanceof InvokeDynamicInsnNode indy) {
				for (Object arg : indy.bsmArgs) {
					MethodNode lambda = arg instanceof Handle handle && handle.getOwner().equals(mixin) ? own.get(handle.getName() + handle.getDesc()) : null;
					if (lambda != null) threadLocalsUsed(mixin, own, lambda, depth, found, seen, modClassCache);
				}
			}
		}
	}

	/**
	 * Whether the {@code ThreadLocal} a field read pushes has its value set or removed in the code that runs on from the
	 * read: the read's value, followed on the stack and through the locals (as a value no other is), is the receiver of a
	 * {@code set} or {@code remove} call before the code jumps away, returns or drops it. What the code before the read
	 * left in the locals and on the stack is unknown, and stays apart from it.
	 */
	private static boolean setsValue(MethodNode method, FieldInsnNode read) {
		Object value = new Object();
		AnalyzerAdapter flow = new AnalyzerAdapter("", Opcodes.ACC_STATIC, method.name, "()V", null);
		for (int i = 0; i < method.maxLocals; i++) flow.locals.add(Opcodes.TOP);
		for (int i = 0; i < method.maxStack; i++) flow.stack.add(Opcodes.TOP);
		flow.stack.add(value);
		try {
			for (AbstractInsnNode insn = read.getNext(); insn != null; insn = insn.getNext()) {
				if (insn instanceof FrameNode) continue;
				if (insn instanceof MethodInsnNode call && call.getOpcode() != Opcodes.INVOKESTATIC && (call.name.equals("set") || call.name.equals("remove"))) {
					int receiver = flow.stack.size() - (Type.getArgumentsAndReturnSizes(call.desc) >> 2);
					if (receiver >= 0 && flow.stack.get(receiver) == value) return true;
				}
				insn.accept(flow);
				if (flow.stack == null || !flow.stack.contains(value) && !flow.locals.contains(value)) return false;
			}
		} catch (RuntimeException e) {
			// Code the walk doesn't follow (a subroutine).
		}
		return false;
	}

	/** Whether a type is {@code ThreadLocal}, {@code InheritableThreadLocal} or a class of the mod extending one. */
	private boolean threadLocal(Type type, Map<String, Optional<ClassNode>> modClassCache) {
		String name = type.getSort() == Type.OBJECT ? type.getInternalName() : null;
		for (int i = 0; name != null && i < 5; i++) {
			if (name.equals("java/lang/ThreadLocal") || name.equals("java/lang/InheritableThreadLocal")) return true;
			if (name.startsWith("java/")) return false;
			ClassNode node = modClass(name, modClassCache);
			name = node == null ? null : node.superName;
		}
		return false;
	}

	/** A class of the mod, with its code (parsed once per config), or null. */
	private ClassNode modClass(String name, Map<String, Optional<ClassNode>> modClassCache) {
		return modClassCache.computeIfAbsent(name, n -> Optional.ofNullable(modClasses.readNode(n, ClassReader.SKIP_FRAMES))).orElse(null);
	}

	/**
	 * Injectors of one mixin that keep state together: the handlers (name and descriptor) and the mixin's own fields
	 * (name and descriptor) they share.
	 */
	record StateGroup(Set<String> handlers, Set<String> fields) {
	}

	/**
	 * For a self-contained mixin that adds fields (STATE-1): each injector's handler (name and descriptor) with the group of
	 * injectors keeping state together with it, joined by the mixin's own fields they use, themselves or through the
	 * mixin's methods they call, itself among them. A handler failing goes with its group; the mixin's other injectors share
	 * none of that state and stay. A handler that isn't in the map takes the whole mixin with it: its group shares a field
	 * with code that runs without an injector (an {@code @Overwrite}, a method the target or a subclass may call, a field
	 * other than a private one, which another mixin into the target may shadow), or the mixin has code pre-flight can't
	 * follow (a handler without code, a class nested in the mixin).
	 * <p>
	 * Fabric API's {@code FluidRendererMixin} on NeoForge 1.21.1: of its hooks into {@code tesselate}, which NeoForge's
	 * patches rewrote, two share a {@code ThreadLocal}, and the rest nothing; its hooks at the start of {@code tesselate}
	 * and at the end of the sprite reload share nothing either. Leaving the whole mixin out lost the reload's hook, which
	 * hands the water and lava sprites to Fabric API's fluid handlers, and Sodium's Fabric build crashed on the water
	 * handler's missing sprite.
	 */
	static Map<String, StateGroup> stateGroups(ClassNode mixin) {
		if (mixin == null) return Map.of();
		for (InnerClassNode inner : mixin.innerClasses) {
			if (inner.name.startsWith(mixin.name + "$")) return Map.of();
		}
		Set<String> ownFields = new HashSet<>();
		Set<String> outside = new HashSet<>(); // the fields code other than the injectors may use
		for (FieldNode field : mixin.fields) {
			if (Annotations.find(field, MixinNames.SHADOW) != null) continue;
			ownFields.add(field.name + ":" + field.desc);
			if ((field.access & Opcodes.ACC_PRIVATE) == 0) outside.add(field.name + ":" + field.desc);
		}
		Map<String, MethodNode> ownMethods = new HashMap<>();
		for (MethodNode method : mixin.methods) {
			if (Annotations.find(method, MixinNames.SHADOW) == null) ownMethods.put(method.name + method.desc, method);
		}
		Set<String> called = new HashSet<>(); // the mixin's methods its other methods call or refer to
		for (MethodNode method : ownMethods.values()) {
			if (method.instructions == null) continue;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call && call.owner.equals(mixin.name) && !(call.name + call.desc).equals(method.name + method.desc)) {
					called.add(call.name + call.desc);
				} else if (insn instanceof InvokeDynamicInsnNode indy) {
					for (Object arg : indy.bsmArgs) {
						if (arg instanceof Handle handle && handle.getOwner().equals(mixin.name)) called.add(handle.getName() + handle.getDesc());
					}
				}
			}
		}
		Map<String, Set<String>> used = new LinkedHashMap<>();
		for (MethodNode method : mixin.methods) {
			String key = method.name + method.desc;
			if (!ownMethods.containsKey(key) || method.name.equals("<init>") || method.name.equals("<clinit>")) continue;
			if (Annotations.all(method).stream().anyMatch(a -> PreflightAsm.isInjector(a.desc))) {
				if (method.instructions == null || method.instructions.size() == 0) return Map.of(); // no code to judge
				used.put(key, fieldsUsed(mixin, method, ownFields, ownMethods, new HashSet<>()));
			} else if ((method.access & Opcodes.ACC_PRIVATE) == 0 || !called.contains(key) || Annotations.find(method, MixinNames.OVERWRITE) != null
					|| Annotations.find(method, MixinNames.INTRINSIC) != null) {
				outside.addAll(fieldsUsed(mixin, method, ownFields, ownMethods, new HashSet<>()));
			}
		}
		Map<String, StateGroup> groups = new HashMap<>();
		Set<String> grouped = new HashSet<>();
		for (String handler : used.keySet()) {
			if (grouped.contains(handler)) continue;
			Set<String> members = new TreeSet<>();
			Set<String> fields = new TreeSet<>();
			ArrayDeque<String> next = new ArrayDeque<>(List.of(handler));
			while (!next.isEmpty()) {
				String member = next.pop();
				if (!members.add(member)) continue;
				fields.addAll(used.get(member));
				used.forEach((other, theirs) -> {
					if (!members.contains(other) && !Collections.disjoint(theirs, used.get(member))) next.push(other);
				});
			}
			grouped.addAll(members);
			if (!Collections.disjoint(fields, outside)) continue;
			StateGroup group = new StateGroup(Collections.unmodifiableSet(members), Collections.unmodifiableSet(fields));
			for (String member : members) groups.put(member, group);
		}
		return groups;
	}

	/** The mixin's own fields {@code method} uses, itself or through the mixin's own methods it calls or refers to. */
	private static Set<String> fieldsUsed(ClassNode mixin, MethodNode method, Set<String> ownFields, Map<String, MethodNode> ownMethods,
			Set<MethodNode> seen) {
		Set<String> fields = new HashSet<>();
		if (!seen.add(method) || method.instructions == null) return fields;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode field && field.owner.equals(mixin.name) && ownFields.contains(field.name + ":" + field.desc)) {
				fields.add(field.name + ":" + field.desc);
			} else if (insn instanceof MethodInsnNode call && call.owner.equals(mixin.name) && ownMethods.get(call.name + call.desc) != null) {
				fields.addAll(fieldsUsed(mixin, ownMethods.get(call.name + call.desc), ownFields, ownMethods, seen));
			} else if (insn instanceof InvokeDynamicInsnNode indy) {
				for (Object arg : indy.bsmArgs) {
					if (!(arg instanceof Handle handle) || !handle.getOwner().equals(mixin.name)) continue;
					if (ownFields.contains(handle.getName() + ":" + handle.getDesc())) fields.add(handle.getName() + ":" + handle.getDesc());
					MethodNode callee = ownMethods.get(handle.getName() + handle.getDesc());
					if (callee != null) {
						fields.addAll(fieldsUsed(mixin, callee, ownFields, ownMethods, seen));
					}
				}
			}
		}
		return fields;
	}

	/**
	 * @param selfContained see {@link #selfContained(ClassNode)}: a failure then leaves the failing injector, or the whole
	 *                      mixin, out instead of disabling the mod
	 * @param addsFields    see {@link #addsFields(ClassNode)}: a failing injector of a self-contained mixin then takes the
	 *                      injectors keeping state with it, or the whole mixin, with it
	 * @param stateGroups   see {@link #stateGroups(ClassNode)}, for a self-contained mixin that adds fields
	 * @param stateless     see {@link #statelessHandlers(ClassNode)}, for a mixin that isn't self-contained
	 * @param owner         the installed mod the target belongs to, or {@code null} for a game class
	 * @param rejected      where the mixin goes (dotted) when a problem of the whole mixin, in a config that isn't
	 *                      required, makes Mixin reject it as it applies ({@link #classLevel})
	 */
	record Context(String configName, String mixinDotted, MixinConfigFile config, Refmap refmap, boolean hasPlugin,
			boolean selfContained, boolean addsFields, Map<String, StateGroup> stateGroups, Set<String> stateless, List<PreflightFinding> out,
			String owner, String loader, Set<String> rejected) {
		String resolve(String selector) {
			return refmap.resolve(mixinDotted.replace('.', '/'), selector);
		}

		Context withOwner(String owner) {
			return new Context(configName, mixinDotted, config, refmap, hasPlugin, selfContained, addsFields, stateGroups, stateless, out, owner, loader, rejected);
		}

		/** What changed the target since the mod was built: the loader or this Minecraft version, or this version of the mod. */
		String changer(boolean sentenceStart) {
			if (owner == null) return loader + " or this Minecraft version";
			return (sentenceStart ? "This" : "this") + " version of " + owner;
		}

		/** Whose code the target is: the loader's (and Minecraft's), or the installed mod's. */
		String platform() {
			return owner == null ? loader : owner;
		}

		/**
		 * A problem that makes Mixin reject the whole mixin; fatal when the config is required, unless it can be left out.
		 * Where it isn't, Mixin goes on without the mixin, which is then as if left out ({@code rejected}).
		 */
		void classLevel(String message, String suggestion) {
			out.add(new PreflightFinding(config.required() ? fatal() : Severity.WARN, configName, mixinDotted, message, suggestion));
			if (!config.required()) rejected.add(mixinDotted);
		}

		/**
		 * A broken accessor or invoker. Mixin would reject the whole interface, and the mod's code, which casts to it,
		 * would then fail to load it; left out alone, the interface still applies and only a call to this method fails.
		 * Fatal where the config is required and has no plugin, as Mixin would stop the game.
		 */
		void accessorMember(MethodNode method, String message, String suggestion) {
			out.add(new PreflightFinding(config.required() && !hasPlugin ? Severity.FAIL : Severity.LEFT_OUT, configName, mixinDotted, message,
					suggestion, method.name + method.desc));
		}

		/**
		 * A mixin the mod's own code can't do without (the enum constants it adds, which the mod's classes read): fatal
		 * even where a plugin or an optional config would only leave it out, which would move the crash into the mod.
		 */
		void essential(String message, String suggestion) {
			out.add(new PreflightFinding(Severity.FAIL, configName, mixinDotted, message, suggestion));
		}

		/**
		 * An injector that can't apply. Where it is required: with a plugin, in a self-contained mixin that adds no
		 * fields, or with a handler that uses nothing of the mixin's own (LEAVE-3), only it is left out (as a plugin may
		 * do); in a self-contained mixin that adds fields, it is with the injectors keeping state with it (STATE-1), or the
		 * whole mixin is (no handler named) where pre-flight can't tell which they are; otherwise it is fatal.
		 */
		void injector(MethodNode handler, int require, String message, String suggestion) {
			String key = handler.name + handler.desc;
			Severity severity = require <= 0 ? Severity.WARN : stateless.contains(key) ? Severity.LEFT_OUT : fatal();
			boolean wholeMixin = severity == Severity.LEFT_OUT && !hasPlugin && addsFields && !stateGroups.containsKey(key);
			out.add(new PreflightFinding(severity, configName, mixinDotted, message, suggestion, wholeMixin ? null : key));
		}

		/**
		 * An {@code @Inject} capturing locals that Mixin skips at each of its points ({@link SkippedCaptures}, SEAM-2): noted,
		 * keyed by its handler, as Mixin skips it whatever pre-flight does. It isn't left out, so no grouping takes the
		 * injectors sharing state with it ({@link #leaveOutStateGroups} and the others leave out an injector's whole group, an
		 * alternative capture that applies among them); {@link #leaveOutReadersOfSkippedCaptures} takes only what reads what
		 * it alone stores.
		 */
		void skippedCapture(MethodNode handler, String message, String suggestion) {
			out.add(new PreflightFinding(Severity.INFO, configName, mixinDotted, message + SkippedCaptures.SKIPPED, suggestion, handler.name + handler.desc));
		}

		/**
		 * The injectors of this mixin left reading what only the captures Mixin skips (noted by the findings from
		 * {@code from} on, {@link #skippedCapture}) and the injectors left out store in the mixin's own fields
		 * ({@link SkippedCaptures#unsupplied}), left out alone (SEAM-2): Carpet's redirect of {@code addBlockLine}'s
		 * stickiness check, which reads the positions its capture there keeps, and nothing else of the mixin. They go only
		 * where STATE-1 could leave them out alone (their state no code but the mixin's injectors reaches,
		 * {@link #stateGroups}) and none shares a local ({@code @Share}) or a mod's {@code ThreadLocal} with an injector that
		 * stays; otherwise all stay, as before, and the report says so. Nothing goes with them in turn, and never the whole
		 * mixin: this makes no outcome worse than Mixin's skipping the capture did, but for the reads of state never stored.
		 *
		 * @param code         the mixin with its code, or null where it has none of its own state
		 * @param shares       {@link #shares}
		 * @param threadLocals {@link #threadLocalShares}, read only where a reader would go
		 */
		void leaveOutReadersOfSkippedCaptures(int from, ClassNode code, Map<String, Set<String>> shares, Supplier<Map<String, Set<String>>> threadLocals) {
			Set<String> skipped = new LinkedHashSet<>();
			Set<String> gone = new LinkedHashSet<>();
			for (PreflightFinding f : out.subList(from, out.size())) {
				if (!mixinDotted.equals(f.mixin())) continue;
				if (f.severity() == Severity.LEFT_OUT) {
					if (f.handler() == null) return;
					gone.add(f.handler());
				} else if (f.severity() == Severity.INFO && f.handler() != null && f.message().endsWith(SkippedCaptures.SKIPPED)) {
					skipped.add(f.handler());
				}
			}
			if (skipped.isEmpty() || code == null) return;
			gone.addAll(skipped);
			Map<String, SkippedCaptures.Unsupplied> left = SkippedCaptures.unsupplied(code, skipped, gone);
			if (left == null || left.isEmpty()) return;
			Set<String> going = new HashSet<>(gone);
			going.addAll(left.keySet());
			String stays = null;
			if (!left.keySet().stream().allMatch(stateGroups::containsKey)) {
				stays = "the state reaches code that isn't one of this mixin's injectors, or this mixin adds an interface or accessors the mod's code uses";
			} else if (left.keySet().stream().anyMatch(k -> sharesWith(shares, k, going))) {
				stays = "it shares a local (@Share) with an injector that stays";
			} else {
				Map<String, Set<String>> local = threadLocals.get();
				if (left.keySet().stream().anyMatch(k -> sharesWith(local, k, going))) stays = "it shares a ThreadLocal of the mod with an injector that stays";
			}
			for (Map.Entry<String, SkippedCaptures.Unsupplied> reader : left.entrySet()) {
				SkippedCaptures.Unsupplied why = reader.getValue();
				String what = "reads what only " + String.join(", ", why.writers()) + " stores, in this mixin's " + (why.fields().size() == 1 ? "field " : "fields ")
						+ String.join(", ", why.fields());
				if (stays == null) {
					out.add(new PreflightFinding(Severity.LEFT_OUT, configName, mixinDotted, "The injector of " + reader.getKey() + " goes with that of "
							+ String.join(", ", why.writers()) + ", which Mixin skips at each of its points or which can't apply: it " + what + " (SEAM-2)", "",
							reader.getKey()));
				} else {
					info("The injector of " + reader.getKey() + " " + what + ", which Mixin skips at each of its points or which can't apply; it stays, as it did"
							+ " before, as it can't be left out alone: " + stays + " (SEAM-2)");
				}
			}
		}

		/** Whether the handler shares one of its keys in {@code shares} with a handler not among {@code going}. */
		private static boolean sharesWith(Map<String, Set<String>> shares, String handler, Set<String> going) {
			Set<String> mine = shares.get(handler);
			return mine != null && shares.entrySet().stream().anyMatch(e -> !going.contains(e.getKey()) && !Collections.disjoint(mine, e.getValue()));
		}

		/**
		 * The injectors keeping state with those of this mixin left out by the findings from {@code from} on, left out with
		 * them (STATE-1), unless the whole mixin is.
		 */
		void leaveOutStateGroups(int from) {
			if (!addsFields || hasPlugin || stateGroups.isEmpty()) return;
			Set<String> failing = new LinkedHashSet<>();
			for (PreflightFinding f : out.subList(from, out.size())) {
				if (f.severity() != Severity.LEFT_OUT || !mixinDotted.equals(f.mixin())) continue;
				if (f.handler() == null) return;
				failing.add(f.handler());
			}
			Map<String, String> goWith = new LinkedHashMap<>();
			for (String handler : failing) {
				StateGroup group = stateGroups.get(handler);
				if (group == null) continue;
				for (String other : group.handlers()) {
					if (!failing.contains(other)) goWith.putIfAbsent(other, handler);
				}
			}
			goWith.forEach((other, with) -> {
				List<String> fields = stateGroups.get(with).fields().stream().map(f -> f.substring(0, f.indexOf(':'))).toList();
				out.add(new PreflightFinding(Severity.LEFT_OUT, configName, mixinDotted, "The injector of " + other + " goes with that of " + with
						+ ", which can't apply: they keep state together in this mixin's " + (fields.size() == 1 ? "field " : "fields ")
						+ String.join(", ", fields), "", other));
			});
		}

		/**
		 * The injectors sharing a {@code ThreadLocal} of the mod's ({@link #threadLocalShares}) with those of this mixin left
		 * out by the findings from {@code from} on, left out with them (ITEM-2), unless the whole mixin is: one left alone
		 * would read a value the other never stored, or store one nothing reads. Each goes as its own failure would leave
		 * it out ({@link #injector}, under its own {@code require}): alone, or with the whole mixin where STATE-1 can't leave
		 * it out alone. One whose failure would disable the mod stays, as it did before, the report saying so. The mixin's
		 * code is only read where one of its injectors was left out alone.
		 *
		 * @param mixin the mixin, its handlers' annotations
		 */
		void leaveOutThreadLocalSharers(int from, ClassNode mixin, Supplier<Map<String, Set<String>>> shares) {
			Set<String> leftOut = new LinkedHashSet<>();
			for (PreflightFinding f : out.subList(from, out.size())) {
				if (f.severity() != Severity.LEFT_OUT || !mixinDotted.equals(f.mixin())) continue;
				if (f.handler() == null) return;
				leftOut.add(f.handler());
			}
			if (leftOut.isEmpty()) return;
			Map<String, Set<String>> shared = shares.get();
			Set<String> kept = new HashSet<>();
			ArrayDeque<String> next = new ArrayDeque<>(leftOut);
			while (!next.isEmpty()) {
				String with = next.pop();
				Set<String> fields = shared.get(with);
				if (fields == null) continue;
				for (Map.Entry<String, Set<String>> other : shared.entrySet()) {
					String key = other.getKey();
					if (leftOut.contains(key) || kept.contains(key) || Collections.disjoint(fields, other.getValue())) continue;
					String field = other.getValue().stream().filter(fields::contains).findFirst().orElseThrow();
					MethodNode handler = mixin.methods.stream().filter(m -> key.equals(m.name + m.desc)).findFirst().orElseThrow();
					AnnotationNode injector = Annotations.all(handler).stream().filter(a -> PreflightAsm.isInjector(a.desc)).findFirst().orElseThrow();
					Severity alone = require(handler, injector) <= 0 ? Severity.WARN : stateless.contains(key) ? Severity.LEFT_OUT : fatal();
					if (alone == Severity.FAIL) {
						kept.add(key);
						info("The injector of " + key + " shares the ThreadLocal " + field + " with " + with + ", which can't apply, but stays: leaving it"
								+ " out would disable the mod (ITEM-2)");
						continue;
					}
					boolean wholeMixin = alone == Severity.LEFT_OUT && !hasPlugin && addsFields && !stateGroups.containsKey(key);
					out.add(new PreflightFinding(Severity.LEFT_OUT, configName, mixinDotted, "The injector of " + key + " goes with that of " + with
							+ ": it shares the ThreadLocal " + field + " with " + with + ", which can't apply (ITEM-2)", "", wholeMixin ? null : key));
					if (wholeMixin) return;
					leftOut.add(key);
					next.add(key);
				}
			}
		}

		/**
		 * The injections an injector requires: its own {@code require}, else none in a group (whose minimum is the check, as
		 * Mixin's), else its config's default.
		 */
		int require(MethodNode handler, AnnotationNode injector) {
			return Annotations.value(injector, "require") instanceof Integer r && r >= 0 ? r : PreflightAsm.grouped(handler) ? 0 : config.defaultRequire();
		}

		/**
		 * A failure that would stop the game: left out when a config plugin may disable the mixin at runtime, or when
		 * the mixin is self-contained, so the mod loads without it; fatal otherwise.
		 */
		private Severity fatal() {
			return hasPlugin || selfContained ? Severity.LEFT_OUT : Severity.FAIL;
		}

		void info(String message) {
			out.add(new PreflightFinding(Severity.INFO, configName, mixinDotted, message, ""));
		}
	}

	/**
	 * Whether Mixin, merging a generated accessor over a method of the same name and descriptor in this target, replaces
	 * it as it does on Fabric Loader: the target is a Fabric mod's own class (the one Fabric Loader loads), and the
	 * config doesn't require {@code @Overwrite} on a method that replaces one (Mixin throws then, there too).
	 */
	private boolean replacesAsOnFabric(ClassNode target, Context ctx) {
		return ctx.owner() != null && installed.isFabricMods(target.name) && !ctx.config().overwritesRequireAnnotations();
	}

	private void checkMixin(ClassNode mixin, Context ctx) {
		AnnotationNode mixinAnn = Annotations.find(mixin.invisibleAnnotations, mixin.visibleAnnotations, Annotations.MIXIN);
		if (mixinAnn == null) {
			ctx.classLevel("Class " + ctx.mixinDotted() + " is listed as a mixin but has no @Mixin annotation", "Report this to the mod author.");
			return;
		}
		boolean pseudo = Annotations.find(mixin.invisibleAnnotations, mixin.visibleAnnotations, MixinNames.PSEUDO) != null;
		// The @Pseudo mixin's targets that aren't there though what they belong to is (PRE-37), named once for the mixin.
		List<String> skipped = new ArrayList<>();
		List<String> targets = targetsOf(mixin, ctx);
		int missing = 0;

		for (String target : targets) {
			boolean isGame = PreflightAsm.isGameClass(target);
			String owner = isGame ? null : installed.owner(target);
			ClassNode targetNode = isGame ? gameTarget(target) : owner != null ? installedTarget(target) : null;
			if (targetNode == null) {
				// Absent now, it may be installed later: the result holds only while no installed jar has it (nor, where one holds
				// its package, while that stays so: the @Pseudo note below depends on it).
				if (!isGame && owner == null) installedRead.putIfAbsent(target, absentFingerprint(target));
				if (pseudo) {
					missing++;
					String absent = pseudoTargetOf(target, isGame);
					if (absent != null) skipped.add(target.replace('/', '.') + absent);
					continue;
				}
				if (isGame && missingTargetsFatal) {
					ctx.classLevel("Target class " + target.replace('/', '.') + " does not exist in this Minecraft/" + loader + " version",
							"The mod was likely built for a different Minecraft version, or " + loader + " removed this class.");
				} else if (isGame) {
					ctx.out().add(new PreflightFinding(Severity.WARN, ctx.configName(), ctx.mixinDotted(), "Target class " + target.replace('/', '.')
							+ " does not exist in this Minecraft/" + loader + " version (or on this side); Mixin skips it", ""));
				} else if (isUntransformable(target)) {
					ctx.classLevel("Target class " + target.replace('/', '.') + " is a library class that " + loader + " loads without mixin support, so this mixin would silently never apply",
							"Ask the mod author for a " + loader + " version, or skip this mixin in config/fabricated.json if the feature is optional.");
				} else if ((mixin.access & Opcodes.ACC_ENUM) != 0 && !enumMixins) {
					// Another Fabric mod's enum, which Mixin would fail to apply it to as it does a game enum (ENUM-7), or none:
					// left out, as only the mod's code for that mod can read its constants.
					ctx.out().add(new PreflightFinding(Severity.LEFT_OUT, ctx.configName(), ctx.mixinDotted(), "Enum mixin into "
							+ target.replace('/', '.') + ", a class of another mod or none: " + noEnumMixins(), "Install the " + loader
							+ " build of the mod, if it has one."));
				} else {
					ctx.info("Target " + target.replace('/', '.') + " is not a class of Minecraft or of an installed mod, so it was not verified");
				}
				continue;
			}
			Context targetCtx = owner == null ? ctx : ctx.withOwner(owner);
			// FML's FMLMixinFeatureValidator stops the game on an enum mixin into one, though Mixin itself could apply it
			// (ENUM-4, which let them through, crashed the advanced corpus on Wilder Wild's).
			if ((mixin.access & Opcodes.ACC_ENUM) != 0 && targetNode.interfaces.contains(MixinNames.EXTENSIBLE_ENUM)) {
				targetCtx.essential("Enum mixin adds constants to " + target.replace('/', '.') + ", one of NeoForge's extensible enums, which"
						+ " NeoForge lets only its own enum extensions change", "Install the NeoForge build of the mod, if it has one.");
				continue;
			}
			// One translation couldn't turn into an ordinary mixin (EnumValuesMixins): Mixin before 0.17.1 stops the game
			// applying it (ENUM-7: Friends and Foes' shadowed constructor, a NullPointerException in Forge's Mixin 0.8.7).
			if ((mixin.access & Opcodes.ACC_ENUM) != 0 && !enumMixins) {
				// Fatal whatever the config: Mixin's error there is no invalid-mixin error, which an optional config logs.
				targetCtx.essential("Enum mixin into " + target.replace('/', '.') + ": " + noEnumMixins(), "Install the " + loader + " build of the mod, if it has one.");
				continue;
			}
			checkMembers(mixin, targetNode, targetCtx);
			if (isGame) noteRestoredSeams(mixin, targetNode, targetCtx);
		}
		if (!skipped.isEmpty()) {
			// Mixin skips a @Pseudo mixin's missing targets, and applies it to the others: none of it applies only where none is there.
			boolean none = missing == targets.size();
			ctx.info("@Pseudo target" + (skipped.size() == 1 ? " " : "s ") + String.join("; ", skipped) + (none
					? ": Mixin skips the mixin, as it skips any @Pseudo mixin whose targets are missing, so none of it applies (PRE-37)"
					: ": Mixin skips it for " + (skipped.size() == 1 ? "that target" : "those targets") + ", as it skips any @Pseudo mixin's missing"
							+ " target, and applies it to the others (PRE-37)"));
		}
	}

	/** Fabric API's packages, all its modules': a {@code @Pseudo} mixin's missing target there is named (PRE-37). */
	private static final String FABRIC_API_PACKAGES = "net/fabricmc/fabric/";

	/**
	 * Why a {@code @Pseudo} mixin's missing target is named (PRE-37), as the note says it after the class's name, or null
	 * where its absence is the one {@code @Pseudo} is there for, as on Fabric: a class of a mod that isn't installed (a mod
	 * the mixin's mod works with where it is, which the report doesn't name, as it doesn't name a mod one only suggests), or
	 * of the client on a dedicated server, which a Fabric server lacks too. Named: a class of the game's packages on a side
	 * that has them, which this platform's build lacks; one of Fabric API's packages, which Fabricated provides on every
	 * platform, its own modules without upstream's internal classes (Polymer's mixins of Fabric's registry sync, which
	 * NeoForge's replaces); and one in a package an installed jar holds, which then lacks it.
	 */
	private String pseudoTargetOf(String target, boolean isGame) {
		if (isGame) return clientSide || !GamePackages.isClient(target) ? ", a class of Minecraft's, isn't in this Minecraft/" + loader + " version" : null;
		if (target.startsWith(FABRIC_API_PACKAGES)) return ", a class of Fabric API's, isn't in this game's Fabric API (Fabricated's own modules and those it"
				+ " passes through)";
		return installed.holdsPackageOf(target) ? ", in a package an installed jar holds, isn't in that jar" : null;
	}

	/** {@link InstalledClasses#fingerprint} of a class no installed jar has: what a cached result reading it absent depends on. */
	private String absentFingerprint(String target) {
		try {
			return installed.fingerprint(target);
		} catch (IOException e) {
			return "";
		}
	}

	/**
	 * Notes each of the mixin's members that hooks a vanilla method the platform took out of the target and Fabricated
	 * puts back ({@link VanillaSeams}, SEAM-1): an injector or invoker naming it, through the refmap, or a shadow of it;
	 * or an injector of a method of the target naming vanilla's call Fabricated puts back there (SEAM-3, SEAM-4, SEAM-6, SEAM-8, SEAM-13). Each note is the
	 * member's (its handler's), and the target is recorded among the classes rewritten as they load ({@link #restoredSeams})
	 * once the config's checks leave the member in, and only then.
	 */
	private void noteRestoredSeams(ClassNode mixin, ClassNode target, Context ctx) {
		List<VanillaSeams.Restored> seams = VanillaSeams.restoredIn(target);
		// Where a native mod's mixin hooks the platform's code putting a seam back would move, the class stays the platform's:
		// each hook is noted with the mixin keeping it, the hook itself failing as before SEAM-1 (no record, no rewrite).
		SeamConflicts.Conflict kept = seams.isEmpty() ? classes.keptSeams(target) : null;
		if (kept != null) seams = VanillaSeams.rewriteOf(target).seams();
		if (seams.isEmpty()) return;
		String simple = target.name.substring(target.name.lastIndexOf('/') + 1);
		for (MethodNode method : mixin.methods) {
			for (AnnotationNode ann : Annotations.all(method)) {
				boolean shadow = ann.desc.equals(MixinNames.SHADOW);
				for (VanillaSeams.Restored seam : seams) {
					if (seam.in() != null) {
						if (shadow || !namesSeam(ann, seam, seam.owner(), ctx) || !selects(ann, seam.in(), ctx)) continue;
						String call = seam.owner().substring(seam.owner().lastIndexOf('/') + 1) + "." + seam.name() + seam.desc();
						String in = seam.in().substring(0, seam.in().indexOf('('));
						if (kept != null) {
							ctx.info("@" + PreflightAsm.simpleName(ann.desc) + " " + method.name + " hooks " + call + " in " + in + ", vanilla's call " + ctx.loader()
									+ "'s " + simple + " makes through " + seam.through() + " instead, which Fabricated doesn't put back there, so it finds"
									+ " nothing to hook, as before " + seam.finding() + ": " + kept.describe(ctx.loader(), "vanilla's calls") + " (" + seam.finding() + ")");
							continue;
						}
						seamNote(ctx, method, target.name, "@" + PreflightAsm.simpleName(ann.desc) + " " + method.name + " hooks " + call + " in " + in
								+ ", vanilla's call " + ctx.loader() + "'s " + simple + " makes through " + seam.through() + " instead; " + seam.note()
								+ " (" + seam.finding() + ")");
						continue;
					}
					if (shadow ? !method.desc.equals(seam.desc()) || !method.name.equals(seam.name()) && !method.name.equals("shadow$" + seam.name())
							: !namesSeam(ann, seam, target.name, ctx)) continue;
					if (kept != null) {
						ctx.info("@" + PreflightAsm.simpleName(ann.desc) + " " + method.name + " hooks " + seam.name() + seam.desc() + ", vanilla's method "
								+ ctx.loader() + "'s " + simple + " no longer has, which Fabricated doesn't put back there, so it finds nothing to hook, as"
								+ " before SEAM-1: " + kept.describe(ctx.loader()) + " (SEAM-1)");
						continue;
					}
					seamNote(ctx, method, target.name, "@" + PreflightAsm.simpleName(ann.desc) + " " + method.name + " hooks " + seam.name() + seam.desc()
							+ ", vanilla's method " + ctx.loader() + "'s " + simple + " no longer has; Fabricated puts it back there, answering " + seam.answer()
							+ " as " + ctx.loader() + "'s code did (SEAM-1)");
				}
			}
		}
	}

	/**
	 * Notes a member's hook of a seam put back, as its handler's, with the class to rewrite for it. (A note of one kept,
	 * which explains why the hook finds nothing, is the mixin's.)
	 */
	private void seamNote(Context ctx, MethodNode member, String target, String message) {
		// Once for a member: two seams put back one call (the shovel's path and its dousing ask getBlock alike, SEAM-13).
		PreflightFinding note = new PreflightFinding(Severity.INFO, ctx.configName(), ctx.mixinDotted(), message, "", member.name + member.desc);
		if (!ctx.out().contains(note)) ctx.out().add(note);
		seamNotes.add(new SeamNote(ctx.mixinDotted(), member.name + member.desc, target));
	}

	/**
	 * Whether the injector's {@code method} selects the method {@code in} ({@code name(desc)}), through the refmap: by its
	 * name, with its descriptor where it gives one.
	 */
	private static boolean selects(AnnotationNode ann, String in, Context ctx) {
		Object methods = Annotations.value(ann, "method");
		List<?> selectors = methods instanceof List<?> list ? list : methods instanceof String one ? List.of(one) : List.of();
		int paren = in.indexOf('(');
		for (Object o : selectors) {
			if (!(o instanceof String selector)) continue;
			MemberRef ref = MemberRef.parse(ctx.resolve(selector));
			if (!ref.fuzzy() && in.substring(0, paren).equals(ref.name()) && (ref.desc() == null || ref.desc().equals(in.substring(paren)))) return true;
		}
		return false;
	}

	/** Whether a selector among the annotation's values (its own, its {@code @At}'s), through the refmap, names the seam. */
	private static boolean namesSeam(Object value, VanillaSeams.Restored seam, String owner, Context ctx) {
		if (value instanceof AnnotationNode ann) {
			for (int i = 1; ann.values != null && i < ann.values.size(); i += 2) {
				if (namesSeam(ann.values.get(i), seam, owner, ctx)) return true;
			}
			return false;
		}
		if (value instanceof List<?> list) return list.stream().anyMatch(v -> namesSeam(v, seam, owner, ctx));
		if (!(value instanceof String selector)) return false;
		MemberRef ref = MemberRef.parse(ctx.resolve(selector));
		return !ref.fuzzy() && seam.name().equals(ref.name()) && (ref.owner() == null || ref.owner().equals(owner))
				&& (ref.desc() == null || ref.desc().equals(seam.desc()));
	}

	/**
	 * A mixin whose initialiser, which Mixin merges into its target's constructors, branches or loads or stores an array
	 * element, which the running Mixin refuses as it applies the mixin ({@link Initialisers}, PRE-28).
	 */
	private void checkInitialiser(ClassNode mixin, Context ctx) {
		AbstractInsnNode refused = mixin == null ? null : Initialisers.refused(mixin);
		if (refused == null) return;
		ctx.classLevel("Its field initialisers, which Mixin merges into the constructors of its target, " + (Initialisers.branches(refused)
						? "branch" : "load or store an array element") + ", which " + loader + "'s Mixin refuses there (Fabric's Mixin takes it)",
				"The feature this mixin serves doesn't work on this " + loader + ".");
	}

	private String noEnumMixins() {
		return "this " + loader + "'s Mixin applies no enum mixins (Mixin's enum extensions came with 0.17.1), and an ordinary mixin"
				+ " can't add its constants instead (a constant with a body of its own, code that uses the mixin, or the mod's classes"
				+ " reading a constant as a field of the enum)";
	}

	/** The classes a mixin's {@code @Mixin} names, as internal names (none when it has no {@code @Mixin}). */
	static List<String> targetsOf(ClassNode mixin, Context ctx) {
		AnnotationNode mixinAnn = Annotations.find(mixin.invisibleAnnotations, mixin.visibleAnnotations, Annotations.MIXIN);
		List<String> targets = new ArrayList<>();
		if (mixinAnn == null) return targets;
		if (Annotations.value(mixinAnn, "value") instanceof List<?> types) {
			for (Object t : types) {
				if (t instanceof Type type) targets.add(type.getInternalName());
			}
		}
		if (Annotations.value(mixinAnn, "targets") instanceof List<?> names) {
			for (Object n : names) {
				if (n instanceof String s) targets.add(ctx.resolve(s).replace('.', '/'));
			}
		}
		return targets;
	}

	void checkMembers(ClassNode mixin, ClassNode target, Context ctx) {
		int findingsBefore = ctx.out().size();
		checkMembersOf(mixin, target, ctx);
		if (overlapsWideArguments) checkArgumentLocals(mixin, target, ctx, findingsBefore);
		checkGroups(mixin, ctx, findingsBefore);
	}

	/**
	 * The MixinExtras wrappers of the mixin that the running Mixin would store a long or double for over one of the
	 * mixin's shared locals (PRE-22: ShulkerBoxTooltip's three {@code @WrapOperation}s into
	 * {@code BundleMouseActions.onMouseScrolled}, sharing two locals, stopped the Forge 64 to 66 clients with a
	 * {@code VerifyError} as the test mod's menu opened); the injectors found failing from {@code from} on are no longer
	 * there. Mixin applies such a wrapper whatever its {@code require}, and the class then fails as it loads.
	 */
	private void checkArgumentLocals(ClassNode mixin, ClassNode target, Context ctx, int from) {
		Set<String> failing = new HashSet<>();
		for (PreflightFinding f : ctx.out().subList(from, ctx.out().size())) {
			if (!ctx.mixinDotted().equals(f.mixin()) || f.severity() == Severity.INFO) continue;
			if (f.handler() == null) {
				if (f.severity() != Severity.WARN) return;
			} else {
				failing.add(f.handler());
			}
		}
		for (ArgumentLocals.Overlap overlap : ArgumentLocals.overlaps(mixin, target, failing, ctx)) {
			ctx.injector(overlap.handler(), 1, "@" + PreflightAsm.simpleName(overlap.injector().desc) + " " + overlap.handler().name + " wraps "
							+ ArgumentLocals.describe(overlap.node()) + " in " + overlap.method().name + overlap.method().desc + " in "
							+ target.name.replace('/', '.') + ", whose " + overlap.value().getClassName() + " " + loader + "'s Mixin would store over"
							+ " the local this mixin shares as " + overlap.share() + " (@Share): it reuses an earlier injector's locals for the values"
							+ " without checking that a long or double's second slot is one of them (Fabric's Mixin checks), so the class would fail"
							+ " verification",
					"The feature this hook serves doesn't work on this " + loader + ".");
		}
	}

	/**
	 * Mixin checks the injectors of a group ({@code @Group}) together: fewer than its minimum applying stops the game,
	 * though each requires nothing alone (owo-lib's hooks after Fabric's and Quilt's loader calls stopped three corpus
	 * servers before HOOK-1; GROUP-1). The minimum is at least one, whatever the group declares: Essential's one-member
	 * groups, declaring none, stopped the Forge 61 to 66 clients where Forge's code had moved their call (GROUP-2). Each
	 * member pre-flight found can't apply has a warning from {@code from} on; when too few are left, every member fails
	 * as a required injector would, so a self-contained mixin loses the whole group, which Mixin then doesn't check.
	 */
	private static void checkGroups(ClassNode mixin, Context ctx, int from) {
		Map<String, Integer> minimums = new TreeMap<>();
		Map<String, List<MethodNode>> members = new HashMap<>();
		for (MethodNode method : mixin.methods) {
			String name = PreflightAsm.group(method);
			if (name == null) continue;
			members.computeIfAbsent(name, k -> new ArrayList<>()).add(method);
			int min = Annotations.value(Annotations.find(method, MixinNames.GROUP), "min") instanceof Integer declared ? declared : -1;
			minimums.merge(name, Math.max(min, 1), Math::max);
		}
		if (minimums.isEmpty()) return;
		Set<String> missing = new HashSet<>();
		for (PreflightFinding f : ctx.out().subList(from, ctx.out().size())) {
			if (f.severity() == Severity.WARN && f.handler() != null) missing.add(f.handler());
		}
		minimums.forEach((name, min) -> {
			List<MethodNode> group = members.get(name);
			long applying = group.stream().filter(m -> !missing.contains(m.name + m.desc)).count();
			if (applying >= min) return;
			for (MethodNode m : group) {
				ctx.injector(m, 1, "@Group " + name + " needs " + min + " of its " + group.size() + " injectors to apply, and "
								+ (applying == 0 ? "none" : "only " + applying) + " can",
						ctx.changer(true) + " changed the code its injectors hook; the mod needs an update or this mixin must be skipped.");
			}
		});
	}

	/** Why the mixin's shadow isn't pointed at the target's bridge of the field ({@link RetypedShadows#refusal}), from the mixin's code. */
	private String shadowRefusal(ClassNode mixin, FieldNode shadow, String name, String desc, ClassNode target) {
		ClassNode code = modClasses.readNode(mixin.name, ClassReader.SKIP_FRAMES);
		if (code == null) return null;
		return code.fields.stream().filter(f -> f.name.equals(shadow.name) && f.desc.equals(shadow.desc)).findFirst()
				.map(f -> RetypedShadows.refusal(code, f, name, desc, List.of(target), classes::info, () -> classes.classNaming(mixin.name)))
				.orElse(null);
	}

	private void checkMembersOf(ClassNode mixin, ClassNode target, Context ctx) {
		String targetDotted = target.name.replace('/', '.');
		for (FieldNode field : mixin.fields) {
			AnnotationNode shadow = Annotations.find(field, MixinNames.SHADOW);
			if (shadow == null) continue;
			String name = ctx.resolve(field.name);
			MemberRef ref = MemberRef.parse(name);
			String fieldName = ref.nameOr(field.name);
			String desc = ref.fieldDescOr(field.desc);
			// Mixin looks for a shadowed field in the target class itself, not its supertypes.
			if (target.fields.stream().noneMatch(f -> f.name.equals(fieldName) && f.desc.equals(desc)) && !aliasExists(shadow, target, desc, true)) {
				InstalledClasses.AddedMember added = addedByInstalledMixin(target.name, fieldName, desc, true);
				if (added != null && !seesMixinFields) {
					// Repairs declare such a shadow as the field the other mixin adds where they can (MixinRepairs.sharedFieldRepair).
					ctx.classLevel("@Shadow field " + fieldName + " is not in " + targetDotted + "; " + addedBy(added) + " adds it, and " + loader
									+ "'s Mixin finds a @Shadow field only among the target's own (Fabric's also among those other mixins add)",
							"Ask the mod author to declare the field as " + added.owner() + "'s mixin does, as " + loader + "'s Mixin then merges the two into one field.");
				} else if (added != null) {
					ctx.info("@Shadow field " + fieldName + " is not in " + targetDotted + "; " + addedBy(added) + " adds it, so it was not verified");
				} else if (addedByAMixin(fieldName)) {
					ctx.info("@Shadow field " + fieldName + " is not in " + targetDotted + "; another mod's mixin may add it, so it was not verified");
				} else {
					// A shadow its bridge would serve is repaired already (RetypedShadows); this one is refused, and the report says why.
					String refused = !RetypedShadows.bridges(target, fieldName, desc) ? null
							: shadowRefusals.computeIfAbsent(mixin.name + " " + target.name + "." + fieldName + ":" + desc,
									k -> Optional.ofNullable(shadowRefusal(mixin, field, fieldName, desc, target))).orElse(null);
					String hint = retypedFieldHint(target, fieldName, desc, ctx);
					if (refused != null) hint = hint.replace("; the mod needs an update.", "; " + refused + " (CORPUS-123).");
					ctx.classLevel("@Shadow field " + fieldName + " (" + desc + ") does not exist in " + targetDotted, hint);
				}
			}
		}

		String replaced = platformFieldReplaced(mixin, target, ctx);
		if (replaced != null) {
			ctx.classLevel("Its static initializer replaces " + targetDotted + "." + replaced + ": " + loader + " goes on keeping its own object"
							+ ", so the game, reading the mixin's, would miss what " + loader + " adds to it later",
					"The feature this mixin serves doesn't work on this " + loader + ".");
		}

		for (MethodNode method : mixin.methods) {
			AnnotationNode shadow = Annotations.find(method, MixinNames.SHADOW);
			if (shadow != null) {
				String prefix = Annotations.value(shadow, "prefix") instanceof String p ? p : "shadow$";
				String name = method.name.startsWith(prefix) ? method.name.substring(prefix.length()) : method.name;
				MemberRef ref = MemberRef.parse(ctx.resolve(name));
				String methodName = ref.nameOr(name);
				String desc = ref.methodDescOr(method.desc);
				// Mixin looks for a shadowed method in the target class itself, not its supertypes (CORPUS-84); repairs drop the
				// shadow of one the target inherits where they can (MixinRepairs.inheritedShadowRepair).
				if (!PreflightAsm.declares(target, methodName, desc) && !aliasDeclared(shadow, target, desc)) {
					InstalledClasses.AddedMember added = addedByInstalledMixin(target.name, methodName, desc, false);
					ClassIndex.Resolution inherited = game.resolveMethod(target.name, methodName + desc);
					if (added != null) {
						ctx.info("@Shadow method " + methodName + " is not in " + targetDotted + "; " + addedBy(added) + " adds it, so it was not verified");
					} else if (addedByAMixin(methodName)) {
						ctx.info("@Shadow method " + methodName + " is not in " + targetDotted + "; another mod's mixin may add it, so it was not verified");
					} else if (inherited == ClassIndex.Resolution.MISSING) {
						String retyped = retypedMethodHint(target, methodName, desc, ctx);
						ctx.classLevel("@Shadow method " + methodName + desc + " does not exist in " + targetDotted,
								retyped != null ? retyped : ctx.changer(true) + " changed " + targetDotted + "; the mod needs an update.");
					} else {
						ctx.classLevel("@Shadow method " + methodName + desc + " is not declared in " + targetDotted + (inherited == ClassIndex.Resolution.FOUND
										? ", which inherits it," : " (a supertype pre-flight can't read may have it),")
										+ " and Mixin finds a @Shadow method only among the target's own methods",
								ctx.changer(true) + " moved it out of " + targetDotted + "; the mod needs an update.");
					}
				}
				continue;
			}

			if (Annotations.find(method, MixinNames.OVERWRITE) != null) {
				MemberRef ref = MemberRef.parse(ctx.resolve(method.name));
				String name = ref.nameOr(method.name);
				String desc = ref.methodDescOr(method.desc);
				if (!PreflightAsm.declares(target, name, desc)) {
					ctx.classLevel("@Overwrite target " + name + desc + " does not exist in " + targetDotted,
							"The overwritten method was changed by " + ctx.changer(false) + ".");
				}
				continue;
			}

			AnnotationNode accessor = Annotations.find(method, MixinNames.ACCESSOR);
			AnnotationNode invoker = accessor == null ? Annotations.find(method, MixinNames.INVOKER) : null;
			if (accessor != null || invoker != null) {
				// Mixin generates an instance accessor method in the target. One that already exists there replaces the
				// target's method, or makes Mixin throw where the config requires @Overwrite on a method that replaces
				// one; in a game class (a method NeoForge added, say) the repairs have made the accessor use it where
				// they could. A static accessor or invoker adds nothing to the target (Mixin rewrites the interface's
				// own method), so a same-named method there is harmless: typically the very method the invoker calls.
				boolean exists = (method.access & Opcodes.ACC_STATIC) == 0 && PreflightAsm.declares(target, method.name, method.desc);
				if (exists && accessor != null && replacesAsOnFabric(target, ctx)) {
					// A Fabric mod's own class is the one Fabric Loader loads, where Mixin replaces its method the same
					// way (Iris's accessor of Sodium's enumClass, named like Sodium's getEnumClass).
					ctx.info("@Accessor " + method.name + method.desc + " replaces " + ctx.owner() + "'s own method of that name in "
							+ targetDotted + ", as Mixin does on Fabric Loader");
					checkAccessor(method, accessor, target, ctx);
				} else if (exists) {
					ctx.classLevel((accessor != null ? "@Accessor " : "@Invoker ") + method.name + method.desc + " already exists in "
									+ targetDotted + " (added by " + ctx.changer(false) + "), so Mixin cannot generate it",
							"The mod needs an update; until then it cannot load.");
				} else if (accessor != null) {
					checkAccessor(method, accessor, target, ctx);
				} else {
					checkInvoker(mixin, method, invoker, target, ctx);
				}
				continue;
			}

			boolean itf = (mixin.access & Opcodes.ACC_INTERFACE) != 0;
			boolean injector = false;
			for (AnnotationNode ann : Annotations.all(method)) {
				if (PreflightAsm.isInjector(ann.desc)) {
					injector = true;
					// One Fabricated applies is checked as a class mixin's is (INTERFACE-1).
					if (itf && !interfaceInjectors && !InterfaceInjects.marked(method)) {
						// Why Fabricated doesn't apply it either: one of the kinds it applies whose point this game's code
						// lacks is left out for that, as a class mixin's would be (Fabric API's recipe remainder hooks,
						// whose calls Forge 47 replaced).
						String refused = InterfaceInjects.refusal(mixin, method, ann, List.of(target), ctx::resolve, ctx.config().defaultRequire());
						ctx.injector(method, 1, "@" + PreflightAsm.simpleName(ann.desc) + " handler " + method.name + " is an injector in an interface mixin, which "
										+ loader + "'s Mixin doesn't apply (Mixin does from 0.8.6)" + (refused == null ? "" : ", and Fabricated, which applies "
										+ InterfaceInjects.APPLIED + " there itself, doesn't apply this one: " + refused) + ", so it would drop the whole mixin",
								refused != null && refused.startsWith("it finds no ")
										? ctx.changer(true) + " changed the method body; the mod needs an update or this mixin must be skipped."
										: "The feature this hook serves doesn't work on this " + loader + ".");
						break;
					}
					checkInjector(mixin, method, ann, target, ctx);
				}
			}
			if (!injector && itf && !interfaceInjectors && (method.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC)) == 0) {
				ctx.classLevel("Method " + method.name + method.desc + " of an interface mixin is not public, which " + loader
						+ "'s Mixin doesn't take (Mixin does from 0.8.6), so it drops the whole mixin", "The mod needs a build for this " + loader + ".");
			} else if (!injector) {
				checkMerged(method, target, ctx);
			}
		}
	}

	/**
	 * A plain mixin method is merged into the target. If the target already declares it, Mixin replaces the
	 * target method only when overwrites are allowed without {@code @Overwrite}; with
	 * {@code overwrites.requireAnnotations} it throws instead. Typical cause: NeoForge added the method
	 * (for example {@code hashCode}) to a class that has none in vanilla. An {@code @Intrinsic} the target declares is
	 * rejected whatever the config (Mixin takes it for a renamed interface method, and finds no rename): CORPUS-69, where
	 * one that only calls the superclass's is repaired ({@link MixinRepairs#superOnlyIntrinsic}).
	 */
	private static void checkMerged(MethodNode method, ClassNode target, Context ctx) {
		if ((method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_ABSTRACT)) != 0 || method.name.startsWith("<")) return;
		if (Annotations.find(method, MixinNames.UNIQUE) != null) return;
		if (!PreflightAsm.declares(target, method.name, method.desc)) return;
		String where = method.name + method.desc + " already exists in " + target.name.replace('/', '.');
		if (Annotations.find(method, MixinNames.INTRINSIC) != null) {
			ctx.classLevel("@Intrinsic " + where + ", which Mixin rejects for a method that isn't a renamed interface method, so it "
					+ "rejects this mixin", ctx.changer(true) + " added this method; the mod needs an update.");
			return;
		}
		if (ctx.config().overwritesRequireAnnotations()) {
			ctx.classLevel(where + " and the config requires @Overwrite to replace it, so Mixin rejects this mixin",
					ctx.changer(true) + " added this method; the mod needs an update.");
		} else {
			ctx.out().add(new PreflightFinding(Severity.WARN, ctx.configName(), ctx.mixinDotted(),
					where + "; the mixin silently replaces it, which may change " + ctx.platform() + "'s behaviour", ""));
		}
	}

	/** Prefixes of the members javac generates, which a target's own bytecode has: never a mixin's. */
	private static final List<String> JAVAC_PREFIXES = List.of("lambda$", "access$", "this$", "val$");

	/**
	 * Whether a member of this name, missing from the target's bytecode, may be one another mod's mixin adds: mixins name
	 * the members they add {@code modid$name} by convention, a form the game's own members don't take (bar javac's
	 * {@link #JAVAC_PREFIXES}). Pre-flight sees only the target's bytecode, so it doesn't judge those.
	 */
	static boolean addedByAMixin(String member) {
		return member.indexOf('$') > 0 && JAVAC_PREFIXES.stream().noneMatch(member::startsWith);
	}

	/**
	 * The mixin of an installed jar that adds this member to the target ({@link InstalledClasses#addedMember}), or null;
	 * the result then depends on that mixin, so it is recorded with its fingerprint.
	 */
	InstalledClasses.AddedMember addedByInstalledMixin(String target, String name, String desc, boolean field) {
		return recorded(installed.addedMember(target, name, desc, field));
	}

	/**
	 * The first mixin of an installed jar other than {@code mixin} (internal name) that adds a field of this name and
	 * descriptor to the target ({@link InstalledClasses#fieldAdders}), or null; recorded as {@link #addedByInstalledMixin}
	 * records it.
	 */
	InstalledClasses.AddedMember fieldAddedByAnotherMixin(String target, String name, String desc, String mixin) {
		for (InstalledClasses.AddedMember added : installed.fieldAdders(target, name, desc)) {
			if (!added.mixin().equals(mixin)) return recorded(added);
		}
		return null;
	}

	/** {@code added}, its mixin's fingerprint recorded: the results depend on that mixin. */
	private InstalledClasses.AddedMember recorded(InstalledClasses.AddedMember added) {
		if (added != null && !installedRead.containsKey(added.mixin())) {
			String fingerprint;
			try {
				fingerprint = installed.fingerprint(added.mixin());
			} catch (IOException e) {
				fingerprint = "";
			}
			installedRead.put(added.mixin(), fingerprint);
		}
		return added;
	}

	static String addedBy(InstalledClasses.AddedMember added) {
		return added.owner() + "'s mixin " + added.mixin().replace('/', '.');
	}

	/** Whether the target declares a method one of a {@code @Shadow}'s aliases names: Mixin looks among its own only. */
	private static boolean aliasDeclared(AnnotationNode shadow, ClassNode target, String desc) {
		if (!(Annotations.value(shadow, "aliases") instanceof List<?> aliases)) return false;
		return aliases.stream().anyMatch(a -> a instanceof String alias && PreflightAsm.declares(target, alias, desc));
	}

	private boolean aliasExists(AnnotationNode shadow, ClassNode target, String desc, boolean field) {
		if (!(Annotations.value(shadow, "aliases") instanceof List<?> aliases)) return false;
		for (Object a : aliases) {
			if (!(a instanceof String alias)) continue;
			ClassIndex.Resolution r = field
					? game.resolveField(target.name, alias + ":" + desc)
					: game.resolveMethod(target.name, alias + desc);
			if (r != ClassIndex.Resolution.MISSING) return true;
		}
		return false;
	}

	private static void checkAccessor(MethodNode method, AnnotationNode ann, ClassNode target, Context ctx) {
		String explicit = Annotations.value(ann, "value") instanceof String s && !s.isEmpty() ? s : null;
		String name = explicit != null ? explicit : inferAccessorName(method.name);
		if (name == null) return;
		MemberRef ref = MemberRef.parse(ctx.resolve(name));
		String fieldName = ref.nameOr(name);
		String desc = ref.fieldDescOr(accessorFieldDesc(method));
		// As Mixin's AccessorInfo: the field type must match exactly; the name must match, or match ignoring case
		// with no other such field. Without a known type, fall back to the name alone.
		int caseInsensitive = 0;
		for (FieldNode f : target.fields) {
			if (desc != null && !f.desc.equals(desc)) continue;
			if (f.name.equals(fieldName)) return;
			if (f.name.equalsIgnoreCase(fieldName)) caseInsensitive++;
		}
		if (caseInsensitive == 1) return;
		boolean nameExists = target.fields.stream().anyMatch(f -> f.name.equals(fieldName));
		ctx.accessorMember(method, nameExists
						? "@Accessor target field " + fieldName + " in " + target.name.replace('/', '.') + " has a different type than " + desc
						: "@Accessor target field " + fieldName + " does not exist in " + target.name.replace('/', '.'),
				nameExists ? retypedFieldHint(target, fieldName, desc, ctx) : "The field was renamed or removed by " + ctx.changer(false) + ".");
	}

	/** The field type an accessor reads or writes: a getter's return type or a setter's only parameter. */
	public static String accessorFieldDesc(MethodNode method) {
		Type[] args = Type.getArgumentTypes(method.desc);
		Type ret = Type.getReturnType(method.desc);
		if (args.length == 0 && ret.getSort() != Type.VOID) return ret.getDescriptor();
		if (args.length == 1 && ret.getSort() == Type.VOID) return args[0].getDescriptor();
		return null;
	}

	private void checkInvoker(ClassNode mixin, MethodNode method, AnnotationNode ann, ClassNode target, Context ctx) {
		String explicit = Annotations.value(ann, "value") instanceof String s && !s.isEmpty() ? s : null;
		String name = explicit != null ? explicit : inferInvokerName(method.name);
		if (name == null || name.equals("<init>")) return;
		MemberRef ref = MemberRef.parse(ctx.resolve(name));
		String methodName = ref.nameOr(name);
		String desc = ref.methodDescOr(method.desc);
		if (PreflightAsm.declares(target, methodName, desc)) return;
		String retyped = retypedMethodHint(target, methodName, desc, ctx);
		ReplacedMethods.Replaced replaced = retyped == null ? replacedMethods.replaced(target, methodName, desc) : null;
		// An invoker of a private method the platform replaced with one taking other parameters (Forge 47's FireBlock.tryCatchFire,
		// taking the side the fire comes from too) that no bridge serves (LEAVE-6): no method of the platform's takes what the
		// invoker is given (STRUCT-2).
		String hint = retyped != null ? retyped : replaced != null ? loader + " replaced that private method with " + replaced.named() + ", "
				+ replaced.where() + ", and has no method taking vanilla's parameters for the invoker to call; a call of it fails."
				: "The method was renamed or removed by " + ctx.changer(false) + ".";
		// Where the platform's method takes a parameter vanilla's never had, why no fixed value of it serves the invoker.
		AddedParameters.Verdict verdict = addedParameters.of(target, methodName, desc);
		if (verdict != null) {
			String why = verdict.why() != null ? verdict.why() : unbridged(mixin, method, target, methodName, desc, ctx);
			hint += " Fabricated gives an invoker of it a fixed " + verdict.typeName() + " only where " + loader + "'s method passes it only to"
					+ " methods of " + loader + "'s own code whose code ignores it, and the invoker can call the bridge in each of its targets; here "
					+ why + " (LEAVE-6).";
		}
		ctx.accessorMember(method, "@Invoker target method " + methodName + desc + " does not exist in " + target.name.replace('/', '.'), hint);
	}

	/**
	 * Why an invoker of {@code target}'s method, which a bridge would serve there ({@link AddedParameters}), isn't pointed
	 * at it: the invoker is static, it doesn't take vanilla's parameters, or another of its targets has the method itself
	 * or no bridge (each target gets one, or none, MixinRepairs.changedMethodBridge).
	 */
	private String unbridged(ClassNode mixin, MethodNode method, ClassNode target, String methodName, String desc, Context ctx) {
		if ((method.access & Opcodes.ACC_STATIC) != 0) return "the invoker is static, and the bridge is an instance method of the class";
		if (!method.desc.equals(desc)) return "the invoker takes " + method.desc + " where vanilla's method takes " + desc + ", as the bridge does";
		List<String> others = new ArrayList<>();
		String bridge = MixinNames.BRIDGE_INVOKER + methodName;
		for (String name : targetsOf(mixin, ctx)) {
			ClassNode other = name.equals(target.name) ? null : codeOf(name);
			if (other == null) continue;
			MethodNode inGame = PreflightAsm.declared(other, bridge, method.desc);
			if (inGame != null && (inGame.access & Opcodes.ACC_PUBLIC) != 0 && (inGame.access & Opcodes.ACC_STATIC) == 0) continue; // LEAVE-5's
			if (PreflightAsm.declares(other, methodName, desc)) {
				others.add(other.name.replace('/', '.') + " has the method itself");
				continue;
			}
			AddedParameters.Verdict verdict = addedParameters.of(other, methodName, desc);
			if (verdict == null) others.add(other.name.replace('/', '.') + " gets no bridge");
			else if (verdict.why() != null) others.add("in " + other.name.replace('/', '.') + ", " + verdict.why());
		}
		return "a bridge would serve it in " + target.name.replace('/', '.') + ", but not the invoker's other "
				+ (others.size() == 1 ? "target: " : "targets: ") + (others.isEmpty() ? "one of them" : String.join("; ", others));
	}

	/** The field an {@code @Accessor} without a value names, as Mixin infers it from the method's name; null when none. */
	public static String inferAccessorName(String method) {
		return nameAfterPrefix(method, "get", "is", "set");
	}

	public static String inferInvokerName(String method) {
		String name = nameAfterPrefix(method, "call", "invoke");
		if (name != null) return name;
		if (method.startsWith("new") || method.startsWith("create")) return "<init>";
		return null;
	}

	/**
	 * {@code getFooBar} -> {@code fooBar} for the first matching prefix followed by an upper-case letter, as Mixin's
	 * {@code AccessorInfo.AccessorName} inflects it: a name all in upper case keeps its case ({@code getURL} ->
	 * {@code URL}, {@code setX_SIDE_LENGTH} -> {@code X_SIDE_LENGTH}), any other has its first letter lowered
	 * ({@code getURLFoo} -> {@code uRLFoo}).
	 */
	private static String nameAfterPrefix(String method, String... prefixes) {
		for (String prefix : prefixes) {
			if (method.length() > prefix.length() && method.startsWith(prefix)) {
				char first = method.charAt(prefix.length());
				if (first < 'A' || first > 'Z') continue;
				String name = method.substring(prefix.length());
				return name.toUpperCase(Locale.ROOT).equals(name) ? name : Character.toLowerCase(first) + name.substring(1);
			}
		}
		return null;
	}

	/**
	 * Reports an injector none of whose selectors picks a method of the target. As Mixin's {@code TargetSelectors}, an
	 * injector fails only where none of them finds a method, so one that another installed mod's mixin adds is enough
	 * (PRE-23: Emotecraft's {@code @Inject(method = {"tick", "method_5773"})} into {@code Avatar}, whose {@code tick} Player
	 * Animation Library's mixin adds, and which pre-flight failed on the second name, which nothing has).
	 */
	private void reportNoTargetMethod(MethodNode handler, List<MemberRef> named, int require, String injectorName, ClassNode target, Context ctx) {
		String targetDotted = target.name.replace('/', '.');
		for (MemberRef ref : named) {
			InstalledClasses.AddedMember added = addedByInstalledMixin(target.name, ref.name(), ref.desc(), false);
			if (added != null) {
				ctx.info(injectorName + " " + handler.name + " targets method " + selector(ref) + ", which is not in " + targetDotted
						+ "; " + addedBy(added) + " adds it, so it was not verified");
				return;
			}
		}
		for (MemberRef ref : named) {
			if (addedByAMixin(ref.name())) {
				ctx.info(injectorName + " " + handler.name + " targets method " + selector(ref) + ", which is not in " + targetDotted
						+ "; another mod's mixin may add it, so it was not verified");
				return;
			}
		}
		List<String> selectors = named.stream().map(MixinPreflight::selector).distinct().toList();
		String hint = null;
		for (MemberRef ref : named) {
			if (hint == null) hint = replacedHint(target, ref.name(), ref.desc());
		}
		for (MemberRef ref : named) {
			if (hint == null && ref.desc() != null) hint = retypedMethodHint(target, ref.name(), ref.desc(), ctx);
		}
		ctx.injector(handler, require, injectorName + (selectors.size() == 1 ? " targets method " + selectors.get(0) + ", which does not exist in "
						: " targets methods " + String.join(", ", selectors) + ", none of which exists in ") + targetDotted,
				hint != null ? hint : "The method was renamed or removed by " + ctx.changer(false) + ".");
	}

	/** Whether another of an injector's points than {@code at} is in one of {@code matched}, within its slice. */
	private static boolean otherPointFound(AnnotationNode at, List<AnnotationNode> ats, List<AnnotationNode> slices, List<MethodNode> matched, Context ctx) {
		for (AnnotationNode other : ats) {
			if (other == at) continue;
			for (MethodNode m : matched) {
				if (InjectionPoints.pointsIn(List.of(other), slices, m, ctx) == Verdict.FOUND) return true;
			}
		}
		return false;
	}

	/**
	 * Why an injector's point is missing where vanilla's own method lacks it too (VANILLA-1's classes): no change of the
	 * platform's, but code another Minecraft version, another platform or another mod has there (Supplementaries' hook of
	 * Arclight's creeper explosion, a call vanilla 1.20.1's {@code explodeCreeper} doesn't make; owo-lib's of Quilt
	 * Loader's server hook). Null where vanilla's method has it, where either can't be read, or where a slice bounds the
	 * point.
	 */
	private String vanillaLacksHint(ClassNode target, List<MethodNode> matched, String point, String resolved, int ordinal, int opcode, AnnotationNode slice,
			Context ctx) {
		boolean plain = !point.equals("CONSTANT") && !point.equals("MIXINEXTRAS:EXPRESSION");
		ClassNode vanilla = plain && ctx.owner() == null && slice == null && resolved != null ? vanillaClass(target.name) : null;
		if (vanilla == null) return null;
		for (MethodNode m : matched) {
			MethodNode was = PreflightAsm.declared(vanilla, m.name, m.desc);
			if (was == null || was.instructions == null || InjectionPoints.evaluate(point, resolved, ordinal, opcode, Range.ALL, was) != Verdict.MISSING) return null;
		}
		return "Vanilla's own " + matched.get(0).name + " doesn't have it either, so " + loader + " didn't change it: the hook is for another Minecraft version's,"
				+ " another platform's or another mod's code, and would find nothing on Fabric with this Minecraft version either.";
	}

	/** {@link #replacedHint(ClassNode, String, String)} for a point's call of a method of the target. */
	private String replacedHint(ClassNode target, String rawTarget, Context ctx) {
		MemberRef ref = rawTarget == null ? null : MemberRef.parse(ctx.resolve(rawTarget));
		return ref == null || ref.fuzzy() || !target.name.equals(ref.owner()) ? null : replacedHint(target, ref.name(), ref.desc());
	}

	/**
	 * Why an injector naming a private method of vanilla's the platform replaced with one of its own, or its call, stays
	 * out ({@link ReplacedMethods}); null for any other method.
	 */
	private String replacedHint(ClassNode target, String name, String desc) {
		ReplacedMethods.Replaced replaced = name == null ? null : replacedMethods.replaced(target, name, desc);
		if (replaced == null) return null;
		return loader + " replaced that private method with " + replaced.named() + ", " + replaced.where() + "; only an @Inject at "
				+ (replaced.oneCall() ? "its call, its start" : "its start") + ", a call or field access in it that method makes in its place,"
				+ " or its end where that method returns as vanilla's does, moves there"
				+ (replaced.oneCall() ? "" : ", one taking vanilla's parameters only where each call gives them alike") + " (" + replaced.finding() + ").";
	}

	/**
	 * What a report says of a method the target has under that name but not with {@code desc}: what it takes, or returns
	 * where only that differs, so that the line says what changed rather than that the method is gone (PRE-32: Polymer's
	 * hooks of {@code ServerEntity.sendPairingData}, whose consumer NeoForge 21.1 made its own acceptor, and Carpet's of
	 * {@code CustomPacketPayload.codec}, which NeoForge gave the protocol and the flow). Null where it has none of that name.
	 */
	static String retypedMethodHint(ClassNode target, String name, String desc, Context ctx) {
		List<MethodNode> others = new ArrayList<>();
		for (MethodNode m : target.methods) {
			if (m.name.equals(name) && !m.desc.equals(desc) && (m.access & Opcodes.ACC_SYNTHETIC) == 0) others.add(m);
		}
		if (others.isEmpty()) return null;
		String owner = target.name.substring(target.name.lastIndexOf('/') + 1).replace('$', '.');
		String what = name.equals("<init>") ? owner + "'s constructor" : owner + "." + name;
		if (others.size() == 1) {
			String other = others.get(0).desc;
			if (Arrays.equals(Type.getArgumentTypes(other), Type.getArgumentTypes(desc))) {
				return ctx.changer(true) + " changed what it returns: " + what + " returns " + readable(Type.getReturnType(other)) + "; the mod needs an update.";
			}
			return ctx.changer(true) + " changed its parameters: " + what + " takes " + readableParameters(other) + "; the mod needs an update.";
		}
		List<String> taken = new ArrayList<>();
		for (MethodNode m : others.subList(0, Math.min(others.size(), 4))) taken.add(readableParameters(m.desc));
		return ctx.changer(true) + " changed its parameters, or removed this one of its overloads: "
				+ (name.equals("<init>") ? owner + "'s constructors" : owner + "'s " + name + " methods") + " take " + String.join(" and ", taken)
				+ (others.size() > 4 ? " and " + (others.size() - 4) + " more" : "") + "; the mod needs an update.";
	}

	/**
	 * What a report says of a field the target doesn't have with {@code desc}: the type it has under that name
	 * (PRE-32: Debugify's shadow of {@code RangedBowAttackGoal.mob}, a {@code Mob} on NeoForge and Forge where vanilla's is
	 * a {@code Monster}), or that the platform changed the class where it has none of that name.
	 */
	static String retypedFieldHint(ClassNode target, String name, String desc, Context ctx) {
		for (FieldNode f : target.fields) {
			if (f.name.equals(name) && !f.desc.equals(desc)) {
				return ctx.changer(true) + " changed the field's type to " + readable(Type.getType(f.desc)) + "; the mod needs an update.";
			}
		}
		return ctx.changer(true) + " changed " + target.name.replace('/', '.') + "; the mod needs an update.";
	}

	/** A method's parameters as reports print them: {@code (ServerPlayer, PacketAndPayloadAcceptor)}. */
	static String readableParameters(String methodDesc) {
		List<String> names = new ArrayList<>();
		for (Type t : Type.getArgumentTypes(methodDesc)) names.add(readable(t));
		return "(" + String.join(", ", names) + ")";
	}

	/** A type as reports print it: the class's simple name ({@code Outer.Inner} for a nested one), {@code []} for each dimension. */
	static String readable(Type type) {
		return switch (type.getSort()) {
			case Type.ARRAY -> readable(type.getElementType()) + "[]".repeat(type.getDimensions());
			case Type.OBJECT -> type.getInternalName().substring(type.getInternalName().lastIndexOf('/') + 1).replace('$', '.');
			default -> type.getClassName();
		};
	}

	/**
	 * Why an injector at vanilla's call that the platform makes otherwise, and Fabricated doesn't put back, stays out
	 * (SEAM-3, SEAM-4, SEAM-6, SEAM-8, {@link VanillaSeams#callNotPutBack}); null for any other call.
	 */
	private String notPutBackHint(ClassNode target, MethodNode method, String rawTarget, Context ctx) {
		MemberRef ref = rawTarget == null ? null : MemberRef.parse(ctx.resolve(rawTarget));
		return ref == null || ref.fuzzy() || ref.owner() == null || ref.name() == null ? null
				: VanillaSeams.callNotPutBack(target, method.name, method.desc, ref.owner(), ref.name(), ref.desc());
	}

	/**
	 * The note of an injector whose point is only in vanilla methods the platform keeps in the target and never calls
	 * there ({@link VanillaSeams#methodNeverCalled}, SEAM-8: NeoForge 21.11 on makes the sweep attack's box in
	 * {@code Player.attack} for an overload of {@code doSweepAttack} of its own): the hook applies and never runs, which
	 * the report names as a known limit; null for any other.
	 */
	private String neverCalledNote(MethodNode handler, String injectorName, ClassNode target, List<MethodNode> foundIn) {
		String why = null;
		for (MethodNode m : foundIn) {
			String each = VanillaSeams.methodNeverCalled(target, m.name, m.desc);
			if (each == null || why != null && !why.equals(each)) return null;
			why = each;
		}
		return why == null ? null : injectorName + " " + handler.name + " applies in " + foundIn.get(0).name + foundIn.get(0).desc + ", vanilla's method, which "
				+ loader + "'s " + target.name.substring(target.name.lastIndexOf('/') + 1) + " never calls: " + why;
	}

	/** A selector's name and descriptor, as reports print it. */
	private static String selector(MemberRef ref) {
		return ref.name() + (ref.desc() != null ? ref.desc() : "");
	}

	private void checkInjector(ClassNode mixin, MethodNode handler, AnnotationNode ann, ClassNode target, Context ctx) {
		if (!(Annotations.value(ann, "method") instanceof List<?> selectors) || selectors.isEmpty()) return;
		int require = ctx.require(handler, ann);
		List<AnnotationNode> slices = Annotations.list(Annotations.value(ann, "slice"));
		String injectorName = "@" + PreflightAsm.simpleName(ann.desc);
		List<MethodNode> scanned = (mixin.access & Opcodes.ACC_INTERFACE) == 0 ? PreflightAsm.wildcardMethods(ann, handler, target, ctx) : null;
		if (scanned != null) {
			checkWildcardPoints(handler, ann, require, slices, injectorName, scanned, target, ctx);
			return;
		}

		List<MethodNode> matched = new ArrayList<>();
		boolean anyFuzzy = false;
		List<MemberRef> named = new ArrayList<>();
		for (Object o : selectors) {
			if (!(o instanceof String raw)) continue;
			MemberRef ref = MemberRef.parse(ctx.resolve(raw));
			if (ref.fuzzy() || ref.name() == null) {
				anyFuzzy = true;
				continue;
			}
			named.add(ref);
			if (PreflightAsm.addsMethod(mixin, ref)) {
				anyFuzzy = true; // a method the mixin itself merges into the target: not judged
				continue;
			}
			for (MethodNode m : target.methods) {
				if (!ref.matchesMethod(m.name, m.desc)) continue;
				// Mixin keys an injector's targets by method (InjectionInfo.prepare), so a method that several selectors
				// name is injected once: LambDynamicLights names a hook by its Intermediary and its Mojang name, which
				// select the same method once remapped.
				if (!matched.contains(m)) matched.add(m);
				// As Mixin: a selector without a descriptor (or quantifier) picks the first method of that name only.
				if (ref.desc() == null) break;
			}
		}
		if (matched.isEmpty()) {
			if (!anyFuzzy && !named.isEmpty()) reportNoTargetMethod(handler, named, require, injectorName, target, ctx);
			return;
		}
		boolean handlerStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
		for (MethodNode m : anyFuzzy || (mixin.access & Opcodes.ACC_INTERFACE) != 0 ? List.<MethodNode>of() : matched) {
			// As Mixin: no @Inject, @ModifyArg(s) or @ModifyConstant handler that isn't static takes a static target, and
			// SpongePowered's 0.8.5 takes an @Inject only where its handler is static exactly where its target is (from
			// 0.8.6 a static handler takes a method that takes this: Fabric API's furnace hook on Forge 66). An interface
			// mixin's handlers are static whatever they target. A selector a repair points elsewhere can meet either (LAMBDA-6).
			boolean targetStatic = (m.access & Opcodes.ACC_STATIC) != 0;
			boolean refused = targetStatic ? !handlerStatic && MixinNames.STATIC_TARGET_CHECKED.contains(ann.desc)
					: handlerStatic && exactStaticInjects && ann.desc.equals(MixinNames.INJECT);
			if (!refused) continue;
			ctx.classLevel(injectorName + " handler " + handler.name + (handlerStatic ? " is static" : " isn't static") + " where " + m.name + m.desc
							+ " in " + target.name.replace('/', '.') + (targetStatic ? " is" : " isn't") + ", which Mixin refuses",
					(ctx.owner() == null ? loader + "'s build of Minecraft declares this method otherwise (often a lambda that takes this where vanilla's doesn't)"
							: ctx.changer(true) + " declares this method otherwise") + "; the mod needs an update or this mixin must be skipped.");
			return;
		}
		if (ann.desc.equals(MixinNames.INJECT) && !anyFuzzy && !acceptsCallbackSignature(handler, ann, matched)) {
			ctx.classLevel(injectorName + " handler " + handler.name + Type.getMethodDescriptor(Type.getReturnType(handler.desc), PreflightAsm.handlerArgs(handler).toArray(Type[]::new))
							+ " does not match the parameters of " + matched.get(0).name + matched.get(0).desc + " in " + target.name.replace('/', '.'),
					(ctx.owner() == null ? loader + "'s build of Minecraft declares this method with different parameters (often a lambda whose captured values are ordered differently)"
							: ctx.changer(true) + " declares this method with different parameters") + "; the mod needs an update or this mixin must be skipped.");
			return;
		}

		if (ann.desc.equals(MixinNames.INJECT) && !anyFuzzy && capturesWithoutLocals(mixin, handler, ann, matched, ctx)) {
			// Mixin throws as it applies the mixin, which require doesn't cover (a config that isn't required survives it).
			ctx.injector(handler, ctx.config().required() ? 1 : 0, injectorName + " handler " + handler.name + " captures local variables of "
							+ matched.get(0).name + matched.get(0).desc + " in " + target.name.replace('/', '.') + ", which has none past its parameters:"
							+ " Mixin rejects its descriptor whatever the capture mode",
					(ctx.owner() == null ? loader + "'s build of Minecraft reduced this method to a call" : ctx.changer(true) + " changed this method")
							+ "; the mod needs an update or this mixin must be skipped.");
			return;
		}
		SkippedCaptures.Skipped skippedCapture = ann.desc.equals(MixinNames.INJECT) && !anyFuzzy && (mixin.access & Opcodes.ACC_INTERFACE) == 0
				? SkippedCaptures.skipped(mixin, handler, ann, matched, classes::withFrames, target.name, ctx) : null;
		if (skippedCapture != null) {
			ctx.skippedCapture(handler, skippedCapture.describe(injectorName, handler, ctx),
					(ctx.owner() == null ? loader + "'s build of Minecraft orders this method's locals otherwise" : ctx.changer(true) + " orders this method's locals otherwise")
							+ "; the mod needs an update for it.");
			return;
		}

		if (ann.desc.equals(MixinNames.WRAP_METHOD) && matched.stream().allMatch(m -> (m.access & Opcodes.ACC_ABSTRACT) != 0)) {
			// MixinExtras throws while preparing the injector, which require doesn't cover (a config that isn't required survives it).
			ctx.injector(handler, ctx.config().required() ? 1 : 0, injectorName + " targets " + matched.get(0).name + matched.get(0).desc
							+ ", which is abstract in " + target.name.replace('/', '.'),
					"Mixin picks the first method of that name; the mod needs an update or this mixin must be skipped.");
			return;
		}
		if (ann.desc.equals(MixinNames.WRAP_METHOD) && !anyFuzzy && !acceptsWrapperSignature(handler, matched)) {
			ctx.classLevel(injectorName + " handler " + handler.name + Type.getMethodDescriptor(Type.getReturnType(handler.desc), PreflightAsm.handlerArgs(handler).toArray(Type[]::new))
							+ " does not match the parameters of " + matched.get(0).name + matched.get(0).desc + " in " + target.name.replace('/', '.'),
					(ctx.owner() == null ? loader + "'s build of Minecraft declares this method with different parameters"
							: ctx.changer(true) + " declares this method with different parameters") + "; the mod needs an update or this mixin must be skipped.");
			return;
		}

		if (ann.desc.equals(MixinNames.MODIFY_ARGS) && !anyFuzzy && !acceptsArgsSignature(handler, matched)) {
			// Mixin throws as it applies the mixin ("has an invalid signature"), which require doesn't cover.
			ctx.classLevel(injectorName + " handler " + handler.name + Type.getMethodDescriptor(Type.getReturnType(handler.desc), PreflightAsm.handlerArgs(handler).toArray(Type[]::new))
							+ " does not match the parameters of " + matched.get(0).name + matched.get(0).desc + " in " + target.name.replace('/', '.'),
					(ctx.owner() == null ? loader + "'s build of Minecraft declares this method with different parameters (often a lambda that captures more values)"
							: ctx.changer(true) + " declares this method with different parameters") + "; the mod needs an update or this mixin must be skipped.");
			return;
		}

		if (MixinNames.VALUE_MODIFIERS.contains(ann.desc) && !anyFuzzy && !acceptsModifierSignature(handler, ann, matched)) {
			ctx.classLevel(injectorName + " handler " + handler.name + Type.getMethodDescriptor(Type.getReturnType(handler.desc), PreflightAsm.handlerArgs(handler).toArray(Type[]::new))
							+ " does not match the parameters of " + matched.get(0).name + matched.get(0).desc + " in " + target.name.replace('/', '.'),
					(ctx.owner() == null ? loader + "'s build of Minecraft declares this method with different parameters"
							: ctx.changer(true) + " declares this method with different parameters") + "; the mod needs an update or this mixin must be skipped.");
			return;
		}
		String refusedConstant = anyFuzzy ? null : refusedClassConstant(handler, ann, matched);
		if (refusedConstant != null) {
			// Mixin throws as it applies the mixin, as for a signature it refuses.
			ctx.classLevel(injectorName + " handler " + handler.name + handler.desc + " modifies " + refusedConstant + " in " + target.name.replace('/', '.'),
					(ctx.owner() == null ? loader + "'s build of Minecraft" : ctx.changer(true)) + " has another instruction there than the handler"
							+ " takes; the mod needs an update or this mixin must be skipped.");
			return;
		}

		String unmatched = anyFuzzy ? null : unmatchedArgument(handler, ann, matched);
		if (unmatched != null) {
			// Without an ordinal Mixin throws as it applies the mixin, which require doesn't cover (a config that isn't
			// required survives it); with one the injector injects nothing, which require judges.
			boolean implicit = !(Annotations.value(ann, "ordinal") instanceof Integer o && o >= 0);
			ctx.injector(handler, implicit ? (ctx.config().required() ? 1 : 0) : require, injectorName + " " + handler.name + " modifies " + unmatched
							+ " of " + matched.get(0).name + matched.get(0).desc + " in " + target.name.replace('/', '.') + ", which "
							+ (matched.size() == 1 ? "that method doesn't have" : "none of those methods has"),
					(ctx.owner() == null ? loader + "'s build of Minecraft declares this method with different parameters"
							: ctx.changer(true) + " declares this method with different parameters") + "; the mod needs an update or this mixin must be skipped.");
			return;
		}

		String absentType = anyFuzzy ? null : absentLocalType(handler, ann, matched, target.name);
		String absentAtPoints = anyFuzzy || absentType != null ? null : absentLocalTypeAtPoints(handler, ann, matched, target.name, ctx);
		if (absentAtPoints != null) {
			// The method has such a local, but not where the point is: as above, Mixin's discriminator throws as the
			// injector applies (without an ordinal) or finds nothing at any point (with one).
			boolean implicit = !(Annotations.value(ann, "ordinal") instanceof Integer o && o >= 0);
			ctx.injector(handler, implicit ? (ctx.config().required() ? 1 : 0) : require, injectorName + " " + handler.name
							+ " modifies a local of type " + absentAtPoints + " in " + matched.get(0).name + matched.get(0).desc + " in "
							+ target.name.replace('/', '.') + ", which " + (matched.size() == 1 ? "that method doesn't have" : "none of those methods has")
							+ " where its @At points" + (implicit ? "" : " all") + " are (out of scope there)",
					(ctx.owner() == null ? loader + "'s build of Minecraft" : ctx.changer(true)) + " changed the method body; the mod needs an update or this mixin must be skipped.");
			return;
		}
		if (absentType != null) {
			// At a LOAD or STORE the point matches nothing, which require judges; elsewhere Mixin's discriminator throws as
			// the injector applies (without an ordinal) or finds nothing (with one), as for unmatchedArgument.
			boolean loadOrStore = Annotations.list(Annotations.value(ann, "at")).stream()
					.anyMatch(at -> Annotations.value(at, "value") instanceof String v && (v.equalsIgnoreCase("LOAD") || v.equalsIgnoreCase("STORE")));
			boolean implicit = !(Annotations.value(ann, "ordinal") instanceof Integer o && o >= 0);
			ctx.injector(handler, implicit && !loadOrStore ? (ctx.config().required() ? 1 : 0) : require, injectorName + " " + handler.name
							+ " modifies a local of type " + absentType + " in " + matched.get(0).name + matched.get(0).desc + " in " + target.name.replace('/', '.')
							+ ", which " + (matched.size() == 1 ? "that method doesn't have" : "none of those methods has"),
					(ctx.owner() == null ? loader + "'s build of Minecraft" : ctx.changer(true)) + " changed the method body; the mod needs an update or this mixin must be skipped.");
			return;
		}
		int beyond = anyFuzzy ? -1 : ordinalBeyondLocals(handler, ann, matched, ctx);
		if (beyond >= 0) {
			ctx.injector(handler, require, injectorName + " " + handler.name + " modifies the local of type " + Type.getReturnType(handler.desc).getClassName()
							+ " with ordinal " + Annotations.value(ann, "ordinal") + " in " + matched.get(0).name + matched.get(0).desc + " in "
							+ target.name.replace('/', '.') + ", which has " + (beyond == 0 ? "none" : "at most " + beyond) + " of that type where its @At points are",
					(ctx.owner() == null ? loader + "'s build of Minecraft" : ctx.changer(true)) + " changed the method body; the mod needs an update or this mixin must be skipped.");
			return;
		}

		if (ann.desc.equals(MixinNames.MODIFY_CONSTANT)) {
			for (AnnotationNode constant : Annotations.list(Annotations.value(ann, "constant"))) {
				String expected = InjectionPoints.constantDescription(constant);
				if (expected == null) continue;
				if (matched.stream().allMatch(m -> InjectionPoints.constantVerdict(constant, m) == Verdict.MISSING)) {
					ctx.injector(handler, require, injectorName + " in " + matched.get(0).name + " expects the constant " + expected
									+ ", which does not occur in that method",
							ctx.changer(true) + " changed the method body; the mod needs an update or this mixin must be skipped.");
					return;
				}
			}
		}

		MissingLocal missingLocal = missingLocal(handler, ann, matched, target, require, classes, ctx);
		if (missingLocal != null) {
			ctx.injector(handler, require, injectorName + " handler " + handler.name + " captures the local variable " + missingLocal.local() + ", which "
							+ matched.get(0).name + " in " + target.name.replace('/', '.') + " " + missingLocal.lack(),
					ctx.changer(true) + " changed the method body; the mod needs an update or this mixin must be skipped.");
			return;
		}
		String otherSlot = indexedLocalOfOtherType(handler, matched, target.name, game);
		if (otherSlot != null) {
			ctx.injector(handler, require, injectorName + " handler " + handler.name + " captures the local variable of type " + otherSlot + ", which "
							+ matched.get(0).name + " in " + target.name.replace('/', '.') + " never holds there",
					ctx.changer(true) + " changed the method body; the mod needs an update or this mixin must be skipped.");
			return;
		}
		String outOfScope = slices.isEmpty() ? LocalRepairs.namedLocalOutOfScope(handler, ann, matched, ctx) : null;
		if (outOfScope != null) {
			ctx.injector(handler, require, injectorName + " handler " + handler.name + " captures the local variable " + outOfScope + ", which "
							+ matched.get(0).name + " in " + target.name.replace('/', '.') + " doesn't have in scope where the injector applies",
					ctx.changer(true) + " changed the method body; the mod needs an update or this mixin must be skipped.");
			return;
		}
		Ambiguity ambiguous = ambiguousLocal(mixin, handler, ann, matched, target.name, ctx);
		// Mixin's own discriminator throws as the injector applies, which require doesn't cover (a config that isn't required
		// survives it), as for unmatchedArgument.
		int ambiguousRequire = ambiguous != null && ambiguous.modified() ? (ctx.config().required() ? 1 : 0) : require;
		String takes = ambiguous != null && ambiguous.modified() ? " modifies the local of type " : " captures the local variable of type ";
		if (ambiguous != null && ambiguous.kept()) {
			ctx.injector(handler, ambiguousRequire, injectorName + " handler " + handler.name + takes + ambiguous.type()
							+ " by its type, of which " + loader + "'s Mixin finds more than one in " + matched.get(0).name + " in "
							+ target.name.replace('/', '.') + " there, keeping those whose scope ended before",
					"The feature this hook serves doesn't work on this " + loader + ".");
			return;
		}
		if (ambiguous != null) {
			ctx.injector(handler, ambiguousRequire, injectorName + " handler " + handler.name + takes + ambiguous.type()
							+ " by its type, which " + matched.get(0).name + " in " + target.name.replace('/', '.') + " has more than one of there",
					ctx.changer(true) + " added a local of that type; the mod needs an update or this mixin must be skipped.");
			return;
		}

		String argument = argumentNameRejected(ann);
		if (argument != null) {
			ctx.injector(handler, require, injectorName + " " + handler.name + " takes the argument " + argument + " of " + matched.get(0).name + " in "
							+ target.name.replace('/', '.') + " by its name, which " + loader + "'s Mixin doesn't know (it names arguments arg and their slot;"
							+ " Fabric's Mixin takes their names from 0.17.0)",
					"The feature this hook serves doesn't work on this " + loader + ".");
			return;
		}
		String localArgument = localArgumentNameRejected(handler);
		if (localArgument != null) {
			ctx.injector(handler, require, injectorName + " handler " + handler.name + " captures the argument " + localArgument + " of " + matched.get(0).name
							+ " in " + target.name.replace('/', '.') + " by its name, which " + loader + "'s Mixin doesn't know (it names arguments arg and their"
							+ " slot; Fabric's Mixin takes their names from 0.17.0)",
					"The feature this hook serves doesn't work on this " + loader + ".");
			return;
		}
		String definedArgument = definitionArgumentNameRejected(handler);
		if (definedArgument != null) {
			ctx.injector(handler, require, injectorName + " handler " + handler.name + "'s expression takes the argument " + definedArgument + " of "
							+ matched.get(0).name + " in " + target.name.replace('/', '.') + " by its name, which " + loader + "'s Mixin doesn't know"
							+ " (it names arguments arg and their slot; Fabric's Mixin takes their names from 0.17.0), so it matches nothing",
					"The feature this hook serves doesn't work on this " + loader + ".");
			return;
		}
		String constructorPoint = constructorPointRejected(ann, matched, ctx);
		if (constructorPoint != null) {
			ctx.injector(handler, 1, injectorName + " " + handler.name + " injects into the constructor of " + target.name.replace('/', '.') + " at @At(\""
							+ constructorPoint + "\"), which " + loader + "'s Mixin takes only at a return"
							+ (constructorInjects == ConstructorInjects.UNSAFE_POINTS ? " or a point marked unsafe" : "") + " (Fabric's Mixin takes any point after super())",
					"The feature this hook serves doesn't work on this " + loader + ".");
			return;
		}
		String beforeDelegate = ConstructorRepairs.beforeDelegateRejected(handler, ann, target, matched, ctx);
		if (beforeDelegate != null) {
			ctx.injector(handler, 1, injectorName + " " + handler.name + " takes a point in the constructor of " + target.name.replace('/', '.') + " at @At(\""
							+ beforeDelegate + "\") before its this() or super() call, where Mixin takes only a static handler: " + ctx.changer(false)
							+ " moved the point there",
					"The feature this hook serves doesn't work on this " + loader + ".");
			return;
		}

		// Mixin counts an injector's injections in all its target methods against require: a method that lost its point
		// can leave too few, though the point is found in another (FrozenLib's, where NeoForge moved a call into a lambda,
		// REQ-1). Counted only where that can happen and every target is known.
		int injections = require > 1 && !anyFuzzy ? 0 : -1;
		List<String> without = new ArrayList<>();
		// Mixin also caps them at allow (at least require, and one): more is the same critical error as too few, whatever
		// the config's required (Fabric API's furnace hook on Forge 47, whose patch makes the call it hooks twice, ALLOW-1).
		int allow = Annotations.value(ann, "allow") instanceof Integer a ? Math.max(Math.max(require, 1), a) : Integer.MAX_VALUE;
		int allowed = allow < Integer.MAX_VALUE && !anyFuzzy ? 0 : -1;
		Set<String> with = new TreeSet<>();
		for (AnnotationNode at : Annotations.list(Annotations.value(ann, "at"))) {
			String point = Annotations.value(at, "value") instanceof String v ? v.toUpperCase(Locale.ROOT) : "";
			String rawTarget = Annotations.value(at, "target") instanceof String t ? t : null;
			int ordinal = Annotations.value(at, "ordinal") instanceof Integer i ? i : -1;
			int opcode = Annotations.value(at, "opcode") instanceof Integer i ? i : -1;
			AnnotationNode slice = InjectionPoints.sliceFor(at, slices);
			Verdict verdict = Verdict.UNKNOWN;
			List<MethodNode> foundIn = new ArrayList<>();
			for (MethodNode m : matched) {
				Range range = slice == null ? Range.ALL : InjectionPoints.sliceRange(slice, m, ctx);
				boolean expression = point.equals("MIXINEXTRAS:EXPRESSION");
				String resolved = rawTarget == null ? null : ctx.resolve(rawTarget);
				Verdict v = expression ? InjectionPoints.evaluateExpression(handler, m, ctx)
						: point.equals("CONSTANT") ? InjectionPoints.constantPointVerdict(Annotations.value(at, "args"), ordinal, range, m)
						: InjectionPoints.evaluate(point, resolved, ordinal, opcode, range, m);
				if (v != Verdict.MISSING && ann.desc.equals(MixinNames.MODIFY_VARIABLE) && (point.equals("LOAD") || point.equals("STORE")) && range != Range.UNEVALUATED) {
					int slot = modifiedSlot(handler, ann, m);
					Type variable = Type.getReturnType(handler.desc);
					if (slot >= 0) {
						v = InjectionPoints.accessesLocal(point.equals("LOAD"), Type.getArgumentTypes(handler.desc)[0], slot, opcode, ordinal, range, m)
								? Verdict.FOUND : Verdict.MISSING;
					} else if (variable.getSort() != Type.VOID && !InjectionPoints.accessesAnyLocal(point.equals("LOAD"), variable, opcode, ordinal, range, m)) {
						v = Verdict.MISSING;
					}
				}
				if (injections >= 0) {
					int n = expression ? -1 : InjectionPoints.count(point, resolved, ordinal, opcode, range, m);
					if (n == 0) without.add(m.name);
					injections = n < 0 ? -1 : injections + n;
				}
				if (allowed >= 0) {
					int n = expression ? -1 : InjectionPoints.count(point, resolved, ordinal, opcode, range, m);
					if (n > 0) with.add(m.name);
					allowed = n < 0 ? -1 : allowed + n;
				}
				if (v == Verdict.FOUND) foundIn.add(m);
				if (v == Verdict.FOUND) verdict = Verdict.FOUND;
				else if (v == Verdict.MISSING && verdict == Verdict.UNKNOWN) verdict = Verdict.MISSING;
			}
			// As Mixin: a point that finds nothing adds no injection, which the injector's other points make up for. One that
			// vanilla's method lacks too, for another platform's code, is no failure where another is found (SpruceUI's wrapper
			// names NeoForge's drawScreen beside vanilla's call; SCREEN-3).
			if (verdict == Verdict.MISSING && slice == null && otherPointFound(at, Annotations.list(Annotations.value(ann, "at")), slices, matched, ctx)
					&& vanillaLacksHint(target, matched, point, rawTarget == null ? null : ctx.resolve(rawTarget), ordinal, opcode, null, ctx) != null) continue;
			if (verdict == Verdict.MISSING) {
				ctx.injector(handler, require, injectorName + " in " + matched.get(0).name + " expects @At(\"" + point + "\""
								+ (rawTarget != null ? ", target=\"" + ctx.resolve(rawTarget) + "\"" : "")
								+ (point.equals("CONSTANT") && Annotations.value(at, "args") instanceof List<?> args ? ", args=" + args : "")
								+ (ordinal >= 0 ? ", ordinal=" + ordinal : "") + "), which does not occur in that method",
						replacedHint(target, rawTarget, ctx) != null ? replacedHint(target, rawTarget, ctx)
								: notPutBackHint(target, matched.get(0), rawTarget, ctx) != null ? notPutBackHint(target, matched.get(0), rawTarget, ctx)
								: vanillaLacksHint(target, matched, point, rawTarget == null ? null : ctx.resolve(rawTarget), ordinal, opcode, slice, ctx) != null
										? vanillaLacksHint(target, matched, point, ctx.resolve(rawTarget), ordinal, opcode, slice, ctx)
								: point.equals("INVOKE") && slice == null && ctx.owner() == null && rawTarget != null
										&& repairer.narrowedHookHint(ann, ctx.resolve(rawTarget), matched) != null
										? repairer.narrowedHookHint(ann, ctx.resolve(rawTarget), matched)
								: ctx.changer(true) + " changed the method body; the mod needs an update or this mixin must be skipped.");
				return;
			}
			String neverCalled = verdict == Verdict.FOUND ? neverCalledNote(handler, injectorName, target, foundIn) : null;
			if (neverCalled != null) ctx.out().add(new PreflightFinding(Severity.INFO, ctx.configName(), ctx.mixinDotted(), neverCalled, "",
					handler.name + handler.desc));
			if (verdict == Verdict.FOUND && ann.desc.equals(MixinNames.WRAP_OPERATION) && rawTarget != null) {
				String mismatch = InjectionPoints.wrappedArityMismatch(handler, point, ctx.resolve(rawTarget), matched);
				if (mismatch != null) {
					ctx.classLevel(injectorName + " handler " + handler.name + " " + mismatch + " in " + matched.get(0).name,
							(ctx.owner() == null ? loader + "'s build of Minecraft" : ctx.changer(true)) + " calls this with different arguments; the mod needs an update or this handler must be skipped.");
					return;
				}
			}
		}
		if (allowed > allow) {
			ctx.injector(handler, 1, injectorName + " " + handler.name + " applies " + allowed + " time(s) where it allows " + allow
							+ ": its point occurs that often in " + String.join(", ", with) + " in " + target.name.replace('/', '.'),
					ctx.changer(true) + " changed " + (with.size() == 1 ? "that method" : "those methods") + "; the mod needs an update or this mixin must be skipped.");
			return;
		}
		if (injections >= 0 && injections < require) {
			ctx.injector(handler, require, injectorName + " " + handler.name + " applies " + injections + " time(s) where it requires " + require
							+ ": its point does not occur in " + String.join(", ", new TreeSet<>(without)) + " in " + target.name.replace('/', '.'),
					ctx.changer(true) + " changed " + (without.size() == 1 ? "that method" : "those methods") + "; the mod needs an update or this mixin must be skipped.");
		}
	}

	/**
	 * The target's static field a mixin's static initializer assigns (a {@code @Shadow @Mutable} one), where the platform's
	 * patch has the target's own initializer take the platform's object for it, with that object's source
	 * ({@code "TYPE_BY_STATE, which is GameData.getBlockStatePointOfInterestTypeMap"}); null otherwise. NeoForge's and
	 * Forge's {@code PoiTypes.TYPE_BY_STATE} is the map their registry callbacks keep as point-of-interest types are
	 * registered: Lithium's copy of it into a faster map left every type registered after the class loaded unknown to
	 * {@code PoiTypes.forState} on Forge (POI-2).
	 */
	private String platformFieldReplaced(ClassNode mixin, ClassNode target, Context ctx) {
		MethodNode targetInit = PreflightAsm.declared(target, "<clinit>", "()V");
		if (PreflightAsm.declared(mixin, "<clinit>", "()V") == null || targetInit == null || targetInit.instructions == null) return null;
		Map<String, String> shadows = new HashMap<>();
		for (FieldNode field : mixin.fields) {
			if ((field.access & Opcodes.ACC_STATIC) == 0 || Annotations.find(field, MixinNames.SHADOW) == null
					|| Annotations.find(field, MixinNames.MUTABLE) == null) continue;
			shadows.put(field.name + ":" + field.desc, MemberRef.parse(ctx.resolve(field.name)).nameOr(field.name));
		}
		if (shadows.isEmpty()) return null;
		// The checks read mixins without their code: only such a mixin's is read.
		ClassNode code = modClasses.readNode(mixin.name, ClassReader.SKIP_FRAMES);
		MethodNode init = code == null ? null : PreflightAsm.declared(code, "<clinit>", "()V");
		if (init == null || init.instructions == null) return null;
		for (AbstractInsnNode insn : init.instructions) {
			if (!(insn instanceof FieldInsnNode put) || put.getOpcode() != Opcodes.PUTSTATIC || !put.owner.equals(mixin.name)) continue;
			String name = shadows.get(put.name + ":" + put.desc);
			String source = name == null ? null : platformValue(targetInit, target.name, name, put.desc);
			if (source != null) return name + ", which is " + source;
		}
		return null;
	}

	/** The platform's method or field whose value {@code init} stores in {@code owner.name}, named; null for any other value. */
	private static String platformValue(MethodNode init, String owner, String name, String desc) {
		for (AbstractInsnNode insn : init.instructions) {
			if (!(insn instanceof FieldInsnNode put) || put.getOpcode() != Opcodes.PUTSTATIC || !put.owner.equals(owner) || !put.name.equals(name)
					|| !put.desc.equals(desc)) continue;
			AbstractInsnNode value = put.getPrevious();
			while (value != null && value.getOpcode() < 0) value = value.getPrevious();
			String from = value instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC ? call.owner + "." + call.name
					: value instanceof FieldInsnNode get && get.getOpcode() == Opcodes.GETSTATIC ? get.owner + "." + get.name : null;
			if (from != null && MixinNames.isPlatformCode(from)) return from.substring(from.lastIndexOf('/') + 1).replace('$', '.');
		}
		return null;
	}

	/**
	 * An injector selecting its target's methods by a bare wildcard ({@link PreflightAsm#wildcardMethods}) applies wherever
	 * its points occur in them, and Mixin stops on too few injections whatever methods it scanned: judged by their count
	 * only, where every point is counted. Balm's drag hooks select {@code MouseHandler}'s methods so, at a call Forge 52's
	 * patch moved into a hook of its own (WILD-1).
	 */
	private static void checkWildcardPoints(MethodNode handler, AnnotationNode ann, int require, List<AnnotationNode> slices, String injectorName,
			List<MethodNode> methods, ClassNode target, Context ctx) {
		if (require < 1) return;
		int injections = 0;
		List<String> points = new ArrayList<>();
		for (AnnotationNode at : Annotations.list(Annotations.value(ann, "at"))) {
			String point = Annotations.value(at, "value") instanceof String v ? v.toUpperCase(Locale.ROOT) : "";
			String rawTarget = Annotations.value(at, "target") instanceof String t ? ctx.resolve(t) : null;
			int ordinal = Annotations.value(at, "ordinal") instanceof Integer i ? i : -1;
			int opcode = Annotations.value(at, "opcode") instanceof Integer i ? i : -1;
			AnnotationNode slice = InjectionPoints.sliceFor(at, slices);
			for (MethodNode m : methods) {
				int n = InjectionPoints.count(point, rawTarget, ordinal, opcode, slice == null ? Range.ALL : InjectionPoints.sliceRange(slice, m, ctx), m);
				if (n < 0) return;
				injections += n;
			}
			points.add("@At(\"" + point + "\"" + (rawTarget != null ? ", target=\"" + rawTarget + "\"" : "") + (ordinal >= 0 ? ", ordinal=" + ordinal : "") + ")");
		}
		if (points.isEmpty() || injections >= require) return;
		ctx.injector(handler, require, injectorName + " " + handler.name + " selects the methods of " + target.name.replace('/', '.') + " by \"*\" and applies "
						+ injections + " time(s) where it requires " + require + ": " + String.join(", ", points) + " occurs "
						+ (injections == 0 ? "in none of them" : "that often in them"),
				ctx.changer(true) + " changed the code it hooks; the mod needs an update or this mixin must be skipped.");
	}

	/**
	 * The slot of the local a {@code @ModifyVariable} modifies in {@code method}, where its annotation alone tells it: its
	 * {@code index}, or with {@code argsOnly} the argument of the handler's type it names by its ordinal (the only one of
	 * that type without one), as Mixin's discriminator takes them; -1 otherwise (a name, or a local Mixin finds by the
	 * local variable table). A {@code LOAD} or {@code STORE} point then picks that slot's loads or stores only (PRE-16:
	 * Fabric API's shader import hook modifies an import's name where vanilla stores it back into its argument, a store
	 * Forge 47's patch removed, and pre-flight took any store in the method for it).
	 */
	private static int modifiedSlot(MethodNode handler, AnnotationNode injector, MethodNode method) {
		Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
		if (handlerArgs.length == 0 || Annotations.value(injector, "name") != null) return -1;
		if (Annotations.value(injector, "index") instanceof Integer index && index >= 0) return index;
		if (!Boolean.TRUE.equals(Annotations.value(injector, "argsOnly"))) return -1;
		int ordinal = Annotations.value(injector, "ordinal") instanceof Integer o ? o : -1;
		int slot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		List<Integer> matching = new ArrayList<>();
		for (Type arg : Type.getArgumentTypes(method.desc)) {
			if (arg.equals(handlerArgs[0])) matching.add(slot);
			slot += arg.getSize();
		}
		if (ordinal >= 0) return ordinal < matching.size() ? matching.get(ordinal) : -1;
		return matching.size() == 1 ? matching.get(0) : -1;
	}

	/**
	 * Mixin accepts an {@code @Inject} handler whose parameters, after MixinExtras sugar parameters are removed,
	 * are either just the callback info or the target's parameters followed by the callback info; anything else
	 * is an {@code InvalidInjectionException} when the mixin applies. Handlers that capture locals or use
	 * {@code @Coerce} are not judged.
	 */
	private static boolean acceptsCallbackSignature(MethodNode handler, AnnotationNode inject, List<MethodNode> targets) {
		if (Annotations.value(inject, "locals") != null) return true;
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null) return true;
		if (args.isEmpty() || !PreflightAsm.isCallbackInfo(args.get(args.size() - 1))) return true; // unusual shape: leave it to Mixin
		if (args.size() == 1) return true;
		List<Type> wanted = args.subList(0, args.size() - 1);
		for (MethodNode target : targets) {
			if (List.of(Type.getArgumentTypes(target.desc)).equals(wanted)) return true;
		}
		return false;
	}

	/**
	 * Whether an {@code @Inject} capturing locals ({@code locals}, its handler taking more than the target's parameters and
	 * the callback info) has one target method, with its injection points, and that method has no local variable past its
	 * parameters: Mixin can capture none there and, the handler's descriptor not being the plain one, throws "Invalid
	 * descriptor" whatever the capture mode, unless the mixin has a {@code @Surrogate} of that descriptor. NeoForge 21.1
	 * reduced {@code MappedRegistry.register} to a call of an overload taking the id, so FrozenLib's entry added event
	 * stopped the advanced corpus server (CORPUS-51) where {@code OverloadRepairs.capturedLocalsRepairs} can't move it.
	 */
	private static boolean capturesWithoutLocals(ClassNode mixin, MethodNode handler, AnnotationNode inject, List<MethodNode> targets, Context ctx) {
		if (Annotations.value(inject, "locals") == null || targets.size() != 1) return false;
		MethodNode target = targets.get(0);
		Type[] own = Type.getArgumentTypes(target.desc);
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null || args.size() <= own.length + 1 || !PreflightAsm.isCallbackInfo(args.get(own.length))) return false;
		if (target.maxLocals > OverloadRepairs.firstLocalSlot(target)) return false;
		List<AnnotationNode> ats = Annotations.list(Annotations.value(inject, "at"));
		if (ats.isEmpty() || InjectionPoints.pointsIn(ats, Annotations.list(Annotations.value(inject, "slice")), target, ctx) != Verdict.FOUND) return false;
		Type[] plain = Arrays.copyOf(own, own.length + 1);
		plain[own.length] = args.get(own.length);
		String surrogate = Type.getMethodDescriptor(Type.VOID_TYPE, plain);
		return mixin.methods.stream().noneMatch(m -> m.name.equals(handler.name) && m.desc.equals(surrogate));
	}

	/**
	 * Mixin accepts a value modifier's handler ({@link MixinNames#VALUE_MODIFIERS}) taking the value and then the target's
	 * first parameters, as many as it declares (Mixin's {@code Injector.validateParams}: Balm's {@code @ModifyVariable}
	 * takes two of three); anything else is an {@code InvalidInjectionException} when the mixin applies, whatever its
	 * {@code require}, and the whole class fails with it: Farmer's Delight's hook into {@code CropBlock.getGrowthSpeed},
	 * whose first parameter NeoForge's build made a block state, and LambDynamicLights' {@code @ModifyReturnValue} on the
	 * overload of {@code LevelRenderer.getLightColor} Mixin picks, which took {@code LevelRenderer} from every mod
	 * (CORPUS-45). A {@code @ModifyConstant} of a class constant ({@code classValue}) that Mixin finds as an
	 * {@code instanceof} takes the object and the class instead of the value, and returns whether it is one or the class
	 * to check against ({@code RedirectInjector.injectAtInstanceOf}), exactly those two (Lithium's collision context hooks,
	 * PRE-29), where Mixin finds an {@code instanceof} ({@link #refusedClassConstant}). Handlers that use {@code @Coerce}
	 * are left to Mixin.
	 */
	private static boolean acceptsModifierSignature(MethodNode handler, AnnotationNode injector, List<MethodNode> targets) {
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null || args.size() <= 1) return true;
		Type object = Type.getType(Object.class);
		Type type = Type.getType(Class.class);
		boolean instanceOf = injector.desc.equals(MixinNames.MODIFY_CONSTANT) && args.get(0).equals(object) && args.get(1).equals(type)
				&& Annotations.list(Annotations.value(injector, "constant")).stream().anyMatch(c -> Annotations.value(c, "classValue") != null);
		Type result = Type.getReturnType(handler.desc);
		if (instanceOf && !result.equals(Type.BOOLEAN_TYPE) && !result.equals(type)) return false;
		List<Type> captured = args.subList(instanceOf ? 2 : 1, args.size());
		return targets.stream().allMatch(target -> {
			List<Type> params = List.of(Type.getArgumentTypes(target.desc));
			return captured.size() <= params.size() && params.subList(0, captured.size()).equals(captured);
		});
	}

	/**
	 * The class constant ({@code classValue}) of a {@code @ModifyConstant} that Mixin finds where its handler doesn't fit,
	 * described with the method and why, or null (PRE-29). Mixin's {@code ModifyConstantInjector} modifies an
	 * {@code instanceof} with a handler taking the object and the class ({@link #acceptsModifierSignature}) and a class
	 * literal ({@code ldc}) with one taking the class, and refuses a cast; each mismatch throws as the mixin applies. The
	 * ordinal-th constant is looked at, or each without an ordinal; not a constant within a slice.
	 */
	private static String refusedClassConstant(MethodNode handler, AnnotationNode injector, List<MethodNode> targets) {
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null || !injector.desc.equals(MixinNames.MODIFY_CONSTANT) || Annotations.value(injector, "slice") != null) return null;
		boolean instanceOf = args.size() >= 2 && args.get(0).equals(Type.getType(Object.class)) && args.get(1).equals(Type.getType(Class.class));
		for (AnnotationNode constant : Annotations.list(Annotations.value(injector, "constant"))) {
			if (!(Annotations.value(constant, "classValue") instanceof Type type) || Annotations.value(constant, "slice") != null) continue;
			int ordinal = Annotations.value(constant, "ordinal") instanceof Integer n ? n : -1;
			for (MethodNode target : targets) {
				List<AbstractInsnNode> found = InjectionPoints.constantInsns(constant, target);
				for (int i = 0; i < found.size(); i++) {
					int op = found.get(i).getOpcode();
					String why = ordinal >= 0 && i != ordinal ? null
							: op == Opcodes.CHECKCAST ? "a cast there, which Mixin's @ModifyConstant refuses"
							: op == Opcodes.INSTANCEOF && !instanceOf ? "an instanceof there, whose handler Mixin requires to take the object and the class"
							: op == Opcodes.LDC && instanceOf ? "a class literal there, whose handler Mixin requires to take the class, not the object and the class"
							: null;
					if (why != null) return "the constant " + type.getClassName() + ".class (ordinal " + i + ") of " + target.name + target.desc + ", " + why;
				}
			}
		}
		return null;
	}

	/**
	 * The argument a {@code @ModifyVariable} with {@code argsOnly} picks by its handler's type alone (by an ordinal among
	 * the arguments of that type, or as the only one), where no target method takes it; null where one does, or where the
	 * handler names the argument or its slot. Mixin's discriminator then looks only at the method's parameters, by their
	 * exact type. With an ordinal and too few of that type, the injector injects nothing; without one Mixin needs exactly
	 * one and throws as it applies the mixin ("Found 0 candidate variables but exactly 1 is required"). Architectury's
	 * char-typed screen hooks modify the {@code GuiEventListener} vanilla's {@code KeyboardHandler.charTyped} lambdas
	 * take, which NeoForge's 1.21.1 build passes them as a {@code Screen}; Mixin found none (CORPUS-57). A handler can't
	 * take the {@code Screen} in its place: it may return another listener, which the lambda couldn't hold.
	 */
	static String unmatchedArgument(MethodNode handler, AnnotationNode injector, List<MethodNode> targets) {
		if (!injector.desc.equals(MixinNames.MODIFY_VARIABLE) || targets.isEmpty() || !Boolean.TRUE.equals(Annotations.value(injector, "argsOnly"))
				|| Annotations.value(injector, "name") != null || Annotations.value(injector, "index") instanceof Integer index && index >= 0
				|| Boolean.TRUE.equals(Annotations.value(injector, "print"))) return null;
		Type type = Type.getReturnType(handler.desc);
		if (type.getSort() == Type.VOID) return null;
		int ordinal = Annotations.value(injector, "ordinal") instanceof Integer o ? o : -1;
		for (MethodNode m : targets) {
			long count = List.of(Type.getArgumentTypes(m.desc)).stream().filter(type::equals).count();
			if (ordinal >= 0 ? count > ordinal : count == 1) return null;
		}
		return ordinal >= 0 ? "argument " + ordinal + " among those of type " + type.getClassName() : "the only argument of type " + type.getClassName();
	}

	/**
	 * The type of the local a {@code @ModifyVariable} picks by its type alone (as the only local of that type where it
	 * applies, or by an ordinal among them) where no target method can have a local of that type anywhere, as Mixin
	 * sees its locals ({@link #noLocalOfType}); null where one may, where the handler names the local or its slot, or
	 * where it looks only at the arguments ({@link #unmatchedArgument}). Mixin's discriminator then finds no candidate
	 * at any point: at a {@code LOAD} or {@code STORE} the point matches nothing ("has invalid IMPLICIT discriminator
	 * ... Found 0 candidate variables but exactly 1 is required"). Puzzles Lib's screen effect hook modifies the block
	 * state vanilla's {@code ScreenEffectRenderer.renderScreenEffect} stores; NeoForge's 1.21.1 build keeps the state and
	 * its position in a pair instead, and the 1.21.1 corpus client stopped as Mixin applied it (CORPUS-54). Only
	 * reference types are judged: a primitive local's type isn't read off the code as plainly.
	 */
	static String absentLocalType(MethodNode handler, AnnotationNode injector, List<MethodNode> targets, String owner) {
		if (!injector.desc.equals(MixinNames.MODIFY_VARIABLE) || targets.isEmpty() || Boolean.TRUE.equals(Annotations.value(injector, "argsOnly"))
				|| Annotations.value(injector, "name") != null || Annotations.value(injector, "index") instanceof Integer index && index >= 0
				|| Boolean.TRUE.equals(Annotations.value(injector, "print"))) return null;
		Type type = Type.getReturnType(handler.desc);
		if (type.getSort() != Type.OBJECT && type.getSort() != Type.ARRAY) return null;
		for (MethodNode m : targets) {
			if (!noLocalOfType(type, m, owner)) return null;
		}
		return type.getClassName();
	}

	/**
	 * Whether no local of the reference type {@code type} can be among {@code method}'s locals as Mixin builds them
	 * ({@code Locals.getLocalsAt}): from its arguments, its local variable table, and, where that table doesn't cover a
	 * slot, a table Mixin generates from the values the code stores. So the arguments and the table must name none of
	 * that type, and each value stored in a local must have a type read off the instruction that makes it (a call, a
	 * field read, a cast, a new object, a constant, another local the table types, a caught exception), never that
	 * type, and one type per slot (Mixin's generated table merges a slot's types into their common superclass). False
	 * where that can't be shown: no local variable table (as Mojang ships the game), a value made otherwise.
	 */
	static boolean noLocalOfType(Type type, MethodNode method, String owner) {
		if (method.instructions == null || method.instructions.size() == 0 || method.localVariables == null || method.localVariables.isEmpty()) return false;
		if (List.of(Type.getArgumentTypes(method.desc)).contains(type)) return false;
		for (LocalVariableNode local : method.localVariables) {
			if (local.desc.equals(type.getDescriptor())) return false;
		}
		Map<AbstractInsnNode, String> handlers = new HashMap<>();
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			String caught = block.type == null ? "java/lang/Throwable" : block.type;
			String previous = handlers.putIfAbsent(block.handler, caught);
			if (previous != null && !previous.equals(caught)) handlers.put(block.handler, null);
		}
		boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
		int argSlots = isStatic ? 0 : 1;
		for (Type arg : Type.getArgumentTypes(method.desc)) argSlots += arg.getSize();
		Map<Integer, Type> slotTypes = new HashMap<>();
		for (int i = 0; i < method.instructions.size(); i++) {
			AbstractInsnNode insn = method.instructions.get(i);
			if (insn.getOpcode() != Opcodes.ASTORE) continue;
			int slot = ((VarInsnNode) insn).var;
			Type stored = storedType(method, i, owner, isStatic, argSlots, handlers);
			if (stored == null || stored.equals(type)) return false;
			if (stored.getSort() == Type.VOID) continue; // null
			Type before = slotTypes.putIfAbsent(slot, stored);
			if (before != null && !before.equals(stored)) return false;
		}
		return true;
	}

	/**
	 * As {@link #absentLocalType}, where the method has a local of that type but none can be among Mixin's locals at the
	 * instructions the injector's {@code @At} picks ({@link #absentAt}): without an ordinal at any of them, as Mixin's
	 * discriminator then throws applying the injector, with one at all of them. Only call and field points ({@code INVOKE},
	 * {@code FIELD}) without a shift are judged, in methods with a local variable table. Balm's crop growth hook modifies
	 * the block state vanilla's {@code CropBlock.getGrowthSpeed} reads its farmland from, at the method's first call of
	 * {@code BlockState.is(Block)}: Forge's build asks the state {@code canSustainPlant} instead, so the first such call is
	 * one after the loop, where the state's local is gone, and the Forge 47 and 61 corpus servers stopped as Mixin applied
	 * it (CORPUS-54).
	 */
	static String absentLocalTypeAtPoints(MethodNode handler, AnnotationNode injector, List<MethodNode> targets, String owner, Context ctx) {
		if (!injector.desc.equals(MixinNames.MODIFY_VARIABLE) || targets.isEmpty() || Boolean.TRUE.equals(Annotations.value(injector, "argsOnly"))
				|| Annotations.value(injector, "name") != null || Annotations.value(injector, "index") instanceof Integer index && index >= 0
				|| Boolean.TRUE.equals(Annotations.value(injector, "print"))) return null;
		Type type = Type.getReturnType(handler.desc);
		if (type.getSort() != Type.OBJECT && type.getSort() != Type.ARRAY) return null;
		boolean implicit = !(Annotations.value(injector, "ordinal") instanceof Integer o && o >= 0);
		List<AnnotationNode> slices = Annotations.list(Annotations.value(injector, "slice"));
		boolean anyAbsent = false;
		boolean allAbsent = true;
		boolean anyPoint = false;
		for (AnnotationNode at : Annotations.list(Annotations.value(injector, "at"))) {
			for (MethodNode m : targets) {
				List<Integer> picked = pickedAt(at, slices, m, ctx);
				if (picked == null) {
					// Points not judged here may have the local.
					allAbsent = false;
					continue;
				}
				for (int index : picked) {
					anyPoint = true;
					if (absentAt(type, m, index, owner)) anyAbsent = true;
					else allAbsent = false;
				}
			}
		}
		return (implicit ? anyAbsent : anyPoint && allAbsent) ? type.getClassName() : null;
	}

	/**
	 * The instructions an {@code @At} picks in a method with a local variable table, where the locals Mixin finds at them
	 * are judged ({@link #absentAt}, {@link #localsOfTypeAt}): a call or field point ({@code INVOKE}, {@code FIELD}) without
	 * a shift, in its slice. Null for any other point, a method without a table, a fuzzy target or a slice that can't be
	 * worked out.
	 */
	private static List<Integer> pickedAt(AnnotationNode at, List<AnnotationNode> slices, MethodNode m, Context ctx) {
		String point = Annotations.value(at, "value") instanceof String v ? v.toUpperCase(Locale.ROOT) : "";
		String rawTarget = Annotations.value(at, "target") instanceof String t ? t : null;
		boolean shifted = Annotations.value(at, "shift") instanceof String[] shift && shift.length == 2 && !shift[1].equals("NONE")
				|| Annotations.value(at, "by") instanceof Integer by && by != 0;
		if (!point.equals("INVOKE") && !point.equals("FIELD") || rawTarget == null || shifted || m.instructions == null
				|| m.localVariables == null || m.localVariables.isEmpty()) return null;
		AnnotationNode slice = InjectionPoints.sliceFor(at, slices);
		return InjectionPoints.indexes(point, ctx.resolve(rawTarget), Annotations.value(at, "ordinal") instanceof Integer n ? n : -1,
				Annotations.value(at, "opcode") instanceof Integer n ? n : -1, slice == null ? Range.ALL : InjectionPoints.sliceRange(slice, m, ctx), m);
	}

	/**
	 * The most locals of its type a {@code @ModifyVariable} picking its local by an ordinal among those of its type
	 * ({@code ordinal}, no name or slot) can find at any instruction its {@code @At} points pick, where that is no more
	 * than the ordinal: Mixin's discriminator then finds no local at any of them and the injector injects nothing, which
	 * {@code require} judges (Apoli's {@code modifyEffectiveTool} modifies the second boolean in scope at the
	 * {@code ItemStack.mineBlock} call in {@code ServerPlayerGameMode.destroyBlock}, vanilla's tool check; Forge 47's patch
	 * declares the other one, the block's removal, after that call, and a Forge 47 server with Origins stopped: "(0/1)
	 * succeeded", PRE-25). Judged for a type whose locals Mixin takes only from the method's local variable table
	 * ({@link #narrowLocalsAtMost}): boolean, byte, char and short, at unshifted call and field points, in methods with a
	 * table. -1 where it may find more, or isn't judged.
	 */
	static int ordinalBeyondLocals(MethodNode handler, AnnotationNode injector, List<MethodNode> targets, Context ctx) {
		if (!injector.desc.equals(MixinNames.MODIFY_VARIABLE) || targets.isEmpty() || Boolean.TRUE.equals(Annotations.value(injector, "argsOnly"))
				|| Annotations.value(injector, "name") != null || Annotations.value(injector, "index") instanceof Integer index && index >= 0
				|| Boolean.TRUE.equals(Annotations.value(injector, "print")) || !(Annotations.value(injector, "ordinal") instanceof Integer ordinal) || ordinal < 0) {
			return -1;
		}
		Type type = Type.getReturnType(handler.desc);
		if (!List.of(Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT).contains(type.getSort())) return -1;
		List<AnnotationNode> slices = Annotations.list(Annotations.value(injector, "slice"));
		int most = -1;
		for (AnnotationNode at : Annotations.list(Annotations.value(injector, "at"))) {
			String point = Annotations.value(at, "value") instanceof String v ? v.toUpperCase(Locale.ROOT) : "";
			String rawTarget = Annotations.value(at, "target") instanceof String t ? t : null;
			boolean shifted = Annotations.value(at, "shift") instanceof String[] shift && shift.length == 2 && !shift[1].equals("NONE")
					|| Annotations.value(at, "by") instanceof Integer by && by != 0;
			if (!point.equals("INVOKE") && !point.equals("FIELD") || rawTarget == null || shifted) return -1;
			AnnotationNode slice = InjectionPoints.sliceFor(at, slices);
			for (MethodNode m : targets) {
				if (m.instructions == null || m.localVariables == null || m.localVariables.isEmpty()) return -1;
				Range range = slice == null ? Range.ALL : InjectionPoints.sliceRange(slice, m, ctx);
				List<Integer> picked = range == Range.UNEVALUATED ? null : InjectionPoints.indexes(point, ctx.resolve(rawTarget),
						Annotations.value(at, "ordinal") instanceof Integer n ? n : -1, Annotations.value(at, "opcode") instanceof Integer n ? n : -1, range, m);
				if (picked == null) return -1;
				for (int index : picked) {
					int found = narrowLocalsAtMost(type, m, index);
					if (found > ordinal) return -1;
					most = Math.max(most, found);
				}
			}
		}
		return most;
	}

	/**
	 * At most how many locals of {@code type}, boolean, byte, char or short, are among the locals Mixin builds at the
	 * instruction at {@code point} ({@code Locals.getLocalsAt}, whatever its version). Mixin gives a slot a local at each
	 * store (from the instruction after it), load and stack map frame on its walk up to the point, the entry of the local
	 * variable table covering that instruction for the slot, else one its generated table has (an analyser's types, which
	 * give these an int's), else any other entry for the slot. A frame gives slots up to its size as Mixin counts it (each
	 * appending frame at least the argument slots more, a full frame its locals) and those below the highest slot a store
	 * or load gave. So: the arguments of the type, and the slots below the highest of those bounds with an entry of that
	 * type in the table.
	 */
	static int narrowLocalsAtMost(Type type, MethodNode method, int point) {
		boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
		int initial = isStatic ? 0 : 1;
		Map<Integer, Type> arguments = new HashMap<>();
		for (Type arg : Type.getArgumentTypes(method.desc)) {
			arguments.put(initial, arg);
			initial += arg.getSize();
		}
		int reach = initial;
		int frameSize = initial;
		for (int i = 0; i <= point && i < method.instructions.size(); i++) {
			AbstractInsnNode insn = method.instructions.get(i);
			if (insn instanceof VarInsnNode var) {
				boolean load = var.getOpcode() >= Opcodes.ILOAD && var.getOpcode() <= Opcodes.ALOAD;
				int size = var.getOpcode() == Opcodes.LLOAD || var.getOpcode() == Opcodes.DLOAD || var.getOpcode() == Opcodes.LSTORE
						|| var.getOpcode() == Opcodes.DSTORE ? 2 : 1;
				// A store gives its slot a local from the next instruction on.
				if (load || i < point) reach = Math.max(reach, var.var + size);
			} else if (insn instanceof FrameNode frame && frame.type != Opcodes.F_SAME && frame.type != Opcodes.F_SAME1) {
				int width = 0;
				for (Object local : frame.local == null ? List.of() : frame.local) width += local == Opcodes.LONG || local == Opcodes.DOUBLE ? 2 : 1;
				frameSize = switch (frame.type) {
					case Opcodes.F_NEW, Opcodes.F_FULL -> Math.max(initial, width);
					case Opcodes.F_APPEND -> frameSize + Math.max(initial, width);
					default -> frameSize;
				};
				reach = Math.max(reach, frameSize);
			}
		}
		int found = 0;
		for (int slot = isStatic ? 0 : 1; slot < reach; slot++) {
			int s = slot;
			if (type.equals(arguments.get(slot)) || method.localVariables.stream().anyMatch(lv -> lv.index == s && lv.desc.equals(type.getDescriptor()))) found++;
		}
		return found;
	}

	/** {@link #keptLocalTypes}' type of a slot whose local can't be told. */
	static final String UNTOLD = "?";

	/**
	 * The type of the local SpongePowered's Mixin keeps in each slot of a method at the instruction at {@code point}, as it
	 * walks the method with the frames ModLauncher hands it, the frames its bytes have, compressed ({@code Locals.getLocalsAt},
	 * read in 0.8.5 and 0.8.7; PRE-26): {@code this} and the arguments, then, at each store (from the instruction after it)
	 * and load, the entry of the local variable table covering it for the slot, the slot after a long or double emptied. A
	 * same frame changes nothing, so a local stays once its scope has ended, until the slot is stored or loaded again (Forge
	 * 47's {@code AbstractMinecart.tick} keeps the three doubles of its client branch at the first {@code Vec3.add} call
	 * after it). Any other frame may look a slot up again, and Mixin looks a slot no entry covers up in a table of its own,
	 * so such a slot is {@link #UNTOLD} until it is stored or loaded again; but where the frame comes just after a store
	 * (labels and lines alone between) and lists the stored slot with a type (from the start for a full frame, among its
	 * new locals for an append), Mixin looks the slot up from the entry covering the frame, the one the store's local
	 * is: the slot keeps it (PRE-33: where SEAM-8's put-back's branches meet after the platform's store). Null for a slot
	 * holding none.
	 */
	static String[] keptLocalTypes(MethodNode method, String owner, int point) {
		String[] kept = new String[method.maxLocals];
		// The width of each local the last frame states, as the frames' types read them (the method's own at its start).
		List<Integer> widths = new ArrayList<>();
		int slot = 0;
		if ((method.access & Opcodes.ACC_STATIC) == 0) {
			kept[slot++] = Type.getObjectType(owner).getDescriptor();
			widths.add(1);
		}
		for (Type arg : Type.getArgumentTypes(method.desc)) {
			if (slot < kept.length) kept[slot] = arg.getDescriptor();
			slot += arg.getSize();
			widths.add(arg.getSize());
		}
		boolean widthsKnown = true;
		VarInsnNode store = null;
		// The slot of the store just before, labels and lines alone since, and what it holds; -1 for none.
		int justStored = -1;
		String justStoredType = null;
		for (int i = 0; i <= point && i < method.instructions.size(); i++) {
			AbstractInsnNode insn = method.instructions.get(i);
			if (store != null) {
				String stored = coveringType(method, i, store.var);
				kept[store.var] = stored;
				if (store.var + 1 < kept.length && (stored.equals(UNTOLD) || Type.getType(stored).getSize() == 2)) {
					kept[store.var + 1] = stored.equals(UNTOLD) ? UNTOLD : null;
				}
				justStored = stored.equals(UNTOLD) ? -1 : store.var;
				justStoredType = stored;
				store = null;
			}
			if (insn.getOpcode() >= 0) justStored = -1;
			if (insn instanceof FrameNode frame && frame.type != Opcodes.F_SAME && frame.type != Opcodes.F_SAME1) {
				Arrays.fill(kept, UNTOLD);
				int stored = justStored;
				justStored = -1;
				List<Object> listed = frame.local == null ? List.of() : frame.local;
				int from;
				if (frame.type == Opcodes.F_FULL || frame.type == Opcodes.F_NEW) {
					widths.clear();
					widthsKnown = true;
					from = 0;
				} else if (frame.type == Opcodes.F_APPEND && widthsKnown) {
					from = widths.stream().mapToInt(Integer::intValue).sum();
				} else {
					// A chop, or an append past one: what each listed local's slot is isn't followed further.
					if (frame.type == Opcodes.F_CHOP) for (int c = 0; c < listed.size() && !widths.isEmpty(); c++) widths.remove(widths.size() - 1);
					if (frame.type == Opcodes.F_APPEND) widthsKnown = false;
					continue;
				}
				int at = from;
				for (Object type : listed) {
					int width = type == Opcodes.LONG || type == Opcodes.DOUBLE ? 2 : 1;
					widths.add(width);
					boolean typed = type instanceof String || type == Opcodes.INTEGER || type == Opcodes.FLOAT || type == Opcodes.LONG || type == Opcodes.DOUBLE;
					if (at == stored && typed && justStoredType.equals(coveringType(method, i, at))) {
						kept[at] = justStoredType;
						if (width == 2 && at + 1 < kept.length) kept[at + 1] = null;
					}
					at += width;
				}
			} else if (insn instanceof VarInsnNode var) {
				if (var.getOpcode() >= Opcodes.ILOAD && var.getOpcode() <= Opcodes.ALOAD) {
					kept[var.var] = coveringType(method, i, var.var);
				} else {
					store = var;
				}
			}
		}
		return kept;
	}

	/** The type of the last entry of the method's local variable table for a slot covering the instruction at {@code index}; {@link #UNTOLD} for none. */
	private static String coveringType(MethodNode method, int index, int slot) {
		String found = UNTOLD;
		for (LocalVariableNode lv : method.localVariables) {
			if (lv.index == slot && method.instructions.indexOf(lv.start) <= index && index < method.instructions.indexOf(lv.end)) found = lv.desc;
		}
		return found;
	}

	/**
	 * Whether no local of the reference type {@code type} can be among the locals Mixin builds at the instruction at
	 * {@code point} ({@code Locals.getLocalsAt}, whatever its version). Mixin walks the method's instructions in order up
	 * to the point, setting a slot at each store, load and stack map frame to the entry of the local variable table that
	 * covers that instruction there, or, where none does, to any other entry for the slot (or one its generated table
	 * has). So: no argument and no entry covering the point has that type; each slot with an entry of that type is
	 * stored to after the last of those entries ends before the point, every instruction from there to the point covered
	 * by an entry of the slot (none of that type, then); and the other slots never hold a value of that type, their
	 * stores typed as {@link #noLocalOfType} reads them, or are stored to before the point and covered so from there
	 * (LOCAL-6: NeoForge 21.1's {@code CampfireBlock.useItemOn} keeps the block entity it tests in the slot it then stores
	 * the held item in, which the table names from there on).
	 */
	static boolean absentAt(Type type, MethodNode method, int point, String owner) {
		return absentAt(type, method, point, owner, slot -> false, null);
	}

	/**
	 * {@link #absentAt(Type, MethodNode, int, String)} of every slot but those {@code but} takes. With {@code generated},
	 * of a method read with its frames, the values stored are typed as Mixin's generated table types them, its verifier's
	 * types ({@link #flowType}): a slot stored values of several types holds one of them, or a superclass of one where
	 * they meet, so none of that type where it is neither one of them nor a superclass of one, as far as the classes'
	 * superclasses tell ({@link #mayBeTyped}); a parameter's slot holds its type too; a slot nothing gives a local up to
	 * the point holds none ({@link #untouched}), nor one that neither the method's table nor the generated one types so
	 * anywhere from its last store before the point on ({@link #cleared}); nothing is told of {@code Object}, which the
	 * verifier types a null and unlike values. Without it (null), one type per slot.
	 */
	static boolean absentAt(Type type, MethodNode method, int point, String owner, IntPredicate but, GeneratedLocals generated) {
		Function<String, ClassIndex.ClassInfo> hierarchy = generated == null ? null : generated.hierarchy;
		InsnList insns = method.instructions;
		boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
		if (!isStatic && Type.getObjectType(owner).equals(type) && !but.test(0)) return false;
		int parameter = isStatic ? 0 : 1;
		for (Type arg : Type.getArgumentTypes(method.desc)) {
			if (arg.equals(type) && !but.test(parameter)) return false;
			parameter += arg.getSize();
		}
		String desc = type.getDescriptor();
		if (hierarchy != null && desc.equals("Ljava/lang/Object;")) return false;
		Map<Integer, Integer> lastEnd = new HashMap<>();
		for (LocalVariableNode local : method.localVariables) {
			if (!local.desc.equals(desc) || but.test(local.index)) continue;
			int start = insns.indexOf(local.start);
			int end = insns.indexOf(local.end);
			if (start <= point && end > point) return false;
			lastEnd.merge(local.index, end <= point ? end : 0, Math::max);
		}
		for (Map.Entry<Integer, Integer> slot : lastEnd.entrySet()) {
			if (!overwritten(method, slot.getKey(), slot.getValue(), point) && !cleared(type, slot.getKey(), point, generated)) return false;
		}
		Map<AbstractInsnNode, String> handlers = catchTypes(method);
		int argSlots = isStatic ? 0 : 1;
		Map<Integer, Set<Type>> slotTypes = new HashMap<>();
		for (Type arg : Type.getArgumentTypes(method.desc)) {
			if (hierarchy != null) slotTypes.put(argSlots, new HashSet<>(Set.of(arg)));
			argSlots += arg.getSize();
		}
		// The slots that may hold a value of the type somewhere.
		Set<Integer> suspect = new HashSet<>();
		for (int i = 0; i < insns.size(); i++) {
			AbstractInsnNode insn = insns.get(i);
			if (insn.getOpcode() != Opcodes.ASTORE) continue;
			int slot = ((VarInsnNode) insn).var;
			if (but.test(slot) || lastEnd.containsKey(slot)) continue;
			Type stored = hierarchy == null ? storedType(method, i, owner, isStatic, argSlots, handlers) : flowType(method, i, owner, isStatic, argSlots, handlers);
			if (stored == null || stored.equals(type)) suspect.add(slot);
			else if (stored.getSort() != Type.VOID) slotTypes.computeIfAbsent(slot, k -> new HashSet<>()).add(stored);
		}
		slotTypes.forEach((slot, types) -> {
			if (types.size() > 1 && (hierarchy == null || types.stream().anyMatch(stored -> mayBeTyped(stored, type, hierarchy)))) suspect.add(slot);
		});
		for (int slot : suspect) {
			if (but.test(slot) || lastEnd.containsKey(slot)) continue;
			if (!overwritten(method, slot, 0, point) && !(generated != null && slot >= argSlots && untouched(method, slot, point))
					&& !cleared(type, slot, point, generated)) return false;
		}
		return true;
	}

	/**
	 * Whether no local Mixin gives {@code slot} from its last store before the instruction at {@code point} on (from the
	 * method's start, for a slot past the parameters never stored to before it) is of the reference type {@code type}: at
	 * each instruction from the one after that store to the point, where a load or a stack map frame may look the slot up,
	 * the method's local variable table covers the slot with an entry of another type, or the generated table's entry is of
	 * another ({@link GeneratedLocals}). False where that isn't told, or without the generated table.
	 */
	private static boolean cleared(Type type, int slot, int point, GeneratedLocals generated) {
		if (generated == null || !generated.typed) return false;
		MethodNode method = generated.method;
		int from = Math.min(point, method.instructions.size()) - 1;
		while (from >= 0 && !storesTo(method.instructions.get(from), slot)) from--;
		if (from < 0 && slot < OverloadRepairs.firstLocalSlot(method)) return false;
		for (int i = from + 1; i <= point; i++) {
			String covering = coveringType(method, i, slot);
			if (covering.equals(UNTOLD) ? generated.typeAt(type, slot, i) != GeneratedLocals.NOT : covering.equals(type.getDescriptor())) return false;
		}
		return true;
	}

	/**
	 * Whether nothing gives {@code slot} a local up to the instruction at {@code point} as Mixin walks the method read with
	 * its frames: no load of it or store to it, and no stack map frame. A slot past the parameters holds none there.
	 */
	private static boolean untouched(MethodNode method, int slot, int point) {
		for (int i = 0; i <= point && i < method.instructions.size(); i++) {
			AbstractInsnNode insn = method.instructions.get(i);
			if (insn instanceof FrameNode || insn instanceof VarInsnNode var && var.var == slot) return false;
		}
		return true;
	}

	/**
	 * Whether Mixin's locals hold one of the reference type {@code type} in {@code slot} at the instruction at
	 * {@code point} ({@code Locals.getLocalsAt}, whatever its version), in a slot the local variable table doesn't cover
	 * there, which Mixin types from the table it generates from the method's code (PRE-36: the iterator of an enhanced
	 * {@code for} loop, which javac leaves out of the table). The last thing to give the slot a local up to the point must
	 * be a load of it, no stack map frame after it (a frame may give each slot another local, by Mixin's count of its
	 * locals, which differs between versions and frame encodings): Mixin gives the slot the generated entry covering the
	 * load, which must be of that type ({@link GeneratedLocals}: the value loaded is of it whichever way the load is
	 * reached, and was so the instruction before; a load right after its store is covered by the entry before).
	 */
	static boolean heldAt(Type type, int slot, int point, GeneratedLocals generated) {
		InsnList insns = generated.method.instructions;
		for (int i = Math.min(point, insns.size() - 1); i >= 0; i--) {
			AbstractInsnNode insn = insns.get(i);
			if (insn instanceof FrameNode || storesTo(insn, slot)) return false;
			if (insn instanceof VarInsnNode var && var.var == slot) {
				return var.getOpcode() == Opcodes.ALOAD && !covered(generated.method, slot, i) && generated.typeAt(type, slot, i) == GeneratedLocals.IS;
			}
		}
		return false;
	}

	/** Whether an instruction stores to {@code slot}: a store there, or of a long or double in the slot before it. */
	private static boolean storesTo(AbstractInsnNode insn, int slot) {
		if (!(insn instanceof VarInsnNode var) || var.getOpcode() < Opcodes.ISTORE || var.getOpcode() > Opcodes.ASTORE) return false;
		return var.var == slot || var.var == slot - 1 && (var.getOpcode() == Opcodes.LSTORE || var.getOpcode() == Opcodes.DSTORE);
	}

	/**
	 * How many locals of the reference type {@code type} Mixin's discriminator finds at the instruction at {@code point} of
	 * a method whose local variable table has none of that type, among those Mixin types from the table it generates from
	 * the method's code: 0 ({@link #absentAt}), 1 (one slot holds one, {@link #heldAt}, and no other can), 2 for more
	 * (several slots hold one), -1 where that can't be told. No slot is told to hold one where Mixin's verifier may not
	 * type the method ({@link #verifierTypes}).
	 */
	static int localsOfTypeAt(Type type, int point, GeneratedLocals generated) {
		MethodNode method = generated.method;
		int held = -1;
		for (int slot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1; slot < method.maxLocals; slot++) {
			if (!heldAt(type, slot, point, generated)) continue;
			if (held >= 0) return 2;
			held = slot;
		}
		int holding = held;
		if (!absentAt(type, method, point, generated.owner, slot -> slot == holding, generated)) return -1;
		return held < 0 ? 0 : 1;
	}

	/**
	 * Whether Mixin's verifier types the whole of a method, so that the table Mixin generates from it has each slot's
	 * types ({@link GeneratedLocals}); where it stops, the table is left as far as it got, and a slot the code types may
	 * have no local. It stops in an interface's method: SpongePowered's verifier takes every class for no interface, and fails at
	 * the first value used as the interface itself (read in 0.8.5 and 0.8.7, {@code MixinVerifier}; so in Forge 52's
	 * {@code DispenseItemBehavior.bootStrap}). And it stops at a class it can't read where it compares two types (Fabric's
	 * and SpongePowered's alike): so every class the method names, in its descriptor, its instructions' owners,
	 * descriptors and types and its try blocks, must be one the game or the libraries have on the running side
	 * ({@code hierarchy}), as must the class's own supertypes: a method of the game's naming a client class has none of
	 * its slots typed on a server.
	 */
	static boolean verifierTypes(ClassNode owner, MethodNode method, Function<String, ClassIndex.ClassInfo> hierarchy) {
		if ((owner.access & Opcodes.ACC_INTERFACE) != 0) return false;
		Set<String> named = new HashSet<>();
		named.add(owner.name);
		if (owner.superName != null) named.add(owner.superName);
		if (owner.interfaces != null) named.addAll(owner.interfaces);
		addNamed(named, Type.getMethodType(method.desc));
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			if (block.type != null) named.add(block.type);
		}
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) {
				addNamed(named, Type.getObjectType(call.owner));
				addNamed(named, Type.getMethodType(call.desc));
			} else if (insn instanceof FieldInsnNode field) {
				addNamed(named, Type.getObjectType(field.owner));
				addNamed(named, Type.getType(field.desc));
			} else if (insn instanceof TypeInsnNode type) {
				addNamed(named, Type.getObjectType(type.desc));
			} else if (insn instanceof MultiANewArrayInsnNode array) {
				addNamed(named, Type.getType(array.desc));
			} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
				addNamed(named, Type.getMethodType(dynamic.desc));
			} else if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Type constant) {
				addNamed(named, constant);
			}
		}
		for (String name : named) {
			if (hierarchy.apply(name) == null) return false;
		}
		return true;
	}

	/** Adds the classes a type names: itself, an array's elements', a method type's parameters' and result's. */
	private static void addNamed(Set<String> named, Type type) {
		switch (type.getSort()) {
			case Type.OBJECT -> named.add(type.getInternalName());
			case Type.ARRAY -> addNamed(named, type.getElementType());
			case Type.METHOD -> {
				for (Type arg : type.getArgumentTypes()) addNamed(named, arg);
				addNamed(named, type.getReturnType());
			}
			default -> {
			}
		}
	}

	/** The type each exception handler of the method catches, by its label; null where its try blocks catch different types. */
	static Map<AbstractInsnNode, String> catchTypes(MethodNode method) {
		Map<AbstractInsnNode, String> handlers = new HashMap<>();
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			String caught = block.type == null ? "java/lang/Throwable" : block.type;
			String previous = handlers.putIfAbsent(block.handler, caught);
			if (previous != null && !previous.equals(caught)) handlers.put(block.handler, null);
		}
		return handlers;
	}

	/**
	 * Whether slot {@code slot} of a method never holds a value of {@code type} (not {@code Object}) as Mixin builds the
	 * method's locals ({@code Locals.getLocalsAt}), which an {@code @Local(index = N)} capture needs it to (MixinExtras
	 * finds it with Mixin's discriminator, which takes the slot only where its local's type is the handler's, exactly).
	 * Mixin types the slot at each store, load and stack map frame by the entry of the local variable table that covers
	 * the instruction there, else by the table it generates from the method's code (its verifier's types), else by any
	 * entry for the slot. So: the method has a table (Mojang's builds have none, and Mixin's generated types aren't read
	 * here), the slot is not an argument's, and no entry for it has the type; for a primitive type, no instruction stores
	 * one of its kind there (an {@code int}'s store or increment for {@code int}, {@code boolean}, {@code byte},
	 * {@code char} and {@code short}, which the verifier doesn't tell apart); for a class or array type, each value stored
	 * there has a type read off plainly ({@link #storedType}) that is neither the type nor a subclass of it (as the
	 * verifier, merging two values, may type the slot by a superclass of theirs), as far as {@code hierarchy} tells.
	 */
	static boolean slotNeverHolds(Type type, MethodNode method, int slot, String owner, ClassIndex hierarchy) {
		if (type.getSort() == Type.VOID || type.getSort() == Type.METHOD || type.getDescriptor().equals("Ljava/lang/Object;")
				|| method.instructions == null || method.instructions.size() == 0 || method.localVariables == null || method.localVariables.isEmpty()) {
			return false;
		}
		boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
		int argSlots = isStatic ? 0 : 1;
		for (Type arg : Type.getArgumentTypes(method.desc)) argSlots += arg.getSize();
		if (slot < argSlots) return false;
		for (LocalVariableNode local : method.localVariables) {
			if (local.index == slot && local.desc.equals(type.getDescriptor())) return false;
		}
		if (type.getSort() != Type.OBJECT && type.getSort() != Type.ARRAY) {
			int store = type.getOpcode(Opcodes.ISTORE);
			for (int i = 0; i < method.instructions.size(); i++) {
				AbstractInsnNode insn = method.instructions.get(i);
				if (insn instanceof VarInsnNode v && v.var == slot && v.getOpcode() == store
						|| insn instanceof IincInsnNode inc && inc.var == slot && store == Opcodes.ISTORE) return false;
			}
			return true;
		}
		Map<AbstractInsnNode, String> handlers = catchTypes(method);
		for (int i = 0; i < method.instructions.size(); i++) {
			if (!(method.instructions.get(i) instanceof VarInsnNode store) || store.var != slot || store.getOpcode() != Opcodes.ASTORE) continue;
			Type stored = storedType(method, i, owner, isStatic, argSlots, handlers);
			if (stored == null || stored.getSort() != Type.VOID && mayBeTyped(stored, type, hierarchy::get)) return false;
		}
		return true;
	}

	/**
	 * Whether the verifier may type a value of {@code stored} as {@code type} where it merges it with others: the types
	 * are the same, or {@code type} is a superclass of {@code stored}'s (an interface type only ever comes from a value of
	 * it). True where that can't be told (an array, a class the hierarchy doesn't have).
	 */
	static boolean mayBeTyped(Type stored, Type type, Function<String, ClassIndex.ClassInfo> hierarchy) {
		if (stored.equals(type)) return true;
		if (stored.getSort() == Type.ARRAY || type.getSort() == Type.ARRAY) return stored.getSort() == Type.ARRAY && type.getSort() == Type.ARRAY;
		if (stored.getSort() != Type.OBJECT) return false;
		String wanted = type.getInternalName();
		for (String c = stored.getInternalName(); !c.equals("java/lang/Object"); ) {
			if (c.equals(wanted)) return true;
			ClassIndex.ClassInfo info = hierarchy.apply(c);
			if (info == null || info.superName() == null) return true;
			c = info.superName();
		}
		return false;
	}

	/**
	 * The first {@code @Local(index = N)} a handler's parameters capture whose slot holds no value of its type in any
	 * target method ({@link #slotNeverHolds}), as "type at slot N"; null where none does or that can't be shown. MixinExtras
	 * then finds no local ("Unable to find matching local!"), and the injector none of its targets (CORPUS-55: Porting Lib
	 * Entity's {@code GuiMixin} takes {@code @Local(index = 8) MobEffectInstance} in {@code Gui.renderEffects}, where Forge
	 * 47's build, recompiled from decompiled source, keeps the effect in another slot, and its draw position and alpha
	 * too). The index counts only without an ordinal or names, outside {@code argsOnly}; a {@code LocalRef}'s type is in its
	 * signature, which isn't read here (a primitive's ref holds that primitive).
	 */
	static String indexedLocalOfOtherType(MethodNode handler, List<MethodNode> targets, String owner, ClassIndex hierarchy) {
		if (targets.isEmpty()) return null;
		Type[] params = Type.getArgumentTypes(handler.desc);
		for (int i = 0; i < params.length; i++) {
			for (AnnotationNode a : Annotations.ofParameter(handler, i)) {
				Integer index = indexOnly(a);
				Type type = LocalRepairs.heldType(params[i]);
				if (index == null || type == null) continue;
				if (targets.stream().allMatch(m -> slotNeverHolds(type, m, index, owner, hierarchy))) return type.getClassName() + " at slot " + index;
			}
		}
		return null;
	}

	/**
	 * The slot an {@code @Local} takes its local by: its {@code index}, where it has no ordinal or names and isn't
	 * {@code argsOnly}, as Mixin's discriminator reads them (an ordinal first, then the index); null otherwise.
	 */
	static Integer indexOnly(AnnotationNode local) {
		if (!local.desc.equals(MixinNames.LOCAL) || !(Annotations.value(local, "index") instanceof Integer index) || index < 0
				|| Annotations.value(local, "ordinal") instanceof Integer o && o >= 0 || Annotations.value(local, "name") instanceof List<?> n && !n.isEmpty()
				|| Boolean.TRUE.equals(Annotations.value(local, "argsOnly"))) return null;
		return index;
	}

	/**
	 * Whether a store to {@code slot} at or after {@code from - 1} and before {@code point} is followed, up to the point,
	 * only by instructions an entry of the local variable table for that slot covers.
	 */
	private static boolean overwritten(MethodNode method, int slot, int from, int point) {
		InsnList insns = method.instructions;
		for (int i = point - 1; i >= Math.max(from - 1, 0); i--) {
			if (!(insns.get(i) instanceof VarInsnNode store) || store.var != slot || store.getOpcode() < Opcodes.ISTORE || store.getOpcode() > Opcodes.ASTORE) {
				continue;
			}
			for (int at = i + 1; at <= point; at++) {
				if (!covered(method, slot, at)) return false;
			}
			return true;
		}
		return false;
	}

	private static boolean covered(MethodNode method, int slot, int at) {
		for (LocalVariableNode local : method.localVariables) {
			if (local.index == slot && method.instructions.indexOf(local.start) <= at && method.instructions.indexOf(local.end) > at) return true;
		}
		return false;
	}

	/**
	 * The type of the value the {@code ASTORE} at {@code index} stores, read off the instruction right before it (none
	 * in between but line numbers); {@code VOID} for null, null where it can't be read off that plainly.
	 */
	private static Type storedType(MethodNode method, int index, String owner, boolean isStatic, int argSlots, Map<AbstractInsnNode, String> handlers) {
		AbstractInsnNode producer = method.instructions.get(index).getPrevious();
		while (producer instanceof LineNumberNode) producer = producer.getPrevious();
		if (producer instanceof FrameNode) {
			// A caught exception, stored where its handler starts.
			AbstractInsnNode label = producer.getPrevious();
			while (label instanceof LineNumberNode) label = label.getPrevious();
			String caught = label instanceof LabelNode ? handlers.get(label) : null;
			return caught == null ? null : Type.getObjectType(caught);
		}
		if (producer instanceof LabelNode) {
			String caught = handlers.get(producer);
			return caught == null ? null : Type.getObjectType(caught);
		}
		if (producer == null) return null;
		switch (producer.getOpcode()) {
			case Opcodes.ACONST_NULL:
				return Type.VOID_TYPE;
			case Opcodes.INVOKEVIRTUAL:
			case Opcodes.INVOKESTATIC:
			case Opcodes.INVOKEINTERFACE:
				return Type.getReturnType(((MethodInsnNode) producer).desc);
			case Opcodes.INVOKESPECIAL: {
				MethodInsnNode call = (MethodInsnNode) producer;
				return call.name.equals("<init>") ? Type.getObjectType(call.owner) : Type.getReturnType(call.desc);
			}
			case Opcodes.INVOKEDYNAMIC:
				return Type.getReturnType(((InvokeDynamicInsnNode) producer).desc);
			case Opcodes.GETFIELD:
			case Opcodes.GETSTATIC:
				return Type.getType(((FieldInsnNode) producer).desc);
			case Opcodes.CHECKCAST:
				return Type.getObjectType(((TypeInsnNode) producer).desc);
			case Opcodes.ANEWARRAY:
				return Type.getType("[" + Type.getObjectType(((TypeInsnNode) producer).desc).getDescriptor());
			case Opcodes.MULTIANEWARRAY:
				return Type.getType(((MultiANewArrayInsnNode) producer).desc);
			case Opcodes.LDC: {
				Object constant = ((LdcInsnNode) producer).cst;
				if (constant instanceof String) return Type.getType(String.class);
				if (constant instanceof Type t) return Type.getObjectType(t.getSort() == Type.METHOD ? "java/lang/invoke/MethodType" : "java/lang/Class");
				if (constant instanceof Handle) return Type.getObjectType("java/lang/invoke/MethodHandle");
				return null;
			}
			case Opcodes.ALOAD: {
				int slot = ((VarInsnNode) producer).var;
				int at = method.instructions.indexOf(producer);
				for (LocalVariableNode local : method.localVariables) {
					if (local.index == slot && method.instructions.indexOf(local.start) <= at && method.instructions.indexOf(local.end) > at) {
						return Type.getType(local.desc);
					}
				}
				if (!isStatic && slot == 0) return Type.getObjectType(owner);
				if (slot >= argSlots) return null;
				int arg = isStatic ? 0 : 1;
				for (Type argType : Type.getArgumentTypes(method.desc)) {
					if (arg == slot) return argType;
					arg += argType.getSize();
				}
				return null;
			}
			default:
				return null;
		}
	}

	/**
	 * {@link #storedType} as Mixin's verifier types the value, which its generated table takes its types from: the same
	 * but for the copy of a local, whose values the verifier types as they were stored, not as the local variable table
	 * declares it. Only the copy of {@code this} or of a parameter the method never stores to is read, as its type.
	 */
	static Type flowType(MethodNode method, int index, String owner, boolean isStatic, int argSlots, Map<AbstractInsnNode, String> handlers) {
		AbstractInsnNode producer = method.instructions.get(index).getPrevious();
		while (producer instanceof LineNumberNode) producer = producer.getPrevious();
		if (!(producer instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD) return storedType(method, index, owner, isStatic, argSlots, handlers);
		if (load.var >= argSlots) return null;
		for (AbstractInsnNode insn : method.instructions) {
			if (storesTo(insn, load.var)) return null;
		}
		if (!isStatic && load.var == 0) return Type.getObjectType(owner);
		int arg = isStatic ? 0 : 1;
		for (Type argType : Type.getArgumentTypes(method.desc)) {
			if (arg == load.var) return argType;
			arg += argType.getSize();
		}
		return null;
	}

	/**
	 * Whether a {@code @ModifyArgs} handler takes Mixin's {@code Args} alone or followed by all of each target method's
	 * parameters, as Mixin requires ({@code ModifyArgsInjector.verifyTarget}); it throws as it applies the mixin
	 * otherwise (CORPUS-58: Ledger's anvil hook, where NeoForge's lambda captures one more value).
	 */
	private static boolean acceptsArgsSignature(MethodNode handler, List<MethodNode> targets) {
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null || args.size() <= 1) return true;
		List<Type> wanted = args.subList(1, args.size());
		return targets.stream().allMatch(target -> List.of(Type.getArgumentTypes(target.desc)).equals(wanted));
	}

	/**
	 * MixinExtras accepts a {@code @WrapMethod} handler whose parameters, after sugar parameters are removed, are the
	 * target's parameters followed by the {@code Operation}, in each method it wraps; anything else is an
	 * {@code InvalidInjectionException} when the mixin applies, whatever its {@code require}. Handlers that use
	 * {@code @Coerce}, or whose shape is unusual, are left to Mixin.
	 */
	private static boolean acceptsWrapperSignature(MethodNode handler, List<MethodNode> targets) {
		List<Type> args = PreflightAsm.handlerArgs(handler);
		if (args == null || args.isEmpty() || !args.get(args.size() - 1).getDescriptor().equals(MixinNames.OPERATION)) return true;
		List<Type> wanted = args.subList(0, args.size() - 1);
		return targets.stream().allMatch(target -> List.of(Type.getArgumentTypes(target.desc)).equals(wanted));
	}

	/**
	 * The first local a handler's {@code @Local} parameter asks for that the target methods lack, or null: a name
	 * ({@code @Local(name = ...)}) none of their local variable tables declares, or a type none has a local of (a
	 * parameter, with {@code argsOnly}). Only targets that carry local variable names are judged. A type their tables
	 * don't name may still be a local's, as Mixin types a slot the table doesn't cover from the table it generates from the
	 * method's code: where a reference type taken by its type alone (no ordinal) is one, the handler's locals are judged
	 * where the injector applies ({@link #lackedAtPoints}, PRE-36).
	 *
	 * @param require how many of its points the injector must inject at
	 */
	static MissingLocal missingLocal(MethodNode handler, AnnotationNode injector, List<MethodNode> targets, ClassNode owner, int require,
			PreflightClasses classes, Context ctx) {
		Type[] params = Type.getArgumentTypes(handler.desc);
		for (int i = 0; i < params.length; i++) {
			for (AnnotationNode a : Annotations.ofParameter(handler, i)) {
				if (!a.desc.equals(MixinNames.LOCAL)) continue;
				if (Annotations.value(a, "name") instanceof List<?> names && !names.isEmpty()) {
					if (!judgedMissing(targets, local -> names.contains(local.name))) continue;
					return new MissingLocal(String.valueOf(names.get(0)), "does not declare");
				}
				// By type alone: the method must have a local of that type somewhere (or a parameter, with argsOnly).
				Type type = params[i];
				if (Annotations.value(a, "index") != null || type.getDescriptor().startsWith("Lcom/llamalad7/mixinextras/sugar/ref/")) continue;
				if (Boolean.TRUE.equals(Annotations.value(a, "argsOnly"))) {
					if (targets.stream().noneMatch(m -> List.of(Type.getArgumentTypes(m.desc)).contains(type))) {
						return new MissingLocal("of type " + type.getClassName() + " among its parameters", "does not declare");
					}
				} else if (judgedMissing(targets, local -> local.desc.equals(type.getDescriptor()))) {
					String lack = Annotations.value(a, "ordinal") != null || type.getSort() != Type.OBJECT && type.getSort() != Type.ARRAY ? "does not declare"
							: lackedAtPoints(handler, type, injector, targets, owner, require, classes, ctx);
					if (lack != null) return new MissingLocal("of type " + type.getClassName(), lack);
				}
			}
		}
		return null;
	}

	/**
	 * A local {@link #missingLocal} finds the target methods to lack.
	 *
	 * @param local what the handler asks for: its name, or "of type" and its type
	 * @param lack  how the method lacks it, as the report says it after the method's name
	 */
	record MissingLocal(String local, String lack) {
	}

	/**
	 * How the target methods lack a local of the reference type {@code type}, which an {@code @Local} of {@code handler}
	 * takes by its type alone and none of their local variable tables names; null where Mixin finds it, and the
	 * handler's other locals, at as many of the injector's points as the injector requires. MixinExtras takes each local
	 * with Mixin's discriminator at each instruction the injector picks, which needs exactly one local of that type there
	 * ("Found 0 candidate variables but exactly 1 is required"), and drops a point where any of the handler's locals
	 * finds none or several: the injector injects at the others, which {@code require} judges
	 * ({@code LocalSugarApplicator.validate}, {@code SugarInjector.validateApplicators}, read in MixinExtras 0.5.4). So
	 * each instruction the points pick, once where several pick it (as Mixin's {@code Injector.findTargetNodes} has them),
	 * counts where every {@code @Local} of the handler finds its local there ({@link #resolvesAt}), in the method read
	 * with its frames: Ledger's {@code ExplosionMixin} takes the iterator of the fire loop in
	 * {@code Explosion.finalizeExplosion} at its {@code Level.setBlockAndUpdate} call, the loop's own, which javac leaves
	 * out of the table, and the position the loop walks, which the table names (PRE-36), while its
	 * {@code CampfireBlockMixin} takes a block entity where NeoForge 21.1's and Forge 52's {@code CampfireBlock.useItemOn}
	 * hold none any more (LOCAL-6). Where a point can't be judged (no frames, another point than a call or field access, a
	 * shift, a slice that can't be worked out, a local of the handler's that can't be told there), or the points pick no
	 * instruction of the methods, the table decides, as before: the method doesn't declare one.
	 */
	private static String lackedAtPoints(MethodNode handler, Type type, AnnotationNode injector, List<MethodNode> targets, ClassNode owner, int require,
			PreflightClasses classes, Context ctx) {
		List<AnnotationNode> slices = Annotations.list(Annotations.value(injector, "slice"));
		Type[] params = Type.getArgumentTypes(handler.desc);
		int found = 0;
		int held = 0;
		int points = 0;
		boolean told = true;
		boolean several = false;
		for (MethodNode target : targets) {
			MethodNode m = classes.withFrames(owner.name, target);
			Set<Integer> picked = new TreeSet<>();
			for (AnnotationNode at : Annotations.list(Annotations.value(injector, "at"))) {
				List<Integer> atPoint = m == null ? null : pickedAt(at, slices, m, ctx);
				if (atPoint == null) told = false;
				else picked.addAll(atPoint);
			}
			if (picked.isEmpty()) continue;
			GeneratedLocals generated = new GeneratedLocals(owner, m, classes::info);
			for (int index : picked) {
				points++;
				int count = localsOfTypeAt(type, index, generated);
				if (count == 1) held++;
				several |= count > 1;
				// The point counts where each of the handler's locals is found, and is dropped where one isn't.
				boolean dropped = false;
				boolean untold = false;
				for (int p = 0; p < params.length && !dropped; p++) {
					for (AnnotationNode local : Annotations.ofParameter(handler, p)) {
						if (!local.desc.equals(MixinNames.LOCAL)) continue;
						int resolved = resolvesAt(local, params[p], index, generated, classes.keepsLocalsPastScope);
						dropped |= resolved == 0;
						untold |= resolved < 0;
					}
				}
				if (!dropped && !untold) found++;
				told &= dropped || !untold;
			}
		}
		if (found >= Math.max(require, 1)) return null;
		if (!told || points == 0) return "does not declare";
		if (held > 0) return "holds, with the other locals its handler takes, at fewer of its @At points than the injector requires";
		return several ? "has more than one of where its @At points are" : "doesn't hold where its @At points are";
	}

	/**
	 * Whether an {@code @Local} of a handler finds its local at the instruction at {@code point} of {@code m}, read with its
	 * frames: 1 where it does, 0 where it doesn't (MixinExtras drops the point), -1 where that isn't told. By its type
	 * alone, a reference type the method's local variable table doesn't name is found where Mixin's generated table gives
	 * exactly one ({@link #localsOfTypeAt}); one the table names, or an ordinal among those of such a type, as
	 * {@link #tableLocalAt} tells; by a name, where the table has a local of that name
	 * and type in scope; by its slot, where the table has one of the type in scope there, and not told otherwise. Among
	 * the parameters ({@code argsOnly}), where exactly one has the type, or more than the ordinal. Not told: a primitive
	 * (Mixin's generated table types every {@code int}-like slot an {@code int}), a {@code LocalRef}, whose type is in its
	 * signature, an ordinal among those of a type the table doesn't name.
	 */
	private static int resolvesAt(AnnotationNode local, Type param, int point, GeneratedLocals generated, boolean kept) {
		MethodNode m = generated.method;
		if (param.getSort() != Type.OBJECT && param.getSort() != Type.ARRAY || param.getDescriptor().startsWith("Lcom/llamalad7/mixinextras/sugar/ref/")) return -1;
		String desc = param.getDescriptor();
		int ordinal = Annotations.value(local, "ordinal") instanceof Integer o && o >= 0 ? o : -1;
		boolean named = Annotations.value(local, "name") instanceof List<?> names && !names.isEmpty();
		int slot = Annotations.value(local, "index") instanceof Integer index && index >= 0 ? index : -1;
		if (Boolean.TRUE.equals(Annotations.value(local, "argsOnly"))) {
			if (named || slot >= 0 && ordinal < 0) return -1;
			long count = List.of(Type.getArgumentTypes(m.desc)).stream().filter(param::equals).count();
			return (ordinal >= 0 ? count > ordinal : count == 1) ? 1 : 0;
		}
		int base = (m.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		if (ordinal < 0 && (named || slot >= 0)) {
			for (LocalVariableNode lv : m.localVariables) {
				if (lv.index < base || !lv.desc.equals(desc) || m.instructions.indexOf(lv.start) > point || point >= m.instructions.indexOf(lv.end)) continue;
				if (named ? ((List<?>) Annotations.value(local, "name")).contains(lv.name) : lv.index == slot) return 1;
			}
			return named ? 0 : -1;
		}
		if (m.localVariables.stream().noneMatch(lv -> lv.desc.equals(desc))) {
			if (ordinal >= 0) return -1;
			int count = localsOfTypeAt(param, point, generated);
			return count < 0 ? -1 : count == 1 ? 1 : 0;
		}
		return tableLocalAt(param, ordinal, point, kept, generated);
	}

	/**
	 * Whether an {@code @Local} taking a local of the reference type {@code type}, which the method's local variable table
	 * names, by its type alone ({@code ordinal} -1) or by an ordinal among those of the type, finds it at the instruction at
	 * {@code point} of the method, read with its frames: 1, 0, or -1 where that isn't told. The slots that may hold one are
	 * those the table has in scope past {@code this}, those the running Mixin keeps once their scope has ended
	 * ({@link #tableLocalsAt}), the parameters of the type, any slot Mixin's generated table types so ({@link #heldAt}),
	 * and those Mixin surely gave one ({@link #givenAt}). By its type alone the local is found where they are one slot,
	 * which Mixin surely gave it, and no other slot can hold one ({@link #absentAt}: one whose local of the type went out
	 * of scope may still hold it, as Mixin keeps a local a frame dropped for an instruction and brings it back at a load
	 * or store past its slot); not where they are none or several. A slot in scope whose local Mixin may have dropped at a
	 * stack map frame since (FRAME-2) isn't told.
	 */
	static int tableLocalAt(Type type, int ordinal, int point, boolean kept, GeneratedLocals generated) {
		MethodNode m = generated.method;
		String desc = type.getDescriptor();
		int base = (m.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		Set<Integer> given = givenAt(desc, m, point);
		Set<Integer> slots = tableLocalsAt(desc, m, point, generated.owner, kept);
		slots.addAll(given);
		int parameter = base;
		for (Type arg : Type.getArgumentTypes(m.desc)) {
			if (arg.equals(type)) slots.add(parameter);
			parameter += arg.getSize();
		}
		for (int s = base; s < m.maxLocals; s++) {
			if (heldAt(type, s, point, generated)) slots.add(s);
		}
		if (ordinal >= 0) return given.size() > ordinal ? 1 : slots.size() <= ordinal ? 0 : -1;
		if (slots.size() != 1) return 0;
		return given.equals(slots) && absentAt(type, m, point, generated.owner, slot -> slot < base || slots.contains(slot), generated) ? 1 : -1;
	}

	/**
	 * The slots past {@code this} Mixin surely gives a local of type {@code desc}, one the local variable table names, at
	 * the instruction at {@code point} of a method read with its frames: a parameter of the type the method never stores
	 * to, and a slot whose last load or store up to the point, with no stack map frame after it, is covered by an entry of
	 * that type (the load, or the instruction after the store, where Mixin gives the slot the entry; a frame may give it
	 * another local or drop it).
	 */
	static Set<Integer> givenAt(String desc, MethodNode m, int point) {
		Set<Integer> given = new HashSet<>();
		int base = (m.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		int parameter = base;
		for (Type arg : Type.getArgumentTypes(m.desc)) {
			int slot = parameter;
			parameter += arg.getSize();
			if (!arg.getDescriptor().equals(desc)) continue;
			boolean stored = false;
			for (AbstractInsnNode insn : m.instructions) stored |= storesTo(insn, slot);
			if (!stored) given.add(slot);
		}
		Set<Integer> seen = new HashSet<>();
		for (int i = Math.min(point, m.instructions.size() - 1); i >= 0 && !(m.instructions.get(i) instanceof FrameNode); i--) {
			if (!(m.instructions.get(i) instanceof VarInsnNode var) || var.var < base || var.getOpcode() == Opcodes.RET) continue;
			boolean load = var.getOpcode() >= Opcodes.ILOAD && var.getOpcode() <= Opcodes.ALOAD;
			// A store gives its slot a local from the next instruction on, and a long's or double's empties the slot after it.
			if (!load && i == point) continue;
			if (!load && (var.getOpcode() == Opcodes.LSTORE || var.getOpcode() == Opcodes.DSTORE)) seen.add(var.var + 1);
			if (seen.add(var.var) && desc.equals(coveringType(m, load ? i : i + 1, var.var))) given.add(var.var);
		}
		return given;
	}

	/**
	 * The slots past {@code this} holding a local of type {@code desc} at the instruction at {@code point}, as the method's
	 * local variable table has them in scope there, and, with {@code kept}, as the running Mixin keeps them once their
	 * scope has ended ({@link #keptLocalTypes}, PRE-26; {@code m} then read with its frames).
	 */
	static Set<Integer> tableLocalsAt(String desc, MethodNode m, int point, String owner, boolean kept) {
		// Mixin's discriminator, MixinExtras' too, looks from the first slot past this (baseArgIndex).
		int base = (m.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
		Set<Integer> found = new HashSet<>();
		for (LocalVariableNode lv : m.localVariables) {
			if (lv.index < base || !lv.desc.equals(desc) || m.instructions.indexOf(lv.start) > point || point >= m.instructions.indexOf(lv.end)) continue;
			found.add(lv.index);
		}
		if (kept) {
			String[] types = keptLocalTypes(m, owner, point);
			for (int slot = base; slot < types.length; slot++) {
				if (desc.equals(types[slot])) found.add(slot);
			}
		}
		return found;
	}

	/**
	 * A local an {@code @Local} captures, or a {@code @ModifyVariable} modifies, by its type alone (no name, index or
	 * ordinal) when, at an instruction the injector's {@code @At} selects in a target, more than one local of that type is
	 * in scope past {@code this}: Mixin's discriminator, which MixinExtras' {@code @Local} uses too, looks from the first
	 * slot past it and throws at the first such instruction ("Found 2 candidate variables but exactly 1 is required").
	 * Where the running Mixin keeps locals once their scope has ended (PRE-26), those it keeps there
	 * ({@link #keptLocalTypes}) count too. The instructions are Mixin's ({@link LocalRepairs#mixinPoints}): in the
	 * injector's slice, and for a call's assignment ({@code INVOKE_ASSIGN}) the one after the call or its store (PRE-33).
	 * Null when that can't be shown (no local variable table, an injection point other than a call, its assignment, a
	 * field access or object creation, a slice that can't be worked out, ...).
	 */
	private Ambiguity ambiguousLocal(ClassNode mixin, MethodNode handler, AnnotationNode injector, List<MethodNode> targets, String owner,
			Context ctx) {
		List<AnnotationNode> ats = Annotations.list(Annotations.value(injector, "at"));
		if (ats.size() != 1) return null;
		AnnotationNode at = ats.get(0);
		String point = Annotations.value(at, "value") instanceof String v ? v.toUpperCase(Locale.ROOT) : "";
		if (!point.equals("INVOKE") && !point.equals("INVOKE_ASSIGN") && !point.equals("FIELD") && !point.equals("NEW")
				|| !(Annotations.value(at, "target") instanceof String raw)) return null;
		MemberRef ref = MemberRef.parse(ctx.resolve(raw));
		if (ref.fuzzy()) return null;
		// The types taken by their type alone: each such @Local's, then a @ModifyVariable's own (PRE-30).
		List<Type> byType = new ArrayList<>();
		Type[] params = Type.getArgumentTypes(handler.desc);
		for (int p = 0; p < params.length; p++) {
			for (AnnotationNode local : Annotations.ofParameter(handler, p)) {
				if (!local.desc.equals(MixinNames.LOCAL) || Annotations.value(local, "name") != null || Annotations.value(local, "index") != null
						|| Annotations.value(local, "ordinal") != null || Boolean.TRUE.equals(Annotations.value(local, "argsOnly"))
						|| params[p].getDescriptor().startsWith("Lcom/llamalad7/mixinextras/sugar/ref/")) continue;
				byType.add(params[p]);
			}
		}
		// Not where the mixin overwrites the method, whose code it replaces.
		boolean modifiesByType = LocalRepairs.modifiesByType(injector, targets) && !PreflightAsm.overwrites(mixin, targets);
		if (modifiesByType) byType.add(Type.getReturnType(handler.desc));
		for (int t = 0; t < byType.size(); t++) {
			String type = byType.get(t).getDescriptor();
			// Mixin's discriminator throws at the first instruction where it finds more than one.
			boolean ambiguous = false;
			boolean ambiguousInScope = false;
			for (MethodNode target : targets) {
				if (target.localVariables == null || target.localVariables.isEmpty()) return null;
				MethodNode framed = keepsLocalsPastScope ? classes.withFrames(owner, target) : null;
				MethodNode m = framed != null ? framed : target;
				List<Integer> points = LocalRepairs.mixinPoints(injector, m, ctx);
				if (points == null) return null;
				for (int i : points) {
					ambiguousInScope |= tableLocalsAt(type, m, i, owner, false).size() > 1;
					ambiguous |= tableLocalsAt(type, m, i, owner, framed != null).size() > 1;
				}
			}
			if (ambiguous) return new Ambiguity(byType.get(t).getClassName(), !ambiguousInScope, modifiesByType && t == byType.size() - 1);
		}
		return null;
	}

	/**
	 * A local {@link #ambiguousLocal} finds more than one of.
	 *
	 * @param kept     whether only counting the locals the running Mixin keeps once their scope has ended makes it so (PRE-26)
	 * @param modified whether it is the local the {@code @ModifyVariable} modifies, rather than one an {@code @Local} captures
	 */
	private record Ambiguity(String type, boolean kept, boolean modified) {
	}

	/** Whether the targets' local variable tables (where they have one) show no local {@code wanted} accepts. */
	private static boolean judgedMissing(List<MethodNode> targets, Predicate<LocalVariableNode> wanted) {
		boolean judged = false;
		for (MethodNode m : targets) {
			if (m.localVariables == null || m.localVariables.isEmpty()) continue;
			judged = true;
			for (LocalVariableNode local : m.localVariables) {
				if (wanted.test(local)) return false;
			}
		}
		return judged;
	}
}
