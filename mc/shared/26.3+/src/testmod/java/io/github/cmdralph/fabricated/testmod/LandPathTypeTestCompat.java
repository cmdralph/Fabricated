package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.fabricmc.fabric.api.registry.LandPathTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * What {@link ContentRegistriesTestCompat} checks of Fabric's land path types (Fabric API 0.169, whose registry now keeps its table in
 * {@code LandPathTypeRegistryImpl} and whose pathfinding hook stands aside while it is empty): two test blocks, one with
 * a path type of its own and one only as a neighbour of a path. The registry must answer for both, and a mob's
 * pathfinding context in the level must see the path type the registry gives each.
 */
final class LandPathTypeTestCompat {
	private static final BlockPos POS = new BlockPos(0, 200, 0);
	private static Block direct;
	private static Block neighbour;

	private LandPathTypeTestCompat() {
	}

	static void init() {
		direct = register("land_path_direct");
		neighbour = register("land_path_neighbour");
		LandPathTypeRegistry.register(direct, PathType.DAMAGING, null);
		LandPathTypeRegistry.register(neighbour, null, PathType.DAMAGE_CAUTIOUS);
	}

	private static Block register(String path) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("fabricated_testmod", path));
		return Registry.register(BuiltInRegistries.BLOCK, key, new Block(BlockBehaviour.Properties.of().setId(key)));
	}

	static void check(MinecraftServer server) {
		List<String> failed = new ArrayList<>();
		ServerLevel level = server.overworld();
		if (LandPathTypeRegistry.getPathType(direct.defaultBlockState(), level, POS, false) != PathType.DAMAGING) failed.add("direct");
		if (LandPathTypeRegistry.getPathType(direct.defaultBlockState(), level, POS, true) != null) failed.add("direct_as_neighbour");
		if (LandPathTypeRegistry.getPathType(neighbour.defaultBlockState(), level, POS, true) != PathType.DAMAGE_CAUTIOUS) failed.add("neighbour");
		if (LandPathTypeRegistry.getPathType(neighbour.defaultBlockState(), level, POS, false) != null) failed.add("neighbour_as_direct");

		// What pathfinding sees in the level: the block placed high above any terrain, and removed again.
		Mob mob = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
		if (mob == null) {
			failed.add("mob");
		} else {
			BlockPos above = POS.above(10);
			mob.setPos(above.getX() + 0.5, above.getY(), above.getZ() + 0.5);
			level.getChunkAt(POS);
			PathfindingContext context = new PathfindingContext(level, mob);
			level.setBlock(POS, direct.defaultBlockState(), Block.UPDATE_ALL);
			if (context.getPathTypeFromState(POS.getX(), POS.getY(), POS.getZ()) != PathType.DAMAGING) failed.add("pathfinding_direct");
			level.setBlock(POS, neighbour.defaultBlockState(), Block.UPDATE_ALL);
			if (WalkNodeEvaluator.getPathTypeStatic(mob, POS) != PathType.DAMAGE_CAUTIOUS) failed.add("pathfinding_neighbour");
			level.removeBlock(POS, false);
			mob.discard();
		}
		TestMod.report("land path types", failed, "fabric-content-registries-v0", Map.of());
	}
}
