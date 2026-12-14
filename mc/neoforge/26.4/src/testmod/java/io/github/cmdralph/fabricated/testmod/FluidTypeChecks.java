package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.SoundActions;

/**
 * What {@link FluidTest} checks of a Fabric fluid on 26.4, where NeoForge has no fluid types: the hooks it asks the
 * fluid itself, which Fabricated answers from the fluid's Fabric methods and properties. Each group logs its own
 * {@code FABRICATED-TEST fluid <group> OK} line. The groups put entities in a column of each fluid on a server (the
 * test mod's families, one with every Fabric property set, and vanilla's water and lava) and ask NeoForge's
 * code, not Fabricated's: ticking a pig is what makes NeoForge ask the fluid to move it, enter it and drown it.
 * Sinking and sprinting in a fluid are the client's, which this server run cannot check: they are asked of the
 * fluid's Fabric methods, which the client's hooks pass on.
 */
final class FluidTypeChecks {
	private static final int COLUMN = 8;
	private static FluidTest.Family flagged;

	private FluidTypeChecks() {
	}

	/**
	 * Registers the family that sets every Fabric property, while the registries are open, under a namespace that is no
	 * mod's id: its class is what tells it is a Fabric mod's.
	 */
	static void register() {
		flagged = new FluidTest.Family("fabricated_testmod_fluids", TestFluid.FLAGGED, Blocks.WATER);
	}

	/** The fluid types' replacement: NeoForge's name, light and water-like hooks of the untagged and tagged families. */
	static void check(FluidTest.Family dry, FluidTest.Family wet, ServerLevel level, List<String> failed) {
		Fluid fluid = dry.source;
		if (fluid.getLightEmission() != 15) failed.add("light " + fluid.getLightEmission());
		if (!fluid.getDescriptionId().equals(dry.block.getDescriptionId())) failed.add("description id " + fluid.getDescriptionId());
		if (!fluid.getDescription().getString().equals(dry.block.getName().getString())) failed.add("name " + fluid.getDescription().getString());
		LivingEntity pig = pig(level, base(level));
		if (dry.source.canExtinguish(pig) || dry.source.canHydrate(pig) || !wet.source.canExtinguish(pig) || !wet.source.canHydrate(pig)) {
			failed.add("water-like: untagged " + dry.source.canExtinguish(pig) + ", tagged " + wet.source.canExtinguish(pig));
		}
		pig.discard();

		BlockPos base = base(level);
		group("travel", failures -> travel(level, base, dry, failures));
		group("item movement", failures -> itemMovement(level, base, dry, failures));
		group("drowning", failures -> drowning(level, base, dry, wet, failures));
		group("boats", failures -> boats(level, dry, wet, failures));
		group("entity state", failures -> entityState(level, base, dry, wet, failures));
		group("enter exit", failures -> enterExit(level, base, failures));
		group("vanilla unchanged", failures -> vanillaUnchanged(level, base, failures));
	}

	/** A pig falling through a column of the untagged fluid is held back as in lava, where Fabric's default movement puts it. */
	static void checkFall(double fell, List<String> failed) {
		// About 4 blocks through air in 10 ticks; about 1 with Fabric's lava-like movement and no drag.
		if (fell >= 2.0) failed.add("a pig fell " + fell + " blocks through the fluid in 10 ticks, as through air");
	}

	private static void group(String name, Consumer<List<String>> check) {
		List<String> failures = new ArrayList<>();
		try {
			check.accept(failures);
		} catch (RuntimeException e) {
			failures.add(e.toString());
		}

		if (failures.isEmpty()) {
			TestMod.LOGGER.info("FABRICATED-TEST fluid {} OK", name);
		} else {
			TestMod.LOGGER.error("FABRICATED-TEST fluid {} FAILED: {}", name, failures);
		}
	}

	private static void travel(ServerLevel level, BlockPos base, FluidTest.Family dry, List<String> failures) {
		fill(level, base, dry.block);
		LivingEntity pig = pig(level, base.above(COLUMN - 1));
		int travels = TestFluid.TRAVELS.get();
		tick(pig, 10);
		if (TestFluid.TRAVELS.get() == travels) failures.add("a pig in the fluid was not moved by the fluid's handleEntityTravelInFluid");
		pig.discard();
		fill(level, base, Blocks.AIR);
	}

