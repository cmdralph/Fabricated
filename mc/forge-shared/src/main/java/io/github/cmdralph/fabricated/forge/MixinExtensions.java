package io.github.cmdralph.fabricated.forge;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.ITargetClassContext;
import org.spongepowered.asm.util.Locals;
import org.spongepowered.asm.util.throwables.LVTGeneratorError;

import io.github.cmdralph.fabricated.core.mixin.ConstructorHandoffs;
import io.github.cmdralph.fabricated.core.mixin.DataPackRegistryMap;
import io.github.cmdralph.fabricated.core.mixin.InterfaceInjects;
import io.github.cmdralph.fabricated.core.mixin.RestoredMethods;
import io.github.cmdralph.fabricated.loader.FabricClassTransforms;
import io.github.cmdralph.fabricated.loader.FabricatedState;
import io.github.cmdralph.fabricated.mixinmeta.AbsentClassMetadata;
import net.fabricmc.api.EnvType;

/**
 * Fabricated's Mixin extensions on Forge 43, 47, 52 and 61 to 66: one declares default bridges after a class's mixins
 * apply (CORPUS-63, as on NeoForge 21.1), one records again, expanded, the frames of the methods whose locals Mixin
 * would count wrong in a class a Fabric mod's mixin targets, before they apply ({@link RecordedFrameRepair}, CORPUS-79,
 * where Mixin needs it: Forge 52 and 61 to 66), and one, after they apply, calls the interface mixins' injector
 * handlers Mixin merged as methods ({@link InterfaceInjects}, INTERFACE-1, where translation made them so: Forge 43 and
 * 47) and hands a constructor's arguments to the one it calls, for the handlers pre-flight moved there
 * ({@link ConstructorHandoffs}, IRIS-1), and one opens the vanilla methods Fabricated's own mixins restore, which Fabric
 * mods call where an access widener opens vanilla's ({@link RestoredMethods}, CORPUS-117: Forge 43). One more, before
 * they apply, tells Mixin and ModLauncher's class writer of the classes a Fabric mod's mixin names that aren't installed,
 * on which both would stop the game ({@link AbsentClassMetadata}, CORPUS-132). Forge runs on
 * ModLauncher, where Mixin is a launch plugin and no transformer
 * from the mods folder runs after it; a Mixin extension runs as Mixin applies mixins to a class, before and after they
 * apply, and nowhere else: the loader's transformer declares the bridges before Mixin for the classes no mixin targets.
 * Shared by Forge 43, 47, 52 and 61 to 66.
 */
final class MixinExtensions {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");

	private MixinExtensions() {
	}

	/**
	 * Registers the extensions with Mixin's transformer, those with work to do: the bridges where a Fabric mod brings
	 * any, the frame repair where any Fabric mod loads and Mixin records frames unexpanded
	 * ({@link RecordedFrameRepair#needed}: Forge 52 and 61 to 66), the handlers' calls where any Fabric mod loads
	 * (translation makes interface mixins' handlers where Mixin applies no injector in an interface mixin, Forge 43 and
	 * 47, and pre-flight constructors' hand-offs where Forge moved a constructor's code), the restored methods'
	 * access where any Fabric mod loads, the mods that call them, and the absent classes' metadata where any Fabric mod
	 * loads. Called from Fabricated's
	 * mixin plugin as Mixin selects the configs (the plugin's {@code onLoad}), before Mixin activates its extensions
	 * for the configs it selected, and so before it applies a mixin of theirs.
	 */
	static void install() {
		FabricatedState state = FabricatedState.get();
		if (state == null) return;
		boolean bridges = !state.defaultBridges().isEmpty();
		boolean frames = !state.mods().isEmpty() && RecordedFrameRepair.needed();
		boolean handlers = !state.mods().isEmpty();
		if (!bridges && !frames && !handlers) return;
		Object transformer = MixinEnvironment.getCurrentEnvironment().getActiveTransformer();
		if (transformer instanceof IMixinTransformer mixin && mixin.getExtensions() instanceof Extensions extensions) {
			List<IExtension> added = new ArrayList<>(6);
			if (bridges) added.add(new DefaultBridges(state));
			if (frames) added.add(new RecordedFrameRepair(state));
			if (handlers) {
				added.add(new AbsentClassMetadata(state::isFabricModClass, state.runtime().getEnvironmentType() == EnvType.CLIENT,
						"cpw.mods.modlauncher.TransformerClassWriter"));
				added.add(new HandlerCalls());
				added.add(new RestoredMethodAccess());
				added.add(new DataPackRegistriesKept());
			}
			added.forEach(extensions::add);
			return;
		}
		if (bridges) {
			// The bridges declared before Mixin stay as Mixin applies mixins: only a mixin declaring one of those methods
			// itself, in a config requiring @Overwrite to replace a method, then fails.
			LOGGER.error("Fabricated could not register its Mixin extension with Mixin's transformer ({}): the default method bridges it declares"
					+ " before Mixin stay as mixins apply, so a mixin declaring one of those methods may fail. Classes with bridges: {}", transformer,
					String.join(", ", new TreeSet<>(state.defaultBridges().keySet())));
		}
		if (handlers) {
			LOGGER.error("Fabricated could not register its Mixin extension with Mixin's transformer ({}): the injector handlers of Fabric mods'"
					+ " interface mixins, which Forge 47's Mixin doesn't apply, are never called (INTERFACE-1), nor are those of their hooks into"
					+ " a constructor that Forge moved into another (IRIS-1), and the vanilla methods Fabricated restores stay private, so a Fabric"
					+ " mod's own call of one fails (CORPUS-117), and the game stops where a mixin of theirs uses a class of an optional mod that"
					+ " isn't installed (CORPUS-132)", transformer);
		}
		if (frames) {
			LOGGER.error("Fabricated could not register its Mixin extension with Mixin's transformer ({}): the frames Forge's Mixin records stay"
					+ " as they are, so a Fabric mod's injector taking a local where Forge's Mixin miscounts them may find the wrong ones (CORPUS-79)", transformer);
		}
	}

