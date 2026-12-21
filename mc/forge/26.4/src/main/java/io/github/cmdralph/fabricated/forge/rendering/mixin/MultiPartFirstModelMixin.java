package io.github.cmdralph.fabricated.forge.rendering.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import io.github.cmdralph.fabricated.forge.rendering.MultiPartFirstModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;

/**
 * A multipart model's shared state (package-private in vanilla) answers {@link MultiPartParticleMixin} with the model of
 * its first selector, which its constructor already made sure exists.
 */
@Mixin(targets = "net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel$SharedBakedState")
abstract class MultiPartFirstModelMixin implements MultiPartFirstModel {
	@Shadow
	@Final
	private List<MultiPartModel.Selector<BlockStateModel>> selectors;

	@Override
	public BlockStateModel fabricated$firstModel() {
		return selectors.getFirst().model();
	}
}
