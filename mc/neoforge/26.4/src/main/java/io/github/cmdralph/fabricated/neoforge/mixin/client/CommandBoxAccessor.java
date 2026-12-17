package io.github.cmdralph.fabricated.neoforge.mixin.client;

import com.mojang.brigadier.CommandDispatcher;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.commands.CommandBox;
import net.minecraft.commands.ParseContext;

/** A command box's dispatcher, which {@link ClientCommandsPacketMixin} moves from the box NeoForge merged the client commands into to the one tagged with the packet. */
@Mixin(CommandBox.class)
public interface CommandBoxAccessor<C extends ParseContext> {
	@Accessor("dispatcher")
	CommandDispatcher<C> fabricated$getDispatcher();

	@Mutable
	@Accessor("dispatcher")
	void fabricated$setDispatcher(CommandDispatcher<C> dispatcher);
}
