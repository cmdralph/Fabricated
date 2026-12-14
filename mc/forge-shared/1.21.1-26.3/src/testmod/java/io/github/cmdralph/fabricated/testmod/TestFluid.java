package io.github.cmdralph.fabricated.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

/**
 * A Fabric mod's fluid, written the way Fabric API's own test fluids are, for {@link FluidTest}: it names no Forge
 * fluid type, as no Fabric fluid does.
 */
abstract class TestFluid extends FlowingFluid {
	private final FluidTest.Family family;

	TestFluid(FluidTest.Family family) {
		this.family = family;
	}

	/** A family's source fluid. */
	static TestFluid source(FluidTest.Family family) {
		return new Source(family);
	}

	/** A family's flowing fluid: up to 26.3 a fluid of its own. */
	static TestFluid flowing(FluidTest.Family family, TestFluid source) {
		return new Flowing(family);
	}

	/** Registers a family's fluids, after the block and the bucket are made. */
	static void register(FluidTest.Family family, TestFluid source, TestFluid flowing, String name) {
		Registry.register(BuiltInRegistries.FLUID, family.id, source);
		Registry.register(BuiltInRegistries.FLUID, Identifier.fromNamespaceAndPath("fabricated_testmod", name + "_flowing"), flowing);
	}

	@Override
	public Fluid getFlowing() {
		return family.flowing;
	}

	@Override
	public Fluid getSource() {
		return family.source;
	}

	@Override
	public Item getBucket() {
		return Items.AIR;
	}

	// Minecraft 1.21.2 changed the parameter to ServerLevel: each version overrides the one it declares.
	protected boolean canConvertToSource(ServerLevel level) {
		return false;
	}

	protected boolean canConvertToSource(Level level) {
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
	public boolean isSame(Fluid fluid) {
		return fluid == family.source || fluid == family.flowing;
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
	public boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid fluid, Direction direction) {
		return false;
	}

	@Override
	protected float getExplosionResistance() {
		return 100.0F;
	}

	static final class Source extends TestFluid {
		Source(FluidTest.Family family) {
			super(family);
		}

		@Override
		public int getAmount(FluidState state) {
			return 8;
		}

		@Override
		public boolean isSource(FluidState state) {
			return true;
		}
	}

	static final class Flowing extends TestFluid {
		Flowing(FluidTest.Family family) {
			super(family);
		}

		@Override
		protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
			super.createFluidStateDefinition(builder);
			builder.add(LEVEL);
		}

		@Override
		public int getAmount(FluidState state) {
			return state.getValue(LEVEL);
		}

		@Override
		public boolean isSource(FluidState state) {
			return false;
		}
	}
}
