package io.github.cmdralph.fabricated.forge.rendering.mixin;

import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.forge.rendering.MultiPartFirstModel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A multipart model's particle material for a level is the first selector's model's, as upstream's hook of the same
 * method gives it. Forge 67 declares that method on the model itself and asks the first model the block state selects:
 * a state that selects none (a modded block whose conditions all fail) throws there, where vanilla's plain material and
 * upstream's answer don't, and a state whose first selector is another's gives another model's material. Upstream's copy
 * of the method is left out, as Mixin refuses it beside Forge's, so this answers instead. Applies with the renderer API
 * only, as Fabric models are what asks the level-aware material of a multipart model.
 */
@Mixin(MultiPartModel.class)
abstract class MultiPartParticleMixin {
	@Unique
	private @Nullable MultiPartFirstModel fabricated$first;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void fabricated$keepFirst(@Coerce Object shared, BlockState state, CallbackInfo ci) {
		if (shared instanceof MultiPartFirstModel first) fabricated$first = first;
	}

	@Inject(method = "particleMaterial(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)"
			+ "Lnet/minecraft/client/resources/model/sprite/Material$Baked;", at = @At("HEAD"), cancellable = true)
	private void fabricated$firstSelectorsMaterial(BlockAndTintGetter level, BlockPos pos, BlockState state, CallbackInfoReturnable<Material.Baked> cir) {
		MultiPartFirstModel first = fabricated$first;
		if (first != null) cir.setReturnValue(first.fabricated$firstModel().particleMaterial(level, pos, state));
	}
}
