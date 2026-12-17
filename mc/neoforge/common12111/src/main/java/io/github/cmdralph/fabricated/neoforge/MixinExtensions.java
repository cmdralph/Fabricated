package io.github.cmdralph.fabricated.neoforge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;

import io.github.cmdralph.fabricated.loader.FabricatedState;
import io.github.cmdralph.fabricated.mixinmeta.AbsentClassMetadata;
import net.fabricmc.api.EnvType;

/**
 * Fabricated's Mixin extension from NeoForge 21.11 on, for the classes a Fabric mod's mixin names that aren't installed
 * ({@link AbsentClassMetadata}, CORPUS-132): Fabric's Mixin 0.16, which 21.11 runs, stops the game on them, and so does
 * every version's class writer. The default bridges are a class processor's there (the loader's
 * {@code DefaultBridgeProcessor}).
 */
final class MixinExtensions {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");

	private MixinExtensions() {
	}

	/**
	 * Registers the extension with Mixin's transformer where any Fabric mod loads. Called from Fabricated's mixin plugin as
	 * Mixin selects the configs (the plugin's {@code onLoad}), before Mixin activates its extensions for the configs it
	 * selected, and so before it applies a mixin of theirs.
	 */
	static void install() {
		FabricatedState state = FabricatedState.get();
		if (state == null || state.mods().isEmpty()) return;
		Object transformer = MixinEnvironment.getCurrentEnvironment().getActiveTransformer();
		if (transformer instanceof IMixinTransformer mixin && mixin.getExtensions() instanceof Extensions extensions) {
			extensions.add(new AbsentClassMetadata(state::isFabricModClass, state.runtime().getEnvironmentType() == EnvType.CLIENT,
					"net.neoforged.fml.classloading.transformation.TransformerClassWriter"));
		} else {
			LOGGER.error("Fabricated could not register its Mixin extension with Mixin's transformer ({}): the game stops where a Fabric mod's mixin"
					+ " uses a class of an optional mod that isn't installed (CORPUS-132)", transformer);
		}
	}
}
