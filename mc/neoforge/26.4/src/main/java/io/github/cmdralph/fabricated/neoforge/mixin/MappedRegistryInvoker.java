package io.github.cmdralph.fabricated.neoforge.mixin;

import net.minecraft.core.MappedRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** NeoForge's method that opens a frozen registry again, which it keeps to its own package from 26.4 on. */
@Mixin(MappedRegistry.class)
public interface MappedRegistryInvoker {
	@Invoker("unfreeze")
	void fabricated$unfreeze(boolean clearTags);
}
