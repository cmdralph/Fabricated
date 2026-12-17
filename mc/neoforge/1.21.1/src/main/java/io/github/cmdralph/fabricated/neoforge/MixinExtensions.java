package io.github.cmdralph.fabricated.neoforge;

import java.util.TreeSet;

import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.ITargetClassContext;

import io.github.cmdralph.fabricated.loader.FabricClassTransforms;
import io.github.cmdralph.fabricated.loader.FabricatedState;
import io.github.cmdralph.fabricated.mixinmeta.AbsentClassMetadata;
import net.fabricmc.api.EnvType;

/**
 * Fabricated's Mixin extensions on NeoForge 21.1: one declares default bridges after a class's mixins apply
 * ({@link DefaultBridges}, CORPUS-63), and one, before they apply, tells Mixin and ModLauncher's class writer of the
 * classes a Fabric mod's mixin names that aren't installed, on which both stop the game ({@link AbsentClassMetadata},
 * CORPUS-132). From NeoForge 21.11 on, a class processor of Fabricated's runs after Mixin on
 * every class (the loader's {@code DefaultBridgeProcessor}); NeoForge 21.1's FML 4 runs on ModLauncher, where Mixin is a
 * launch plugin and no transformer from the mods folder runs after it. A Mixin extension runs as Mixin applies mixins to
 * a class, before and after they apply, and nowhere else: the loader's transformer declares the bridges before Mixin for
 * the classes no mixin targets.
 */
final class MixinExtensions {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");

	private MixinExtensions() {
	}

	/**
	 * Registers the extensions with Mixin's transformer, those with work to do: the bridges where a Fabric mod brings any,
	 * the absent classes' metadata where any Fabric mod loads. Called from Fabricated's mixin plugin as Mixin selects the configs
	 * (the plugin's {@code onLoad}), before Mixin activates its extensions for the configs it selected, and so before it
	 * applies a mixin of theirs.
	 */
	static void install() {
		FabricatedState state = FabricatedState.get();
		if (state == null || state.mods().isEmpty()) return;
		boolean bridges = !state.defaultBridges().isEmpty();
		Object transformer = MixinEnvironment.getCurrentEnvironment().getActiveTransformer();
		if (transformer instanceof IMixinTransformer mixin && mixin.getExtensions() instanceof Extensions extensions) {
			if (bridges) extensions.add(new DefaultBridges(state));
			extensions.add(new AbsentClassMetadata(state::isFabricModClass, state.runtime().getEnvironmentType() == EnvType.CLIENT,
					"cpw.mods.modlauncher.TransformerClassWriter"));
			return;
		}
		LOGGER.error("Fabricated could not register its Mixin extension with Mixin's transformer ({}): the game stops where a Fabric mod's mixin uses a"
				+ " class of an optional mod that isn't installed (CORPUS-132)", transformer);
		if (bridges) {
			// The bridges declared before Mixin stay as Mixin applies mixins: only a mixin declaring one of those methods
			// itself, in a config requiring @Overwrite to replace a method, then fails.
			LOGGER.error("Fabricated could not register its Mixin extension with Mixin's transformer ({}): the default method bridges it declares"
					+ " before Mixin stay as mixins apply, so a mixin declaring one of those methods may fail. Classes with bridges: {}", transformer,
					String.join(", ", new TreeSet<>(state.defaultBridges().keySet())));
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
