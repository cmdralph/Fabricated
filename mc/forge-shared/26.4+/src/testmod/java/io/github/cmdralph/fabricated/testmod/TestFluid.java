package io.github.cmdralph.fabricated.testmod;

import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.block.v1.fluid.FabricFluid;

/**
 * A Fabric mod's fluid, written the way Fabric API's own test fluids are, for {@link FluidTest}: it sets Fabric's
 * properties (and vanilla's fall distance multiplier) and overrides Fabric's methods, and names nothing of Forge's. One fluid is a family's source and its
 * flowing fluid from 26.4 on, so a family has the one. It counts what Fabric's methods are asked, which the checks of
 * {@link FluidTypeChecks} compare with what Forge's own code asked it to do. It implements Fabric's interface, which at
 * run time Fabric API's mixin puts on every fluid anyway: compiled against the game alone, the test mod's overrides
 * need it named.
 */
final class TestFluid extends FlowingFluid implements FabricFluid {
	/** The id of the family that sets every one of Fabric's properties; the others set none. */
	static final String FLAGGED = "flagged_fluid";
	/** The item movement multiplier of the flagged family. */
	static final double FLAGGED_ITEM_MOVEMENT = 0.5;
	/** The fall distance multiplier of the flagged family: the others keep the default, 0. */
	static final float FLAGGED_FALL_DISTANCE = 0.5F;
	static final AtomicInteger TRAVELS = new AtomicInteger();
	static final AtomicInteger ENTERS = new AtomicInteger();
	static final AtomicInteger EXITS = new AtomicInteger();

	private final FluidTest.Family family;

	private TestFluid(FluidTest.Family family, Fluid.Properties properties) {
		super(properties);
		this.family = family;
	}

	/** A family's fluid, which sets Fabric's properties when it is the flagged family's. */
	static TestFluid source(FluidTest.Family family) {
		Fluid.Properties properties = Fluid.Properties.of().explosionResistance(100.0F);
		if (family.id.getPath().equals(FLAGGED)) {
			properties = ((FabricFluid.FabricProperties) properties).canDrownIn();
			properties = ((FabricFluid.FabricProperties) properties).supportsBoats();
			properties = ((FabricFluid.FabricProperties) properties).allowMovingDown();
			properties = ((FabricFluid.FabricProperties) properties).allowSprintingIn();
			properties = ((FabricFluid.FabricProperties) properties).itemEntityMovementMultiplier(FLAGGED_ITEM_MOVEMENT);
			properties = properties.fallDistanceMultiplier(FLAGGED_FALL_DISTANCE);
		}

		return new TestFluid(family, properties);
	}

	/** A family's flowing fluid is its fluid: there is no other. */
	static TestFluid flowing(FluidTest.Family family, TestFluid source) {
		return source;
	}

	/** Registers a family's fluid, after the block and the bucket are made. */
	static void register(FluidTest.Family family, TestFluid source, TestFluid flowing, String name) {
		Registry.register(BuiltInRegistries.FLUID, family.id, source);
	}

	@Override
	public boolean handleEntityTravelInFluid(LivingEntity entity, Vec3 input, double baseGravity, boolean isFalling, double oldY) {
		TRAVELS.incrementAndGet();
		FabricFluid.travelLikeInLava(entity, this, input, baseGravity, isFalling, oldY);
		return true;
	}

	@Override
	public void onEntityFluidEnter(Entity entity) {
		ENTERS.incrementAndGet();
	}

	@Override
	public void onEntityFluidExit(Entity entity) {
		EXITS.incrementAndGet();
	}

	@Override
	protected boolean canConvertToSource(ServerLevel level) {
		return false;
	}

	@Override
	protected void beforeDestroyingBlock(LevelAccessor level, BlockPos pos, BlockState state) {
	}

	@Override
	public int getSlopeFindDistance(LevelReader level) {
		return 4;
	}

	@Override
	public BlockState createLegacyBlock(FluidState state) {
		return family.block.defaultBlockState().setValue(LiquidBlock.LEVEL, getLegacyLevel(state));
	}

	@Override
	public int getDropOff(LevelReader level) {
		return 1;
	}

	@Override
	public int getTickDelay(LevelReader level) {
		return 5;
	}

	@Override
	public boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, FluidState fluid, Direction direction) {
		return false;
	}
}
