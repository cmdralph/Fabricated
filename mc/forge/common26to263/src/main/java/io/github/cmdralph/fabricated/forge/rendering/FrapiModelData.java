package io.github.cmdralph.fabricated.forge.rendering;

import java.util.List;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.extensions.IForgeBlockStateModel;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelDataManager;

/**
 * What {@link FabricBlockRendering} asks of Forge's model data, on Forge 64 to 66, where a model gives its parts and its
 * particle material for the data Forge keeps for a block ({@code ModelData}). Forge 67 gives a model the level and the
 * position instead, with no model data to ask for (the 26.4 half of this class).
 */
final class FrapiModelData {
	/**
	 * Whether a model class gives a particle material of its own for Forge's model data ({@code particleMaterial(ModelData)}),
	 * as a Forge mod's model, or a vanilla model Forge patched (its weighted model on Forge 65), may: Forge asks that
	 * where vanilla asks the model's material.
	 */
	private static final ClassValue<Boolean> FORGE_PARTICLE = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			try {
				return type.getMethod("particleMaterial", ModelData.class).getDeclaringClass() != IForgeBlockStateModel.class;
			} catch (NoSuchMethodException e) {
				return false;
			} catch (LinkageError e) {
				return true; // a type its methods name is missing (MODEL_CLASSES warns of it): Forge's call, as before
			}
		}
	};
	/** Whether a model class reads Forge's model data: it gives its own {@code getModelData}, or its own parts for model data. */
	private static final ClassValue<Boolean> FORGE_MODEL_DATA = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			try {
				return type.getMethod("getModelData", BlockAndTintGetter.class, BlockPos.class, BlockState.class, ModelData.class)
						.getDeclaringClass() != IForgeBlockStateModel.class
						|| type.getMethod("collectParts", RandomSource.class, List.class, ModelData.class).getDeclaringClass() != IForgeBlockStateModel.class;
			} catch (NoSuchMethodException | LinkageError e) {
				return false; // a type its methods name is missing (MODEL_CLASSES warns of it): upstream's default
			}
		}
	};

	private FrapiModelData() {
	}

	/**
	 * Whether a block's particle material is Fabric's level-aware one ({@code FabricBlockStateModel.particleMaterial}
	 * with the level) where Forge asks the model with its model data instead (PART-4): unless the model's class gives its
	 * own material for model data, and the model neither is a Fabric model nor holds one. A model doing neither gives the
	 * same material both ways.
	 */
	static boolean levelAwareParticle(BlockStateModel model) {
		return !FORGE_PARTICLE.get(model.getClass()) || FabricBlockRendering.state(model) != FrapiFailures.NONE;
	}

	/**
	 * A model's parts for {@link FabricBlockRendering#emitDefault}: a model reading Forge's model data gives the parts for
	 * its model data, which it is asked with the level and the data Forge keeps for the block, as Forge's chunk section
	 * compiler asks it; any other gives its own, as upstream's default emitter collects them.
	 */
	static void collectParts(BlockStateModel model, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockStateModelPart> parts) {
		if (FORGE_MODEL_DATA.get(model.getClass())) {
			ModelDataManager manager = level.getModelDataManager();
			model.collectParts(random, parts, model.getModelData(level, pos, state, manager == null ? ModelData.EMPTY : manager.getAtOrEmpty(pos)));
		} else {
			model.collectParts(random, parts);
		}
	}
}
