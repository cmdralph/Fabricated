package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.forge.MainEntrypoints;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * A write to the root registry, or to a vanilla registry Forge doesn't manage, before the Fabric mods' main entrypoints
 * have run (REG-16: a custom stat added from a pre-launch entrypoint). Fabric leaves vanilla's registries open until
 * then. Here they are frozen until Forge opens them for its registration events: from the bootstrap, by vanilla's freeze
 * or by Fabricated's in its place, or, with Fabric API, which holds that one back, by its own as a server starts, before
 * Forge loads mods. So such a registry is opened for the write. Forge's freeze after those events
 * ({@code GameData.freezeData}) freezes the registries in the root registry again, but not the root itself, which
 * {@code NewRegistryEvent.fill} and then {@code FabricatedMod} each freeze again after opening it. A registry Forge does
 * manage takes its writes through Forge's wrapper instead (NamespacedWrapperEarlyWriteMixin), and those are the only
 * ones with intrusive holders. A frozen registry being written is a write that fails otherwise, so the checks only run
 * for one.
 */
@Mixin(MappedRegistry.class)
abstract class MappedRegistryEarlyWriteMixin {
	@Shadow
	private boolean frozen;

	@Inject(method = "validateWrite(Lnet/minecraft/resources/ResourceKey;)V", at = @At("HEAD"))
	private void fabricated$openForEarlyWrite(CallbackInfo ci) {
		if (!frozen || !MainEntrypoints.pending()) return;
		MappedRegistry<?> self = (MappedRegistry<?>) (Object) this;
		boolean vanilla = self == BuiltInRegistries.REGISTRY;
		for (Object registry : BuiltInRegistries.REGISTRY) {
			vanilla |= registry == self;
		}
		// Not the flag alone: from 1.21.11 a freeze binds the registry's tags, which unfreeze() lets go of again.
		if (vanilla) self.unfreeze();
	}
}
