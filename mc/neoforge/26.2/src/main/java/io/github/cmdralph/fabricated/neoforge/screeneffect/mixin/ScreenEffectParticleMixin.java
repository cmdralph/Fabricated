package io.github.cmdralph.fabricated.neoforge.screeneffect.mixin;

import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import io.github.cmdralph.fabricated.neoforge.rendering.FabricBlockRendering;
import io.github.cmdralph.fabricated.neoforge.rendering.FrapiFailures;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The screen effect inside a block shows a Fabric model's level-aware particle material, as upstream's hook gives it
 * (PART-5). NeoForge 26.2 finds the block in a lookup of its own, which returns it with its position, and then asks
 * {@code getParticleMaterial(state)}, which gives the model an empty level (26.1.2 and 26.4 pass the level and the
 * position themselves). Upstream's hook reads the position from vanilla's lookup, so it is left out. A Fabric model is
 * asked with the client level and the position NeoForge found; every other model keeps NeoForge's call. Nothing is kept
 * past the call, and no type of Fabric's renderer API is named: without that module no model counts as Fabric's.
 *
 * <p>{@code require = 0}: a NeoForge 26.2 build that passes the level and the position itself, as 26.4 does, no longer makes
 * this call, and its own answer is right then.
 */
@Mixin(ScreenEffectRenderer.class)
abstract class ScreenEffectParticleMixin {
	@WrapOperation(method = "submit", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/block/BlockStateModelSet;getParticleMaterial(Lnet/minecraft/world/level/block/state/BlockState;)"
					+ "Lnet/minecraft/client/resources/model/sprite/Material$Baked;"), require = 0)
	private Material.Baked fabricated$levelAwareMaterial(BlockStateModelSet models, BlockState state, Operation<Material.Baked> original,
			@Local Pair<BlockState, BlockPos> overlay) {
		if (FabricBlockRendering.state(models.get(state)) == FrapiFailures.NONE) return original.call(models, state);
		return models.getParticleMaterial(state, Minecraft.getInstance().level, overlay.getRight());
	}
}
