package io.github.cmdralph.fabricated.testmod.frapi;

import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;

import io.github.cmdralph.fabricated.api.FabricApiModule;
import io.github.cmdralph.fabricated.api.Fabricated;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The screen effect inside a Fabric block model takes its level-aware particle material
 * ({@code FabricBlockStateModel.particleMaterial} with the client level and the block's position; PART-5). NeoForge
 * 26.2 and 26.3 ask the same method, which NeoForge declares too, with an empty level, so the check is what the model
 * is asked with, not that it is asked: the terrain block's model ({@code FrapiPlatform}'s, which every check of it
 * wraps) tells {@link #asked}. Once the player is in the world, the block is put at the player's eye on this client
 * only, at the end of each client tick until the effect asked, and taken away at the start of the next, before the
 * player moves (a block there would push them out), so only the frames drawn between have it. It replaces any block
 * without a block entity (the world may spawn the head in water, tall grass or powder snow), without updating the
 * neighbours' shapes. From 26.3 a block blocks the view only where it suffocates, which a tag of blocks says, so the
 * test mod's data puts the block in it. Where the effect never asked, the check says so as the game stops. With another
 * mod's renderer API (Forgified Fabric API's) Fabricated's hook stands down, so what NeoForge asks with an empty level
 * is that module's to answer for.
 */
final class ScreenEffectSpriteCheck {
	/** Client ticks the screen effect is tried for: 20 seconds. */
	private static final int TICKS = 400;
	/** The block is put and taken away for this client's frames only: its neighbours' shapes aren't updated for it. */
	private static final int KEEP_NEIGHBOURS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	private static final String MODULE = "fabric-renderer-api-v1";
	private static final AtomicBoolean REGISTERED = new AtomicBoolean();
	private static final AtomicBoolean ANSWERED = new AtomicBoolean();
	// Client thread only.
	private static int ticks;
	private static int puts;
	/** Where the block was last put, and what it replaced while it is there. */
	private static @Nullable BlockPos placed;
	private static @Nullable BlockState replaced;
	/** The first state at the eye the block couldn't be put on, or null. */
	private static @Nullable BlockState unplaceable;

	private ScreenEffectSpriteCheck() {
	}

	/** Called as the terrain block's model is baked, off the client thread: Fabric's events take that. */
	static void register() {
		if (REGISTERED.getAndSet(true)) return;
		ClientTickEvents.START_CLIENT_TICK.register(client -> takeAway(client.level));
		ClientTickEvents.END_CLIENT_TICK.register(ScreenEffectSpriteCheck::put);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			if (!ANSWERED.get()) {
				FrapiTestMod.LOGGER.error("FABRICATED-TEST frapi screen effect sprite FAILED: the effect never asked (the block put at the player's eye"
						+ " {} time(s) in {} tick(s) tried, last at {}, first not put on {})", puts, ticks, placed, unplaceable);
			}
		});
	}

	/** Called by the terrain block's model as it gives its particle material with a level. */
	static void asked(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		if (ANSWERED.get() || !fromScreenEffect() || ANSWERED.getAndSet(true)) return;
		if (level == Minecraft.getInstance().level && pos.equals(placed)) {
			FrapiTestMod.LOGGER.info("FABRICATED-TEST frapi screen effect sprite OK ({} at {})", state, pos);
		} else if (level == BlockAndTintGetter.EMPTY && anotherModsModule()) {
			FrapiTestMod.LOGGER.info("FABRICATED-TEST frapi screen effect sprite SKIPPED: {} is another mod's, which leaves NeoForge's empty level", MODULE);
		} else {
			FrapiTestMod.LOGGER.error("FABRICATED-TEST frapi screen effect sprite FAILED: asked with {} at {} for {}, the block put at the eye at {}",
					level == BlockAndTintGetter.EMPTY ? "an empty level" : level.getClass().getName(), pos, state, placed);
		}
	}

	private static boolean anotherModsModule() {
		return Fabricated.get().flatMap(api -> api.fabricApiModule(MODULE)).map(module -> module.status() == FabricApiModule.Status.PROVIDED_BY_MOD).orElse(false);
	}

	/** Whether the game asks from the screen effect: from 26.3 it is extracted with the player's state. Walks the stack: test code only. */
	private static boolean fromScreenEffect() {
		return StackWalker.getInstance().walk(frames -> frames.anyMatch(frame -> frame.getClassName().endsWith(".ScreenEffectRenderer")
				|| frame.getClassName().endsWith(".LevelExtractor") && frame.getMethodName().equals("extractPlayerState")));
	}

	private static void put(Minecraft client) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;
		if (level == null || player == null || ANSWERED.get() || ticks >= TICKS) return;
		ticks++;
		BlockPos eye = BlockPos.containing(player.getEyePosition());
		BlockState there = level.getBlockState(eye);
		Block terrain = BuiltInRegistries.BLOCK.getValue(FrapiTestMod.TERRAIN_BLOCK_ID);
		// Setting it fails where the player's chunk hasn't arrived yet.
		if (there.hasBlockEntity() || !level.setBlock(eye, terrain.defaultBlockState(), KEEP_NEIGHBOURS)) {
			if (unplaceable == null) unplaceable = there;
			return;
		}
		puts++;
		placed = eye;
		replaced = there;
	}

	private static void takeAway(@Nullable ClientLevel level) {
		BlockState state = replaced;
		replaced = null;
		if (level != null && placed != null && state != null) level.setBlock(placed, state, KEEP_NEIGHBOURS);
	}
}
