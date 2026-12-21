package io.github.cmdralph.fabricated.forge.rendering.breaking;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;

import io.github.cmdralph.fabricated.forge.rendering.BreakingOverlay;
import io.github.cmdralph.fabricated.forge.rendering.FabricBlockRendering;
import io.github.cmdralph.fabricated.forge.rendering.FrapiFailures;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.state.level.BlockBreakingRenderState;
import net.minecraft.util.RandomSource;

/**
 * The block breaking overlay on 26.4. Forge collects a breaking block's parts when it extracts the frame
 * ({@code LevelExtractor}, with the level for the model), and the renderer API's hook on this call adds a mesh of the
 * model's quads to them, which draws the block's overlay twice. A plain model keeps its parts (the call is vanilla's,
 * which gives a model that reads the level its own parts, as Forge's overlay does without the renderer API) and gets no
 * mesh. A Fabric model (or a composite holding one) is drawn from the mesh alone, as the hook does it, through
 * Fabricated's guard ({@link BreakingOverlay}, FRAPI rule 8); {@link BreakingPartsMixin} keeps its parts from being
 * collected. This wraps the hook's call (MixinExtras chains a wrapper around a redirected call), so the hook itself is
 * untouched. Without the renderer API the call is vanilla's, which the mixin config's plugin leaves alone. An allocation
 * per breaking block per frame (MixinExtras's operation), never per block of the world (rule 7).
 */
@Mixin(LevelRenderer.class)
abstract class BreakingOverlayMixin {
	@WrapOperation(method = "submitBlockDestroyAnimation(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;"
			+ "Lnet/minecraft/client/renderer/state/level/LevelRenderState;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitBreakingBlockModel(Lcom/mojang/blaze3d/vertex/PoseStack;Ljava/util/List;IZ)V"))
	private void fabricated$guard(SubmitNodeCollector collector, PoseStack poseStack, List<BlockStateModelPart> parts, int progress, boolean translucent, Operation<Void> original,
			@Local(name = "random") RandomSource random, @Local(name = "state") BlockBreakingRenderState state, @Local(name = "model") BlockStateModel model) {
		if (FabricBlockRendering.state(model) == FrapiFailures.NONE) {
			collector.submitBreakingBlockModel(poseStack, parts, progress, translucent);
		} else {
			BreakingOverlay.submit(collector, poseStack, progress, translucent, random, state, model);
		}
	}
}
