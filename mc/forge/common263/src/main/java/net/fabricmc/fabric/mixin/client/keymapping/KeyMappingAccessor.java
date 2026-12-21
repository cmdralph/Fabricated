package net.fabricmc.fabric.mixin.client.keymapping;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.client.KeyMapping;

/**
 * The key mapping's pressed state, which upstream reads through its class tweaker: Forge's build has none, and the
 * field is not visible to the toggle mapping's mixin.
 */
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {
	@Accessor("isDown")
	boolean fabricated$isDown();
}