	private static void itemMovement(ServerLevel level, BlockPos base, FluidTest.Family dry, List<String> failures) {
		// The hook itself: the multiplier the fluid sets scales the item's sideways movement, none leaves it falling.
		if (Math.abs(sideways(level, base, flagged.source) - TestFluid.FLAGGED_ITEM_MOVEMENT) > 1.0E-6) {
			failures.add("flagged fluid: sideways movement " + sideways(level, base, flagged.source));
		}
		if (sideways(level, base, dry.source) != 1.0) failures.add("fluid without multiplier: sideways movement " + sideways(level, base, dry.source));
		ItemEntity falling = item(level, base);
		dry.source.setItemMovement(falling);
		if (falling.getDeltaMovement().y >= 0.0) failures.add("fluid without multiplier: item does not fall");
		falling.discard();

		// NeoForge's own call: an item floating in the fluid is asked of it on each tick.
		fill(level, base, flagged.block);
		ItemEntity item = item(level, base.above(COLUMN / 2));
		item.tick();
		if (item.getDeltaMovement().x > 0.6) failures.add("an item in the flagged fluid kept its speed: " + item.getDeltaMovement().x);
		item.discard();
		fill(level, base, Blocks.AIR);
	}

	private static double sideways(ServerLevel level, BlockPos base, Fluid fluid) {
		ItemEntity item = item(level, base);
		fluid.setItemMovement(item);
		double x = item.getDeltaMovement().x;
		item.discard();
		return x;
	}

	@SuppressWarnings("deprecation")
	private static void drowning(ServerLevel level, BlockPos base, FluidTest.Family dry, FluidTest.Family wet, List<String> failures) {
		LivingEntity pig = pig(level, base);
		if (!flagged.source.canDrownIn(pig) || pig.canBreatheUnderFluid(flagged.source)) failures.add("a pig can breathe in the fluid that sets canDrownIn");
		if (dry.source.canDrownIn(pig) || !pig.canBreatheUnderFluid(dry.source)) failures.add("a pig can't breathe in a fluid that doesn't drown");
		if (!wet.source.canDrownIn(pig)) failures.add("a pig can breathe in a fluid tagged minecraft:water");

		// A mob that breathes under water must not drown in a Fabric fluid, as it doesn't in water.
		LivingEntity skeleton = mob(level, "skeleton", base);
		if (!skeleton.canBreatheUnderwater()) failures.add("a skeleton can't breathe under water");
		if (flagged.source.canDrownIn(skeleton) || !skeleton.canBreatheUnderFluid(flagged.source)) failures.add("a skeleton can't breathe in the fluid that sets canDrownIn");
		if (wet.source.canDrownIn(skeleton) || !skeleton.canBreatheUnderFluid(wet.source)) failures.add("a skeleton can't breathe in a fluid tagged minecraft:water");
		skeleton.discard();

		// NeoForge's air supply: it falls with the eyes in a fluid that drowns, and stays with the eyes in one that doesn't.
		for (FluidTest.Family family : List.of(flagged, dry, wet)) {
			fill(level, base, family.block);
			LivingEntity swimmer = pig(level, base.above(COLUMN - 2));
			tick(swimmer, 10);
			boolean breathing = swimmer.getAirSupply() >= swimmer.getMaxAirSupply();
			if (breathing != (family == dry)) {
				failures.add(family.id.getPath() + ": air supply " + swimmer.getAirSupply() + " of " + swimmer.getMaxAirSupply());
			}
			swimmer.discard();

			// The mob that breathes under water keeps its air in each.
			LivingEntity breather = mob(level, "skeleton", base.above(COLUMN - 3));
			tick(breather, 10);
			if (!breather.isEyeInFluid(BuiltInRegistries.FLUID.getResourceKey(family.source).orElseThrow())) {
				failures.add(family.id.getPath() + ": the skeleton's eyes are not in the fluid");
			}
			if (breather.getAirSupply() < breather.getMaxAirSupply()) {
				failures.add(family.id.getPath() + ": a skeleton's air supply fell to " + breather.getAirSupply() + " of " + breather.getMaxAirSupply());
			}
			breather.discard();
			fill(level, base, Blocks.AIR);
		}

		// A rider with its eyes in a fluid that drowns it is thrown off a vehicle that dismounts under water (a pig), as in water.
		for (FluidTest.Family family : List.of(flagged, dry, wet)) {
			fill(level, base, family.block);
			LivingEntity vehicle = pig(level, base.above(COLUMN - 3));
			LivingEntity rider = pig(level, base.above(COLUMN - 3));
			if (!rider.startRiding(vehicle)) {
				failures.add(family.id.getPath() + ": a pig could not ride a pig");
			} else {
				rider.setPos(vehicle.getX(), vehicle.getY() + 0.6, vehicle.getZ());
				tick(rider, 1);
				if (!rider.isEyeInFluid(BuiltInRegistries.FLUID.getResourceKey(family.source).orElseThrow())) {
					failures.add(family.id.getPath() + ": the rider's eyes are not in the fluid");
				}
				tick(rider, 4);
				if (rider.isPassenger() == (family != dry)) {
					failures.add(family.id.getPath() + ": a rider " + (rider.isPassenger() ? "stayed on" : "was thrown off") + " a pig that dismounts under water");
				}
			}
			rider.discard();
			vehicle.discard();
			fill(level, base, Blocks.AIR);
		}
	}