	/**
	 * Once a class's mixins have applied, calls the injector handlers of interface mixins that Mixin merged into it as
	 * methods, where their injectors would have Mixin call them, with the locals Mixin works out where they capture
	 * them ({@link InterfaceInjects#apply}), and has each constructor whose arguments a merged field holds store them
	 * for the handlers pre-flight moved into the constructor it calls ({@link ConstructorHandoffs#apply}). Translation
	 * makes such handlers only where Mixin applies no injector in an interface mixin (Forge 43 and 47), and pre-flight
	 * such fields only where Forge moved a constructor's code into another (Forge 47's {@code ShaderInstance});
	 * elsewhere a class has neither, and this only looks.
	 */
	private static final class HandlerCalls implements IExtension {
		@Override
		public boolean checkActive(MixinEnvironment environment) {
			return true;
		}

		@Override
		public void preApply(ITargetClassContext context) {
		}

		@Override
		public void postApply(ITargetClassContext context) {
			ClassNode node = context.getClassNode();
			int applied = InterfaceInjects.apply(node, (method, insn) -> locals(node, method, insn), LOGGER::warn);
			if (applied > 0) LOGGER.debug("Fabricated applied {} injector handler(s) of interface mixins in {}, which Forge's Mixin doesn't apply (INTERFACE-1)",
					applied, node.name);
			int handedOff = ConstructorHandoffs.apply(node);
			if (handedOff > 0) LOGGER.debug("Fabricated had {} constructor(s) of {} hand their arguments to the one they call, for Fabric mods' hooks"
					+ " into them that Forge moved there (IRIS-1)", handedOff, node.name);
		}

		@Override
		public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
		}

		/** The locals Mixin works out at an instruction, as its injectors capture them: each slot's descriptor, or null. */
		private static String[] locals(ClassNode owner, MethodNode method, AbstractInsnNode insn) {
			LocalVariableNode[] locals;
			try {
				locals = Locals.getLocalsAt(owner, method, insn);
			} catch (RuntimeException | LVTGeneratorError e) {
				LOGGER.debug("Mixin can't work out the locals of {}{} in {}", method.name, method.desc, owner.name, e);
				return null;
			}
			if (locals == null) return null;
			String[] descriptors = new String[locals.length];
			for (int i = 0; i < locals.length; i++) descriptors[i] = locals[i] == null ? null : locals[i].desc;
			return descriptors;
		}
	}

	/**
	 * Once a class's mixins have applied, opens the vanilla methods Fabricated's mixins restored in it
	 * ({@link RestoredMethods#open}), which Mixin merged with the private access a mixin's static method must have. A class
	 * with none, every class but those few, it only looks over.
	 */
	private static final class RestoredMethodAccess implements IExtension {
		@Override
		public boolean checkActive(MixinEnvironment environment) {
			return true;
		}

		@Override
		public void preApply(ITargetClassContext context) {
		}

		@Override
		public void postApply(ITargetClassContext context) {
			ClassNode node = context.getClassNode();
			List<String> opened = RestoredMethods.open(node);
			if (!opened.isEmpty()) LOGGER.debug("Fabricated opened the vanilla methods it restores in {}, which Fabric mods call: {} (CORPUS-117)",
					node.name, String.join(", ", opened));
		}

		@Override
		public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
		}
	}

	/**
	 * Once Forge 43's {@code RegistryAccess} has its mixins applied, has the map of the data pack registries its
	 * initializer assigns go through the in-game mod's helper, which keeps Forge's own where a Fabric mod's mixin replaced
	 * it with a copy ({@link DataPackRegistryMap}, CORPUS-128). Every other class, and the class on Forge 47 and later, it
	 * only looks over.
	 */
	private static final class DataPackRegistriesKept implements IExtension {
		@Override
		public boolean checkActive(MixinEnvironment environment) {
			return true;
		}

		@Override
		public void preApply(ITargetClassContext context) {
		}

		@Override
		public void postApply(ITargetClassContext context) {
			ClassNode node = context.getClassNode();
			if (DataPackRegistryMap.transform(node)) LOGGER.debug("Fabricated keeps Forge's map of the data pack registries in {} (CORPUS-128)", node.name);
		}

		@Override
		public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
		}
	}

	/**
	 * Takes a class's default bridges out as Mixin starts applying its mixins, and declares them once they have applied,
	 * where no mixin declared the method ({@link FabricClassTransforms#removeDefaultBridges},
	 * {@link FabricClassTransforms#declareDefaultBridges}). Mixin runs both in its transformer's lock.
	 */
	private static final class DefaultBridges implements IExtension {
		private final FabricatedState state;

		DefaultBridges(FabricatedState state) {
			this.state = state;
		}

		@Override
		public boolean checkActive(MixinEnvironment environment) {
			return true;
		}

		@Override
		public void preApply(ITargetClassContext context) {
			ClassNode node = context.getClassNode();
			if (FabricClassTransforms.declaresDefaultBridges(state, node.name)) FabricClassTransforms.removeDefaultBridges(state, node);
		}

		@Override
		public void postApply(ITargetClassContext context) {
			ClassNode node = context.getClassNode();
			if (!FabricClassTransforms.declaresDefaultBridges(state, node.name)) return;
			FabricClassTransforms.declareDefaultBridges(state, node, (activity, detail) -> LOGGER.debug("{} in {}: {}", activity, node.name, detail));
		}

		@Override
		public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
		}
	}
}
