package io.github.cmdralph.fabricated.forge.creativetab;

import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import net.fabricmc.loader.api.FabricLoader;

/**
 * The plugin of Fabricated's creative inventory mixin config on Forge 67: its mixins apply only when Fabric's creative
 * tab API is installed. They answer Forge's tab pages from the API's, and name the API's screen interface: without it
 * Mixin can't read them, and the first screen class it would change fails to load.
 *
 * <p>Asked when Mixin selects the configs, after Fabricated resolved the Fabric mods (as {@code FrapiMixinPlugin}).
 */
public final class CreativeTabMixinPlugin implements IMixinConfigPlugin {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");
	private static final String MODULE = "fabric-creative-tab-api-v1";

	private boolean enabled;

	@Override
	public void onLoad(String mixinPackage) {
		try {
			enabled = FabricLoader.getInstance().isModLoaded(MODULE);
		} catch (RuntimeException | LinkageError e) {
			// Fabricated's loader didn't run (it would have set Fabric Loader up): no Fabric mod is loaded, so nor is the API.
			LOGGER.warn("Fabricated could not ask whether Fabric's creative tab API is installed; its creative inventory pages stay out", e);
			enabled = false;
		}
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return enabled;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
