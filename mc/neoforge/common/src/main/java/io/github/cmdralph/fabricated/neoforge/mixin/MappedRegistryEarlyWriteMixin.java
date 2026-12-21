package io.github.cmdralph.fabricated.neoforge.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.neoforge.registry.RegistrySyncBridge;
import net.minecraft.core.MappedRegistry;

/**
 * A frozen built-in registry vanilla's own code writes to before NeoForge's registration has ended (a new registry in
 * the root, an entry in a vanilla registry) is opened for it, as the root is for {@code FabricRegistryBuilder}'s
 * registries ({@link RegistrySyncBridge#openForEarlyWrite}). A write is a registration, and the creation of an
 * intrusive holder, which every {@code Block} and {@code Item} takes in its constructor and which vanilla checks with
 * {@code validateWrite()} (REG-15: Wover's terrain marker block, built from {@code RegistryDataLoader}'s class
 * initializer).
 */
@Mixin(MappedRegistry.class)
abstract class MappedRegistryEarlyWriteMixin {
	@Shadow
	private boolean frozen;
	/** Null for a registry without intrusive holders; NeoForge keeps it past a freeze, as it freezes registries more than once. */
	@Shadow
	private Map<?, ?> unregisteredIntrusiveHolders;

	@Inject(method = "validateWrite(Lnet/minecraft/resources/ResourceKey;)V", at = @At("HEAD"))
	private void fabricated$openForEarlyWrite(CallbackInfo ci) {
		if (frozen) RegistrySyncBridge.openForEarlyWrite((MappedRegistry<?>) (Object) this);
	}

	/** Only a registry that has intrusive holders is opened: another one refuses the call whether it is frozen or not. */
	@Inject(method = "createIntrusiveHolder", at = @At("HEAD"))
	private void fabricated$openForEarlyHolder(Object value, CallbackInfoReturnable<?> cir) {
		if (frozen && unregisteredIntrusiveHolders != null) RegistrySyncBridge.openForEarlyWrite((MappedRegistry<?>) (Object) this);
	}
}
