package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import io.github.cmdralph.fabricated.forgetest.ForgeTestMod;
import net.minecraft.core.BlockPos;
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
import net.minecraftforge.fluids.FluidType;

import net.fabricmc.fabric.api.block.v1.fluid.EntityFluidExtension;
import net.fabricmc.fabric.api.block.v1.fluid.FabricFluid;

/**
 * What {@link FluidTest} checks of a Fabric fluid on 26.4, where Fabric API's block module gives fluids their own
 * entity behaviour: Forge's own hooks, asked of the fluid's type, which Fabricated answers from the fluid's Fabric
 * methods and properties (or Fabric API's mixins reach through Forge's code). Each group logs its own
 * {@code FABRICATED-TEST fluid <group> OK} line. The groups put entities in a column of each fluid on a server (the test
 * mod's families, one with every Fabric property set, and vanilla's water and lava) and ask Forge's code, not
 * Fabricated's: ticking a pig is what makes Forge move it, enter it and drown it. Sinking and sprinting in a fluid are the
 * client's, which this server run cannot check: they are asked of the fluid's Fabric methods, which the client's
 * mixins pass on.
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
		flagged = new FluidTest.Family(TestFluid.FLAGGED, Blocks.WATER);
	}

	/** The checks of how Forge's hooks reach the fluids' Fabric methods. */
	static void check(FluidTest.Family dry, FluidTest.Family wet, ServerLevel level, List<String> failed) {
		BlockPos base = base(level);
		group("travel", failures -> travel(level, base, dry, failures));
		group("item movement", failures -> itemMovement(level, base, dry, wet, failures));
		group("drowning", failures -> drowning(level, base, dry, wet, failures));
		group("boats", failures -> boats(level, dry, wet, failures));
		group("entity state", failures -> entityState(level, base, dry, wet, failures));
		group("enter exit", failures -> enterExit(level, base, failures));
		group("vanilla unchanged", failures -> vanillaUnchanged(level, base, failures));
	}

	/**
	 * Entities swim in none of the test fluids: Forge asks {@code minecraft:swimmable} itself, as Fabric does, and the
	 * fluid tagged {@code minecraft:water} is not in it ({@link #fallAndSwim} asks Forge's own check).
	 */
	static void checkSwimming(FluidType dry, FluidType wet, List<String> failed) {
		boolean dryWater = dry.canSwim(null);
		boolean wetWater = wet.canSwim(null);
		if (dryWater || wetWater) failed.add("swimming in a fluid outside minecraft:swimmable: untagged " + dryWater + ", tagged " + wetWater);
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
		} catch (RuntimeException | LinkageError e) {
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

	private static void itemMovement(ServerLevel level, BlockPos base, FluidTest.Family dry, FluidTest.Family wet, List<String> failures) {
		// The hook itself: the multiplier the fluid sets scales the item's sideways movement, none leaves it falling, whether
		// or not the fluid is tagged minecraft:water (only vanilla's own water is water to an item, as Fabric has it).
		double flaggedSideways = sideways(level, base, flagged.source.getFluidType());
		if (Math.abs(flaggedSideways - TestFluid.FLAGGED_ITEM_MOVEMENT) > 1.0E-6) failures.add("flagged fluid: sideways movement " + flaggedSideways);
		for (FluidTest.Family family : List.of(dry, wet)) {
			double sideways = sideways(level, base, family.source.getFluidType());
			if (sideways != 1.0) failures.add(family.id.getPath() + ": fluid without multiplier: sideways movement " + sideways);
			ItemEntity falling = item(level, base);
			family.source.getFluidType().setItemMovement(falling);
			if (falling.getDeltaMovement().y >= 0.0) failures.add(family.id.getPath() + ": fluid without multiplier: item does not fall");
			falling.discard();
		}

		// Forge's own call: an item floating in the fluid is asked of its type on each tick.
		fill(level, base, flagged.block);
		ItemEntity item = item(level, base.above(COLUMN / 2));
		item.tick();
		if (item.getDeltaMovement().x > 0.6) failures.add("an item in the flagged fluid kept its speed: " + item.getDeltaMovement().x);
		item.discard();
		fill(level, base, wet.block);
		ItemEntity sinking = item(level, base.above(COLUMN / 2));
		sinking.tick();
		if (sinking.getDeltaMovement().y >= 0.0) failures.add("an item in the fluid tagged minecraft:water, without multiplier, did not fall: " + sinking.getDeltaMovement().y);
		sinking.discard();
		fill(level, base, Blocks.AIR);
	}

	private static double sideways(ServerLevel level, BlockPos base, FluidType type) {
		ItemEntity item = item(level, base);
		type.setItemMovement(item);
		double x = item.getDeltaMovement().x;
		item.discard();
		return x;
	}

	@SuppressWarnings("deprecation")
	private static void drowning(ServerLevel level, BlockPos base, FluidTest.Family dry, FluidTest.Family wet, List<String> failures) {
		LivingEntity pig = pig(level, base);
		if (!flagged.source.getFluidType().canDrownIn(pig)) failures.add("a pig can't drown in the fluid that sets canDrownIn");
		if (dry.source.getFluidType().canDrownIn(pig)) failures.add("a pig drowns in a fluid that doesn't drown");
		if (!wet.source.getFluidType().canDrownIn(pig)) failures.add("a pig can't drown in a fluid tagged minecraft:water");
		pig.discard();

		// Forge asks canBreatheUnderwater itself only for its own water: a mob that breathes under water must not drown in the others.
		LivingEntity skeleton = mob(level, "skeleton", base);
		if (!skeleton.canBreatheUnderwater()) failures.add("a skeleton can't breathe under water");
		if (flagged.source.getFluidType().canDrownIn(skeleton)) failures.add("a skeleton drowns in the fluid that sets canDrownIn");
		if (wet.source.getFluidType().canDrownIn(skeleton)) failures.add("a skeleton drowns in a fluid tagged minecraft:water");
		skeleton.discard();

		// Forge's air supply: it falls with the eyes in a fluid that drowns, and stays with the eyes in one that doesn't.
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
			if (!((EntityFluidExtension) breather).isEyeInFluid(BuiltInRegistries.FLUID.getResourceKey(family.source).orElseThrow())) {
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
				if (!((EntityFluidExtension) rider).isEyeInFluid(BuiltInRegistries.FLUID.getResourceKey(family.source).orElseThrow())) {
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

		if (!flagged.source.getFluidType().supportsBoating(boat)) failures.add("a boat can't float on the fluid that sets supportsBoats");
		if (dry.source.getFluidType().supportsBoating(boat)) failures.add("a boat floats on a fluid that doesn't support boats");
		if (!wet.source.getFluidType().supportsBoating(boat)) failures.add("a boat can't float on a fluid tagged minecraft:water");
		boat.discard();
	}

	private static void entityState(ServerLevel level, BlockPos base, FluidTest.Family dry, FluidTest.Family wet, List<String> failures) {
		LivingEntity pig = pig(level, base);
		if (!flagged.source.canEntityMoveDown(pig) || dry.source.canEntityMoveDown(pig) || !wet.source.canEntityMoveDown(pig)) {
			failures.add("moving down: flagged " + flagged.source.canEntityMoveDown(pig) + ", untagged " + dry.source.canEntityMoveDown(pig) + ", tagged " + wet.source.canEntityMoveDown(pig));
		}
		pig.discard();

		fallAndSwim(level, base, dry, wet, failures);

		for (FluidTest.Family family : List.of(flagged, dry)) {
			fill(level, base, family.block);
			LivingEntity swimmer = pig(level, base.above(COLUMN - 2));
			tick(swimmer, 2);
			boolean eyesInside = ((EntityFluidExtension) swimmer).isEyeInFluid(BuiltInRegistries.FLUID.getResourceKey(family.source).orElseThrow());
			boolean sprints = family.source.canEntitySprintInFluid(swimmer);
			if (!eyesInside) failures.add(family.id.getPath() + ": the pig's eyes are not in the fluid");
			if (sprints != (family == flagged)) failures.add(family.id.getPath() + ": sprinting " + sprints);
			swimmer.discard();
			fill(level, base, Blocks.AIR);
		}
	}

	/**
	 * What Forge's own code asks of a fluid's type for an entity in the column: the fluid's multiplier (vanilla's property,
	 * 0 where none is set, whatever its tags) breaks the fall, and the entity swims by {@code minecraft:swimmable} alone,
	 * as on Fabric: the tagged-water fluid is not in it.
	 */
	private static void fallAndSwim(ServerLevel level, BlockPos base, FluidTest.Family dry, FluidTest.Family wet, List<String> failures) {
		for (FluidTest.Family family : List.of(flagged, dry, wet)) {
			float multiplier = family == flagged ? TestFluid.FLAGGED_FALL_DISTANCE : 0.0F;
			fill(level, base, family.block);
			LivingEntity pig = pig(level, base.above(COLUMN - 2));
			float asked = family.source.getFluidType().getFallDistanceModifier(pig);
			if (asked != multiplier) failures.add(family.id.getPath() + ": fall distance multiplier " + asked + ", not " + multiplier);
			pig.fallDistance = 10.0;
			tick(pig, 3);
			// Each tick scales the distance by the multiplier: all but gone for 0, an eighth for 0.5, none lost for 1.
			if (pig.fallDistance > (multiplier == 0.0F ? 0.5 : 5.0)) failures.add(family.id.getPath() + ": a pig kept " + pig.fallDistance + " of 10 blocks of fall in the fluid");
			if (pig.isInSwimmableLiquid()) failures.add(family.id.getPath() + ": a pig swims in a fluid outside minecraft:swimmable");
			pig.discard();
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

	/** Forge's own types for vanilla's fluids say what Fabric's methods say of them: Fabric's behaviour is the game's. */
	private static void vanillaUnchanged(ServerLevel level, BlockPos base, List<String> failures) {
		LivingEntity pig = pig(level, base);
		EntityType<?> type = TestCompat.value(BuiltInRegistries.ENTITY_TYPE, Identifier.withDefaultNamespace("oak_boat"));
		AbstractBoat boat = TestCompat.create(type, level) instanceof AbstractBoat created ? created : null;
		for (Fluid fluid : List.of(Fluids.WATER, Fluids.LAVA)) {
			String name = BuiltInRegistries.FLUID.getKey(fluid).getPath();
			FluidType forge = fluid.getFluidType();
			FabricFluid fabric = (FabricFluid) fluid;
			if (forge.canDrownIn(pig) != fabric.canEntityDrownInFluid(pig)) failures.add(name + ": canDrownIn");
			if (boat != null && forge.supportsBoating(boat) != fabric.canSupportBoats(boat)) failures.add(name + ": supportsBoating");
			double sideways = sideways(level, base, forge);
			ItemEntity item = item(level, base);
			double multiplier = fabric.getItemEntityMovementMultiplier(item).orElseThrow();
			item.discard();
			if (Math.abs(sideways - multiplier) > 1.0E-6) failures.add(name + ": item movement " + sideways + ", Fabric's " + multiplier);
		}
		pig.discard();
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
		return ForgeTestMod.testSite(level, 4, 4);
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
}
