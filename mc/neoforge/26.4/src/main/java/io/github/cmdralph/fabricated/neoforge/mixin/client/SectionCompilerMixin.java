package io.github.cmdralph.fabricated.neoforge.mixin.client;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;

import io.github.cmdralph.fabricated.neoforge.rendering.FabricBlockRendering;
import io.github.cmdralph.fabricated.neoforge.rendering.SectionQuads;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Sends blocks whose model is a Fabric model through Fabric's renderer when a chunk section is meshed (see
 * {@link FabricBlockRendering}). NeoForge moved vanilla's {@code compile} into an overload that also takes its additional
 * section renderers; the old one only delegates, so this applies to the overload holding the code.
 *
 * <p>The section compiler hands {@code tesselateBlock} the output that puts a quad into the buffer of its layer (or,
 * for leaves the player made opaque, into the solid one): the quads Fabric's renderer finishes go through the same
 * output ({@link SectionQuads}), so each ends up where NeoForge's own quads of that block would.
 *
 * <p>This runs for every block of every section: a condition (not a wrapped operation, whose call boxes its
 * arguments) keeps NeoForge's path free of allocations.
 */
@Mixin(SectionCompiler.class)
abstract class SectionCompilerMixin {
	@Shadow
	@Final
	private boolean ambientOcclusion;
	@Shadow
	@Final
	private BlockColors blockColors;

	/** NeoForge draws the block unless its model is a Fabric model, which Fabric's renderer draws instead (unless it throws). */
	// With the name alone Mixin would pick the first compile, the delegate.
	@WrapWithCondition(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/ModelBlockRenderer;tesselateBlock(Lnet/minecraft/client/renderer/block/BlockQuadOutput;FFFLnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;J)V"))
	private boolean fabricated$fabricModels(ModelBlockRenderer renderer, BlockQuadOutput output, float x, float y, float z,
			BlockAndTintGetter level, BlockPos pos, BlockState state, BlockStateModel model, long seed) {
		if (!FabricBlockRendering.draws(model)) return true;
		// A model that threw is drawn by NeoForge instead (FRAPI rule 8).
		return !FabricBlockRendering.tesselate(new SectionQuads(output, x, y, z), ambientOcclusion, blockColors, x, y, z, level, pos, state, model, seed);
	}
}
