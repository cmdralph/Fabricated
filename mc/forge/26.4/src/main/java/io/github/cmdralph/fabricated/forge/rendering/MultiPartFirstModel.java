package io.github.cmdralph.fabricated.forge.rendering;

import net.minecraft.client.renderer.block.dispatch.BlockStateModel;

/**
 * A vanilla multipart model's shared state (package-private in vanilla) says which model its first selector gives, which
 * Fabric's particle material for a multipart model comes from ({@code MultiPartParticleMixin}).
 */
public interface MultiPartFirstModel {
	/** The model of the first selector, whichever of them a block state selects. */
	BlockStateModel fabricated$firstModel();
}
