package io.github.cmdralph.fabricated.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import io.github.cmdralph.fabricated.forge.EarlyRegistryObjects;
import net.minecraft.core.Holder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.IForgeRegistry;

/**
 * An item stack of an item not registered yet ({@link EarlyRegistryObjects}, CORPUS-118): Forge 43's and 47's patch of
 * vanilla's constructor looks the item's delegate up and threw, so a Fabric mod making a stack of an item it registers
 * later failed: Wilder Wild's wandering trader offers, which Fabric API's trade helper makes at once, name block items
 * it registers further on. Such a stack holds the item's own holder, whose value is the item, as vanilla's stack holds
 * the item itself; one of a registered item keeps Forge's delegate. Forge 52 and 61 to 66 keep the item itself.
 */
@Mixin(ItemStack.class)
abstract class ItemStackEarlyItemMixin {
	@WrapOperation(method = "<init>(Lnet/minecraft/world/level/ItemLike;ILnet/minecraft/nbt/CompoundTag;)V", remap = false, at = @At(value = "INVOKE",
			target = "Lnet/minecraftforge/registries/IForgeRegistry;getDelegateOrThrow(Ljava/lang/Object;)Lnet/minecraft/core/Holder$Reference;", remap = false))
	@SuppressWarnings("deprecation") // Forge deprecates the item's holder for its delegate, which this item hasn't got yet
	private Holder.Reference<?> fabricated$holderIfUnregistered(IForgeRegistry<?> items, Object item, Operation<Holder.Reference<?>> getDelegate) {
		Holder.Reference<?> delegate = EarlyRegistryObjects.delegate(items, item);
		return delegate != null ? delegate : ((Item) item).builtInRegistryHolder();
	}
}
