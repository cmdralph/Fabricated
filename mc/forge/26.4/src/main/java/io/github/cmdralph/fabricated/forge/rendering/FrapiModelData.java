package io.github.cmdralph.fabricated.forge.rendering;

import java.util.List;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What {@link FabricBlockRendering} asks of Forge's per-block model state, on Forge 67: a model gives its parts for the
 * level and the position ({@code IForgeBlockStateModel.collectParts}), where Forge 64 to 66 passed the model data Forge
 * keeps for the block (the 26.3 half of this class). Forge 67 asks the same method for a model's particle material, so
 * Fabric's level-aware one is what the game already asks and nothing here stands in for it.
 */
final class FrapiModelData {
	private FrapiModelData() {
	}

	/**
	 * Whether a block's particle material is Fabric's level-aware one where the game asks the model another way: never
	 * another way here, Forge 67 asks the level-aware method itself, so it always is.
	 */
	static boolean levelAwareParticle(BlockStateModel model) {
		return true;
	}

	/**
	 * A model's parts for {@link FabricBlockRendering#emitDefault}, as Forge's chunk section compiler asks them: with the
	 * level, so a Forge mod's level-aware model keeps its level inside a Fabric model or under another renderer. A model
	 * without parts of its own for a level gives the plain ones, as upstream's default emitter collects them.
	 */
	static void collectParts(BlockStateModel model, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockStateModelPart> parts) {
		model.collectParts(level, pos, state, random, parts);
	}
}
