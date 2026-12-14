package io.github.cmdralph.fabricated.neoforge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.fabricmc.fabric.api.item.v1.EquipmentSlotProvider;
import net.fabricmc.fabric.impl.item.ItemExtensions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Fabric's equipment slot provider (item settings' {@code equipmentSlot}) answers which slot an entity puts an item in,
 * as upstream does. NeoForge 26.3 asked the item for it (26.4 doesn't), and a provider's answer there had no entity; it
 * has one here.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityEquipmentSlotMixin {
	@Inject(method = "getEquipmentSlotForItem", at = @At("HEAD"), cancellable = true)
	private void fabricated$providedEquipmentSlot(ItemStack stack, CallbackInfoReturnable<EquipmentSlot> cir) {
		EquipmentSlotProvider provider = ((ItemExtensions) stack.getItem()).fabric_getEquipmentSlotProvider();
		if (provider != null) cir.setReturnValue(provider.getEquipmentSlotForItem((LivingEntity) (Object) this, stack));
	}
}
