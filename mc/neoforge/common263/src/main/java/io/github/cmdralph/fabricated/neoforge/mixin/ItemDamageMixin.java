package io.github.cmdralph.fabricated.neoforge.mixin;

import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

import io.github.cmdralph.fabricated.neoforge.item.ItemApiBridge;
import net.fabricmc.fabric.api.item.v1.CustomDamageHandler;
import net.fabricmc.fabric.impl.item.ItemExtensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.extensions.IItemExtension;

/**
 * Fabric's custom damage handler, answered from NeoForge's {@code damageItem} hook (26.3 and later, where it reports the
 * broken stack). Only adds a method. As upstream does, the break callback gets a copy of the stack taken before it
 * is shrunk away: an emptied stack no longer names its item, which the callback's statistics need.
 */
@Mixin(Item.class)
abstract class ItemDamageMixin implements IItemExtension, ItemExtensions {
	@Override
	public <T extends LivingEntity> int damageItem(ItemStack stack, int amount, @Nullable T entity, Consumer<ItemStack> onBroken) {
		CustomDamageHandler handler = this.fabric_getCustomDamageHandler();
		if (handler == null) return IItemExtension.super.damageItem(stack, amount, entity, onBroken);
		ItemStack brokenStack = stack.copy();
		return ItemApiBridge.customDamage(handler, stack, amount, entity, () -> onBroken.accept(brokenStack));
	}
}