	private static void boats(ServerLevel level, FluidTest.Family dry, FluidTest.Family wet, List<String> failures) {
		EntityType<?> type = TestCompat.value(BuiltInRegistries.ENTITY_TYPE, Identifier.withDefaultNamespace("oak_boat"));
		if (!(TestCompat.create(type, level) instanceof AbstractBoat boat)) {
			failures.add("could not create a boat");
			return;
		}

		if (!boat.canBoatInFluid(holder(flagged.source))) failures.add("a boat can't float on the fluid that sets supportsBoats");
		if (boat.canBoatInFluid(holder(dry.source))) failures.add("a boat floats on a fluid that doesn't support boats");
		if (!boat.canBoatInFluid(holder(wet.source))) failures.add("a boat can't float on a fluid tagged minecraft:water");
		boat.discard();
	}

	private static void entityState(ServerLevel level, BlockPos base, FluidTest.Family dry, FluidTest.Family wet, List<String> failures) {
		LivingEntity pig = pig(level, base);
		if (!flagged.source.canEntityMoveDown(pig) || dry.source.canEntityMoveDown(pig) || !wet.source.canEntityMoveDown(pig)) {
			failures.add("moving down: flagged " + flagged.source.canEntityMoveDown(pig) + ", untagged " + dry.source.canEntityMoveDown(pig) + ", tagged " + wet.source.canEntityMoveDown(pig));
		}

		for (FluidTest.Family family : List.of(flagged, dry)) {
			fill(level, base, family.block);
			LivingEntity swimmer = pig(level, base.above(COLUMN - 2));
			tick(swimmer, 2);
			boolean eyesInside = swimmer.isEyeInFluid(BuiltInRegistries.FLUID.getResourceKey(family.source).orElseThrow());
			boolean sprints = family.source.canEntitySprintInFluid(swimmer);
			if (!eyesInside) failures.add(family.id.getPath() + ": the pig's eyes are not in the fluid");
			if (sprints != (family == flagged)) failures.add(family.id.getPath() + ": sprinting " + sprints);
			swimmer.discard();
			fill(level, base, Blocks.AIR);
		}
	}

	private static void enterExit(ServerLevel level, BlockPos base, List<String> failures) {
		// An entity created in a fluid enters none: its first tick notes the fluid without telling it.
		LivingEntity pig = pig(level, base.above(COLUMN - 2));
		tick(pig, 1);
		fill(level, base, flagged.block);
		int enters = TestFluid.ENTERS.get();
		tick(pig, 5);
		if (TestFluid.ENTERS.get() == enters) failures.add("onEntityFluidEnter was not asked when a pig entered the fluid");
		fill(level, base, Blocks.AIR);
		int exits = TestFluid.EXITS.get();
		tick(pig, 3);
		if (TestFluid.EXITS.get() == exits) failures.add("onEntityFluidExit was not asked when the fluid left a pig");
		pig.discard();
	}

