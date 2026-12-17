package io.github.cmdralph.fabricated.testmod;

import java.util.List;
import java.util.StringJoiner;

import io.github.cmdralph.fabricated.forgetest.ForgeTestMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.fluids.FluidType;

/**
 * What {@link FluidTest} checks of a Fabric fluid beyond the fluid type's name and light, up to 26.3: how entities fare in
 * the fluid tagged {@code minecraft:water}. Fabric API did not give fluids their own entity behaviour then, and Forge
 * moves an entity in a fluid that is not water to it as in air (the in-game mod's {@code LivingEntityFluidTravelMixin}),
 * so a pig falls through it. The tagged fluid is water to entities, and Forge asks its type whether an entity drowns in it
 * and whether a rider stays on a vehicle in it, which Fabricated answers as vanilla does for water: a mob that breathes
 * under water keeps its air, and a rider is thrown off a vehicle that dismounts under water. The game's own checks of the
 * water tag count a fish there as under water, so it keeps its air too.
 */
final class FluidTypeChecks {
	private static final int COLUMN = 8;

	private FluidTypeChecks() {
	}

	/** Registers what the checks use, while the registries are open: nothing. */
	static void register() {
	}

	/** The checks of how entities fare in the tagged fluid, with the untagged one's column as the control. */
	@SuppressWarnings("deprecation")
	static void check(FluidTest.Family dry, FluidTest.Family wet, ServerLevel level, List<String> failed) {
		BlockPos base = ForgeTestMod.testSite(level, 4, 4);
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

			// A cod keeps its air while the game counts it as in water, which vanilla's checks of the water tag say of the tagged fluid.
			LivingEntity cod = mob(level, "cod", base.above(COLUMN - 3));
			tick(cod, 10);
			boolean codBreathes = cod.getAirSupply() >= cod.getMaxAirSupply();
			String water = water(cod);
			cod.discard();
			if (codBreathes != (family == wet)) failed.add(family.id.getPath() + ": a cod's air supply " + (codBreathes ? "held" : "fell"));
			if (!water.equals(family == wet ? "in, under, eyes, height" : "")) failed.add(family.id.getPath() + ": water to a cod by [" + water + "]");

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

	/** Entities swim in the fluid tagged {@code minecraft:water}, as in water, and not in the untagged one. */
	static void checkSwimming(FluidType dry, FluidType wet, List<String> failed) {
		boolean dryWater = dry.canSwim(null);
		boolean wetWater = wet.canSwim(null);
		if (dryWater || !wetWater) failed.add("water to entities: untagged " + dryWater + ", tagged " + wetWater);
	}

	/** A pig falls through a column of the untagged fluid as through air. */
	static void checkFall(double fell, List<String> failed) {
		// About 4 blocks through air in 10 ticks; far less where Forge moves it as in lava.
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

	/** Which of the game's checks of the water tag say the entity is in water: in it, under it, its eyes in it, its height above them. */
	@SuppressWarnings("deprecation")
	private static String water(Entity entity) {
		StringJoiner checks = new StringJoiner(", ");
		if (entity.isInWater()) checks.add("in");
		if (entity.isUnderWater()) checks.add("under");
		if (entity.isEyeInFluid(FluidTags.WATER)) checks.add("eyes");
		if (entity.getFluidHeight(FluidTags.WATER) > entity.getEyeHeight()) checks.add("height");
		return checks.toString();
	}

	private static void tick(Entity entity, int ticks) {
		for (int i = 0; i < ticks; i++) entity.tick();
	}
}
