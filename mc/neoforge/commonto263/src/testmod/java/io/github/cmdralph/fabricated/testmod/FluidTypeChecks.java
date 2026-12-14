package io.github.cmdralph.fabricated.testmod;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * What {@link FluidTest} checks of a Fabric fluid on the NeoForge versions that ask every fluid for a fluid type
 * (up to 26.3): the one Fabricated registers per family, which Fabric's attributes name and light, and what NeoForge asks
 * it about entities in the fluid tagged {@code minecraft:water}: a mob that breathes under water does not drown in it, as
 * in water, and a rider is thrown off a vehicle that dismounts under water. 26.4 has its own.
 */
final class FluidTypeChecks {
	private static final int COLUMN = 8;

	private FluidTypeChecks() {
	}

	/** Fluids this version needs registered besides the families': none. */
	static void register() {
	}

	@SuppressWarnings("deprecation")
	static void check(FluidTest.Family dry, FluidTest.Family wet, ServerLevel level, List<String> failed) {
		FluidType type = dry.source.getFluidType();
		if (dry.flowing.getFluidType() != type) failed.add("the flowing fluid has another type");
		if (!dry.id.equals(NeoForgeRegistries.FLUID_TYPES.getKey(type))) failed.add("registered as " + NeoForgeRegistries.FLUID_TYPES.getKey(type));
		if (type.getLightLevel() != 15) failed.add("light " + type.getLightLevel());
		if (!type.getDescriptionId().equals(dry.block.getDescriptionId())) failed.add("description id " + type.getDescriptionId());
		if (!type.getDescription().getString().equals(dry.block.getName().getString())) failed.add("name " + type.getDescription().getString());
		if (FluidTypeCompat.waterLike(type) || !FluidTypeCompat.waterLike(wet.source.getFluidType())) {
			failed.add("water-like: untagged " + FluidTypeCompat.waterLike(type) + ", tagged " + FluidTypeCompat.waterLike(wet.source.getFluidType()));
		}

		// The tagged fluid against the untagged one's column as the control.
		BlockPos base = new BlockPos(24, TestCompat.maxY(level) - 30, 24);
		for (FluidTest.Family family : List.of(wet, dry)) {
			fill(level, base, family.block);
			LivingEntity pig = mob(level, "pig", base.above(COLUMN - 2));
			tick(pig, 10);
			boolean pigBreathes = pig.getAirSupply() >= pig.getMaxAirSupply();
			pig.discard();
			// A pig can't breathe under water: its air falls in the tagged fluid, which makes a skeleton's holding the check's point.
			if (pigBreathes != (family == dry)) failed.add(family.id.getPath() + ": a pig's air supply " + (pigBreathes ? "held" : "fell"));

			LivingEntity skeleton = mob(level, "skeleton", base.above(COLUMN - 3));
			boolean breathesUnderwater = skeleton.canBreatheUnderwater();
			boolean drowns = family.source.getFluidType().canDrownIn(skeleton);
			tick(skeleton, 10);
			boolean skeletonBreathes = skeleton.getAirSupply() >= skeleton.getMaxAirSupply();
			skeleton.discard();
			if (!breathesUnderwater) failed.add("a skeleton can't breathe under water");
			if (drowns) failed.add(family.id.getPath() + ": a skeleton drowns in the fluid");
			if (!skeletonBreathes) failed.add(family.id.getPath() + ": a skeleton's air supply fell");

			// A rider with its eyes in a fluid that is water to it is thrown off a pig, which dismounts under water.
			LivingEntity vehicle = mob(level, "pig", base.above(COLUMN - 3));
			LivingEntity rider = mob(level, "pig", base.above(COLUMN - 3));
			if (!rider.startRiding(vehicle)) {
				failed.add(family.id.getPath() + ": a pig could not ride a pig");
			} else {
				rider.setPos(vehicle.getX(), vehicle.getY() + 0.6, vehicle.getZ());
				// Where its eyes are, before the first tick may throw it off.
				if (level.getFluidState(BlockPos.containing(rider.getEyePosition())).getType() != family.source) failed.add(family.id.getPath() + ": the rider's eyes are not in the fluid");
				tick(rider, 5);
				if (rider.isPassenger() == (family == wet)) {
					failed.add(family.id.getPath() + ": a rider " + (rider.isPassenger() ? "stayed on" : "was thrown off") + " a pig that dismounts under water");
				}
			}
			rider.discard();
			vehicle.discard();
			fill(level, base, Blocks.AIR);
		}
	}

	/** A pig falling through a column of the untagged fluid moves as through air where NeoForge's movement for mod fluids applies (26.2 and later). */
	static void checkFall(double fell, List<String> failed) {
		// About 4 blocks through air in 10 ticks; none where NeoForge's movement for mod fluids applies (26.2 and later).
		if (fell < 2.0) failed.add("a pig fell " + fell + " blocks through the fluid in 10 ticks");
	}

	private static void fill(ServerLevel level, BlockPos base, Block block) {
		for (int i = 0; i < COLUMN; i++) level.setBlockAndUpdate(base.above(i), block.defaultBlockState());
	}

	private static LivingEntity mob(ServerLevel level, String name, BlockPos pos) {
		EntityType<?> type = TestCompat.value(BuiltInRegistries.ENTITY_TYPE, Identifier.withDefaultNamespace(name));
		if (!(TestCompat.create(type, level) instanceof LivingEntity mob)) throw new IllegalStateException("could not create a " + name);
		mob.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		level.addFreshEntity(mob);
		return mob;
	}

	private static void tick(Entity entity, int ticks) {
		for (int i = 0; i < ticks; i++) entity.tick();
	}
}
