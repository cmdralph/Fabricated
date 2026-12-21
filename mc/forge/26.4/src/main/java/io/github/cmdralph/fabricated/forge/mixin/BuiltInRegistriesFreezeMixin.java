package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricated.forge.BuiltInRegistriesFreeze;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.BuiltinRegistryBuilder;

/**
 * Vanilla's bootstrap freezes the built-in registries without running {@code freeze} while Fabric mods' main entrypoints
 * are still to run: it runs after them, as on Fabric ({@link BuiltInRegistriesFreeze}, CORPUS-32). Minecraft 26.4 keeps
 * the freeze in the builder of the registries, not in {@code BuiltInRegistries}; the client's own registries come from a
 * second builder of the same class, which is left as vanilla has it, except for the second call of its {@code freeze}
 * that Fabric API's registry sync makes (below).
 *
 * <p>The hook is on {@code freeze} itself, not on the bootstrap's call of it: Fabric API's registry sync makes the
 * bootstrap's first call create the contents only, and calls {@code freeze} from its own hook on the server's start,
 * which on Forge is before Forge loads the mods. It runs ahead of the hooks Fabric mods have on {@code freeze} (the
 * priority), so none sees a freeze that only waits.
 *
 * <p>The client's builder: Fabric API's {@code BuiltInClientRegistriesMixin} makes the first {@code bootStrap} (in
 * {@code ClientBootstrap}, before the game's constructor) create the contents only, and its {@code MinecraftMixin} makes
 * the second, at the end of the constructor, run {@code freeze}, which binds the tags of each registry (a frozen registry
 * refuses that: {@code MappedRegistry.bindAllTagsToEmpty}) and freezes it. Forge loads its mods in that constructor
 * ({@code ClientModLoader.begin}, the states up to {@code UNFREEZE_DATA} and {@code LOAD_REGISTRIES}, which open the
 * client's registries and post their registration events), and freezes them in {@code FREEZE_DATA}, a state of the
 * {@code COMPLETE} phase that {@code finishMods} runs when the first resource reload has prepared: after the
 * constructor returned, as each state of that phase before it ends in a task for the game's main thread, which
 * {@code Minecraft.runTick} alone runs. So Fabric API's freeze runs first, and Forge's, over registries that are frozen
 * (a no-op for each), follows; nothing registers in them between the two. The lock Forge puts on a registry after its
 * own {@code RegisterEvent} ({@code ForgeRegistry.freeze}) is the wrapper's {@code locked} flag, not the {@code frozen}
 * that {@link MappedRegistryFrozenAccessor} reads, so it doesn't stop Fabric API's freeze. Were Forge's freeze ever to
 * come first, the second call would throw "Registry is already frozen" and stop the client, so a builder whose
 * registries Forge has frozen is left alone. That order is not reachable today, so this branch is a guard only.
 */
@Mixin(value = BuiltinRegistryBuilder.class, priority = 500)
abstract class BuiltInRegistriesFreezeMixin {
	@Shadow
	@Final
	private WritableRegistry<WritableRegistry<?>> registry;

	@Inject(method = "freeze", at = @At("HEAD"), cancellable = true)
	private void fabricated$freezeAfterMainEntrypoints(CallbackInfo ci) {
		if ((Object) registry == BuiltInRegistries.REGISTRY) {
			if (BuiltInRegistriesFreeze.deferBootstrapFreeze()) ci.cancel();
		} else if (fabricated$frozenByForge()) {
			ci.cancel();
		}
	}

	@Unique
	private boolean fabricated$frozenByForge() {
		for (Registry<?> element : registry) {
			if (((MappedRegistryFrozenAccessor) element).fabricated$isFrozen()) return true;
		}
		return false;
	}
}
