package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.serialization.Lifecycle;

import io.github.cmdralph.fabricated.forge.MainEntrypoints;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.registries.ForgeRegistry;

/**
 * A write to a vanilla registry Forge manages before Fabric mods' main entrypoints run (REG-15), as the mixin of this
 * name in {@code mc/forge-shared} does on Forge 52 and later. Forge locks those registries once it has taken its snapshot
 * of vanilla's entries ({@code GameData.vanillaSnapshot}) and opens them only for its registration events, where
 * Fabricated runs the main entrypoints. On Fabric a registry takes entries until the freeze Fabric API moves after the
 * entrypoints, and a Fabric mod's class loaded earlier registers from its static initializer. Until the main entrypoints
 * have run, a write to a locked registry opens it for that one write and leaves it as it was. Forge's own snapshot after
 * its registration events ({@code GameData.freezeData}) takes the entry with the rest.
 *
 * <p>A block or an item takes an intrusive holder in its constructor, which the wrapper refuses once the registries are
 * frozen, by a flag of its own beside the lock: the holder is let through the same way. Fabric API's registry sync holds
 * the bootstrap's freeze back until the server or the client starts; without it, or with Forgified Fabric API's in its
 * place, the registries are frozen from the bootstrap until Forge's registration.
 *
 * <p>Forge's jar is in SRG's names at run time: the target is the SRG name of {@code registerMapping}, as in
 * {@link NamespacedWrapperEntryAddedMixin}, and nothing in this mixin is remapped.
 */
@Mixin(targets = "net.minecraftforge.registries.NamespacedWrapper", remap = false)
abstract class NamespacedWrapperEarlyWriteMixin<T> {
	@Shadow
	boolean locked;

	@Shadow
	private boolean frozen;

	@Shadow
	@Final
	private ForgeRegistry<T> delegate;

	@WrapMethod(method = "m_203704_(ILnet/minecraft/resources/ResourceKey;Ljava/lang/Object;Lcom/mojang/serialization/Lifecycle;)Lnet/minecraft/core/Holder$Reference;")
	private Holder.Reference<T> fabricated$openForEarlyWrite(int id, ResourceKey<T> key, T value, Lifecycle lifecycle,
			Operation<Holder.Reference<T>> registerMapping) {
		if (!locked || !MainEntrypoints.pending()) return registerMapping.call(id, key, value, lifecycle);
		boolean frozen = delegate.isLocked();
		// Clears the wrapper's lock with the registry's own (ForgeRegistry.unfreeze), which its add checks.
		delegate.unfreeze();
		try {
			return registerMapping.call(id, key, value, lifecycle);
		} finally {
			if (frozen) delegate.freeze();
			locked = true;
		}
	}

	@WrapMethod(method = "m_203693_(Ljava/lang/Object;)Lnet/minecraft/core/Holder$Reference;")
	private Holder.Reference<T> fabricated$openForEarlyHolder(T value, Operation<Holder.Reference<T>> createIntrusiveHolder) {
		if (!frozen || !MainEntrypoints.pending()) return createIntrusiveHolder.call(value);
		frozen = false;
		try {
			return createIntrusiveHolder.call(value);
		} finally {
			frozen = true;
		}
	}
}
