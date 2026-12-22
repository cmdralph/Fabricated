package io.github.cmdralph.fabricated.forge.condition.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

import io.github.cmdralph.fabricated.forge.condition.FabricRecipeConditions;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.common.crafting.conditions.ICondition;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;

/**
 * Forge's registry of condition codecs also decodes the id of a Fabric API resource condition, for every
 * {@code forge:condition} (see {@link FabricRecipeConditions}); its other registries decode as they did.
 */
@Mixin(value = ForgeRegistry.class, remap = false)
abstract class ForgeConditionCodecsMixin<V> {
	@Shadow
	public abstract ResourceKey<Registry<V>> getRegistryKey();

	@SuppressWarnings("unchecked") // the condition codec registry's values are the conditions' codecs
	@ModifyReturnValue(method = "getCodec", at = @At("RETURN"))
	private Codec<V> fabricated$fabricConditions(Codec<V> codec) {
		if (!ForgeRegistries.Keys.CONDITION_SERIALIZERS.equals(getRegistryKey())) return codec;
		return (Codec<V>) (Codec<?>) FabricRecipeConditions.withFabric((Codec<MapCodec<? extends ICondition>>) (Codec<?>) codec);
	}
}
