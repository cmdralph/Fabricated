package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;

/**
 * CI test for Fabric mods' fluids under NeoForge, which asks every fluid for a fluid type up to 26.3 and throws for a
 * mod's fluid without one. Two fluids, one of them tagged {@code minecraft:water} by the test mod's data: each family
 * has one registered type, read from Fabric's attributes (the block's light and name), water-like only for the tagged
 * one (26.4 has no types: {@link FluidTypeChecks} asks the hooks that replaced them). Placing the other in the world
 * asks NeoForge whether it meets another fluid, and a pig moves through a column of it as the version's checks expect.
 */
public final class FluidTest implements ModInitializer {
	private static final TagKey<Fluid> DRY_TAG = TagKey.create(Registries.FLUID, Identifier.fromNamespaceAndPath("fabricated_testmod", "dry"));
	private static final TagKey<Fluid> NO_FLUIDS = TagKey.create(Registries.FLUID, Identifier.fromNamespaceAndPath("fabricated_testmod", "no_fluids"));
	private static Family dry;
	private static Family wet;

	@Override
	public void onInitialize() {
		// Lava's block properties: its light (15) reaches the type through Fabric's default attributes.
		dry = new Family("dry_fluid", Blocks.LAVA);
		wet = new Family("wet_fluid", Blocks.WATER);
		FluidTypeChecks.register();
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			List<String> failed = new ArrayList<>();
			try {
				check(server.overworld(), failed);
			} catch (RuntimeException e) {
				failed.add(e.toString());
			}
			if (failed.isEmpty()) {
				TestMod.LOGGER.info("FABRICATED-TEST fluid types OK");
			} else {
				TestMod.LOGGER.error("FABRICATED-TEST fluid types FAILED: {}", failed);
			}
		});
	}

	private static void check(ServerLevel level, List<String> failed) {
		FluidTypeChecks.check(dry, wet, level, failed);

		// Placing a liquid block asks NeoForge's fluid interactions about it, which ask for its type.
		BlockPos bottom = new BlockPos(20, TestCompat.maxY(level) - 30, 20);
		for (int i = 0; i < 8; i++) level.setBlockAndUpdate(bottom.above(i), dry.block.defaultBlockState());
		EntityType<?> pigType = TestCompat.value(BuiltInRegistries.ENTITY_TYPE, Identifier.withDefaultNamespace("pig"));
		if (!(TestCompat.create(pigType, level) instanceof LivingEntity pig)) {
			failed.add("could not create a pig");
			return;
		}
		pig.setPos(bottom.getX() + 0.5, bottom.getY() + 7, bottom.getZ() + 0.5);
		level.addFreshEntity(pig);
		double start = pig.getY();
		for (int i = 0; i < 10; i++) pig.tick();
		// Fabric mods ask with their own fluids' tags, as vanilla answers for any (FLUID-2).
		pig.isEyeInFluid(DRY_TAG);
		if (pig.isEyeInFluid(NO_FLUIDS)) failed.add("the pig's eyes are in a tag without fluids");
		double fell = start - pig.getY();
		pig.discard();
		for (int i = 0; i < 8; i++) level.setBlockAndUpdate(bottom.above(i), Blocks.AIR.defaultBlockState());
		FluidTypeChecks.checkFall(fell, failed);
	}

	/** A source, its flowing fluid and its liquid block, registered under {@code <namespace>:<name>}. */
	static final class Family {
		final Identifier id;
		final FlowingFluid source;
		final FlowingFluid flowing;
		final LiquidBlock block;

		Family(String name, Block properties) {
			this("fabricated_testmod", name, properties);
		}

		Family(String namespace, String name, Block properties) {
			id = Identifier.fromNamespaceAndPath(namespace, name);
			source = TestFluid.registerSource(this, id);
			flowing = TestFluid.registerFlowing(this, Identifier.fromNamespaceAndPath(namespace, name + "_flowing"));
			ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
			block = Registry.register(BuiltInRegistries.BLOCK, key, FluidTestCompat.liquidBlock(source, TestCompat.withId(BlockBehaviour.Properties.ofFullCopy(properties), key)));
		}
	}
}