	private static void vanillaUnchanged(ServerLevel level, BlockPos base, List<String> failures) {
		LivingEntity pig = pig(level, base);
		EntityType<?> type = TestCompat.value(BuiltInRegistries.ENTITY_TYPE, Identifier.withDefaultNamespace("oak_boat"));
		AbstractBoat boat = TestCompat.create(type, level) instanceof AbstractBoat created ? created : null;
		for (Fluid fluid : List.of(Fluids.WATER, Fluids.LAVA)) {
			String name = BuiltInRegistries.FLUID.getKey(fluid).getPath();
			if (fluid.canDrownIn(pig) != fluid.getExtendedProperties().canDrown()) failures.add(name + ": canDrownIn");
			if (boat != null && fluid.supportsBoating(boat) != fluid.getExtendedProperties().supportsBoating()) failures.add(name + ": supportsBoating");
			if (fluid.canExtinguish(pig) != fluid.getExtendedProperties().canExtinguish()) failures.add(name + ": canExtinguish");
			if (fluid.getLightEmission() != fluid.getExtendedProperties().getLightEmission()) failures.add(name + ": light");
			if (!fluid.getDescriptionId().equals(fluid.getExtendedProperties().getDescriptionId())) failures.add(name + ": description id " + fluid.getDescriptionId());
			if (fluid.getSound(SoundActions.BUCKET_EMPTY) != fluid.getExtendedProperties().getSound(SoundActions.BUCKET_EMPTY)) failures.add(name + ": bucket sound");
			if (Math.abs(sideways(level, base, fluid) - fluid.getExtendedProperties().getItemMovementMultiplier()) > 1.0E-6) failures.add(name + ": item movement");
		}
		if (boat != null) boat.discard();

		// Entities in vanilla's fluids are not handed to a Fabric fluid's methods.
		int asked = TestFluid.TRAVELS.get() + TestFluid.ENTERS.get();
		for (Block block : List.of(Blocks.WATER, Blocks.LAVA)) {
			fill(level, base, block);
			LivingEntity swimmer = pig(level, base.above(COLUMN - 2));
			tick(swimmer, 5);
			swimmer.discard();
			fill(level, base, Blocks.AIR);
		}
		if (TestFluid.TRAVELS.get() + TestFluid.ENTERS.get() != asked) failures.add("a Fabric fluid was asked about an entity in water or lava");
	}

	private static BlockPos base(ServerLevel level) {
		return new BlockPos(24, TestCompat.maxY(level) - 30, 24);
	}

	private static void fill(ServerLevel level, BlockPos base, Block block) {
		for (int i = 0; i < COLUMN; i++) level.setBlockAndUpdate(base.above(i), block.defaultBlockState());
	}

	private static LivingEntity pig(ServerLevel level, BlockPos pos) {
		return mob(level, "pig", pos);
	}

	private static LivingEntity mob(ServerLevel level, String name, BlockPos pos) {
		EntityType<?> type = TestCompat.value(BuiltInRegistries.ENTITY_TYPE, Identifier.withDefaultNamespace(name));
		if (!(TestCompat.create(type, level) instanceof LivingEntity mob)) throw new IllegalStateException("could not create a " + name);
		mob.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		level.addFreshEntity(mob);
		return mob;
	}

	private static ItemEntity item(ServerLevel level, BlockPos pos) {
		ItemEntity item = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, new ItemStack(Items.STICK));
		item.setDeltaMovement(1.0, 0.0, 0.0);
		level.addFreshEntity(item);
		return item;
	}

	private static void tick(Entity entity, int ticks) {
		for (int i = 0; i < ticks; i++) entity.tick();
	}

	private static Holder<Fluid> holder(Fluid fluid) {
		return BuiltInRegistries.FLUID.wrapAsHolder(fluid);
	}
}
