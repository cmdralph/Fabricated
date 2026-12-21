package io.github.cmdralph.fabricated.forge.rendering.breaking;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import io.github.cmdralph.fabricated.forge.rendering.FabricBlockRendering;
import io.github.cmdralph.fabricated.forge.rendering.FrapiFailures;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The parts of a breaking block that Forge collects when it extracts the frame ({@code LevelExtractor}), where vanilla
 * collected them as it drew. A Fabric model (or a composite holding one) is drawn from a mesh of its quads
 * ({@link BreakingOverlayMixin}), so its parts are not collected: they would draw the same quads again, and a model that
 * throws from them would stop the game here, outside Fabricated's guard (FRAPI rule 8, which guards its {@code emitQuads}).
 * A plain model's are collected as Forge does.
 */
@Mixin(LevelExtractor.class)
abstract class BreakingPartsMixin {
	@WrapOperation(method = "extractBlockDestroyAnimation(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/state/level/LevelRenderState;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;collectParts(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;"
					+ "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/util/RandomSource;Ljava/util/List;)V"))
	private void fabricated$noPartsForFabricModels(BlockStateModel model, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random,
			List<BlockStateModelPart> parts, Operation<Void> original) {
		if (FabricBlockRendering.state(model) == FrapiFailures.NONE) original.call(model, level, pos, state, random, parts);
	}
}
