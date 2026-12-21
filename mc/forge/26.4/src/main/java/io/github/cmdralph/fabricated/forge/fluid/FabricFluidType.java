package io.github.cmdralph.fabricated.forge.fluid;

import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;

import net.fabricmc.fabric.api.block.v1.fluid.FabricFluid;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.SoundAction;
import net.minecraftforge.common.SoundActions;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidType;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegistryManager;

/**
 * The Forge fluid type of a Fabric mod's fluid. Forge asks every fluid for its type (to move entities in it, to let it
 * meet lava, to name it in a tank) and throws for a mod's fluid without one ("Mod fluids must override getFluidType"),
 * which every Fabric fluid is. Each fluid gets one, registered under its id: on Minecraft 26.4 a fluid is one object
 * for its source and flowing states alike.
 *
 * <p>Everything is read from Fabric's side when asked: the name, light, temperature, viscosity and bucket sounds from
 * Fabric's attributes ({@link FabricFluidAttributes}), how far a fall is broken from the fluid's own multiplier, as
 * vanilla reads it, how entities behave from the fluid's tags, as vanilla does, and Fabric API's block module, which
 * has the fluid say it ({@link FabricFluid}) where Forge's hooks stand in for the checks that module's mixins make:
 * whether an entity drowns in the fluid (and so is thrown off a vehicle that dismounts under water), a boat floats on
 * it, and how an item moves in it. A fluid tagged {@code minecraft:water} is water to entities (they drown, float boats
 * and put out fires in it, and it pushes them), but they swim in it only if it is also in {@code minecraft:swimmable},
 * as on Fabric. A fluid that is not moves an entity as Fabric API's mixin moves it, which Forge reaches the same way
 * vanilla does (through lava's travel), so entities do not move through it as through air (as they did up to 26.3).
 */
public final class FabricFluidType extends FluidType {
	/** The type of each Fabric fluid. */
	private static final Map<Fluid, FabricFluidType> TYPES = new ConcurrentHashMap<>();

	private final Fluid fluid;

	private FabricFluidType(Fluid fluid) {
		// Vanilla's path types for whatever the fluid's tags make it; the rest is asked below.
		super(Properties.create().pathType(null).adjacentPathType(null));
		this.fluid = fluid;
	}

	/**
	 * Registers a type for each Fabric fluid registered by then, once the Fabric mods' main initializers have run (in
	 * another registry's event): Forge's fluid type registry is opened for it if it isn't already.
	 */
	public static void registerAll() {
		ForgeRegistry<FluidType> registry = RegistryManager.ACTIVE.getRegistry(ForgeRegistries.Keys.FLUID_TYPES);
		boolean locked = registry.isLocked();
		if (locked) registry.unfreeze();
		try {
			for (Fluid fluid : BuiltInRegistries.FLUID) {
				if (!needsType(fluid)) continue;
				FabricFluidType type = of(fluid);
				if (!registry.containsValue(type)) registry.register(BuiltInRegistries.FLUID.getKey(fluid), type);
			}
		} finally {
			if (locked) registry.freeze();
		}
	}

	/**
	 * The type of a fluid whose class doesn't name one (Forge asks vanilla's types for such a fluid, see
	 * {@code FluidTypeMixin}), or null for vanilla's and Forge's own fluids.
	 */
	public static @Nullable FabricFluidType forFluid(Fluid fluid) {
		FabricFluidType type = TYPES.get(fluid);
		if (type != null || !needsType(fluid)) return type;
		return of(fluid);
	}

	private static FabricFluidType of(Fluid fluid) {
		return TYPES.computeIfAbsent(fluid, FabricFluidType::new);
	}

	/**
	 * A fluid outside vanilla and Forge whose class doesn't override {@code getFluidType}. Vanilla's are told by
	 * identity, as Forge does, so a Fabric fluid asked before it is registered (its key is still the default) gets one.
	 */
	private static boolean needsType(Fluid fluid) {
		if (fluid == Fluids.EMPTY || fluid == Fluids.WATER || fluid == Fluids.LAVA) return false;
		if (BuiltInRegistries.FLUID.getKey(fluid).getNamespace().equals("forge")) return false; // its milk
		try {
			return fluid.getClass().getMethod("getFluidType").getDeclaringClass() == Fluid.class;
		} catch (NoSuchMethodException e) {
			throw new IllegalStateException("Forge's Fluid.getFluidType is missing", e);
		}
	}

	/** The fluid this is the type of. */
	public Fluid fluid() {
		return fluid;
	}

	private boolean water() {
		return fluid.defaultFluidState().is(FluidTags.WATER);
	}

	@Override
	public Component getDescription() {
		return FabricFluidAttributes.name(fluid);
	}

	@Override
	public Component getDescription(FluidStack stack) {
		return getDescription();
	}

	/** The key of the name Fabric's default attributes give the fluid: its block's, or one made from its id without one. */
	@Override
	public String getDescriptionId() {
		Block block = FabricFluidAttributes.block(fluid);
		return block == Blocks.AIR ? Util.makeDescriptionId("block", BuiltInRegistries.FLUID.getKey(fluid)) : block.getDescriptionId();
	}

	@Override
	public String getDescriptionId(FluidStack stack) {
		return getDescriptionId();
	}

	@Override
	public int getLightLevel() {
		return FabricFluidAttributes.luminance(fluid);
	}

	@Override
	public int getDensity() {
		return FabricFluidAttributes.lighterThanAir(fluid) ? -1000 : 1000;
	}

	@Override
	public int getTemperature() {
		return FabricFluidAttributes.temperature(fluid);
	}

	@Override
	public int getViscosity() {
		return FabricFluidAttributes.viscosity(fluid);
	}

	@Override
	public @Nullable SoundEvent getSound(SoundAction action) {
		if (action == SoundActions.BUCKET_FILL) return FabricFluidAttributes.fillSound(fluid);
		if (action == SoundActions.BUCKET_EMPTY) return FabricFluidAttributes.emptySound(fluid);
		return super.getSound(action);
	}

	@Override
	public boolean canPushEntity(Entity entity) {
		return water();
	}

	/**
	 * Never: Forge's {@code isInSwimmableLiquid} asks the {@code minecraft:swimmable} tag itself, as vanilla does and as
	 * Fabric's fluids are swum in, so a fluid in that tag is swum in without this. Answering for the water tag would make
	 * a fluid that is only tagged water swimmable to the rest of Forge's checks (keeping a swim going, sprint-swimming,
	 * swim sounds, starting to sprint while crouched), where Fabric's is not.
	 */
	@Override
	public boolean canSwim(Entity entity) {
		return false;
	}

	/**
	 * Whether the entity drowns with its eyes in the fluid: one that can't breathe under water, in a fluid Fabric's says
	 * drowns (a water fluid always does, and a mod can make another drown, too). Forge asks {@code canBreatheUnderwater}
	 * itself only for its own water, as vanilla does for the water tag, and upstream widens only the eye test:
	 * guardians, turtles and the undead keep their air in any fluid, as they do in water. Forge's air code leaves the
	 * water breathing effect and creative players to itself.
	 */
	@Override
	@SuppressWarnings("deprecation")
	public boolean canDrownIn(LivingEntity entity) {
		return !entity.canBreatheUnderwater() && drowns(entity);
	}

	/** Fabric's answer to whether the fluid drowns the entity, before its own breathing is asked. */
	private boolean drowns(LivingEntity entity) {
		return Module.INSTALLED ? Upstream.canDrownIn(fluid, entity) : water();
	}

	/**
	 * Whether the rider stays on the vehicle with its eyes in the fluid. Vanilla throws it off a vehicle that dismounts
	 * under water ({@code dismountsUnderwater}) in the branch of {@code LivingEntity.baseTick} that its eye test in the
	 * water tag opens, which upstream widens to a fluid that drowns the rider (breathing or not): Forge asks the type, and
	 * answers for its own water only, as vanilla does.
	 */
	@Override
	public boolean canRideVehicleUnder(Entity vehicle, Entity rider) {
		return !(rider instanceof LivingEntity living && drowns(living)) || ForgeMod.WATER_TYPE.get().canRideVehicleUnder(vehicle, rider);
	}

	@Override
	public boolean canExtinguish(Entity entity) {
		return water();
	}

	@Override
	public boolean canExtinguish(FluidState state, BlockGetter getter, BlockPos pos) {
		return water();
	}

	@Override
	public boolean canHydrate(Entity entity) {
		return water();
	}

	@Override
	public boolean canHydrate(FluidStack stack) {
		return water();
	}

	@Override
	public boolean canHydrate(FluidState state, BlockGetter getter, BlockPos pos, BlockState source, BlockPos sourcePos) {
		return water();
	}

	/** Whether Fabric's fluid says so (a water fluid always does, and a mod can make a boat float on another). */
	@Override
	public boolean supportsBoating(AbstractBoat boat) {
		return Module.INSTALLED ? Upstream.supportsBoating(fluid, boat) : water();
	}

	/** The fluid's own multiplier, as vanilla's check reads it (0 where none is given, as for water), where Forge asks the type. */
	@Override
	public float getFallDistanceModifier(Entity entity) {
		return fluid.getFallDistanceMultiplier();
	}

	/**
	 * Where an item moves in the fluid in place of falling: the multiplier Fabric's fluid gives, as its block module's
	 * mixin applies it; an item falls through a fluid that gives none, as through air, whatever its tags: on 26.4
	 * vanilla's water and lava movement is for those two fluids (Forge's own types), not for a fluid tagged so. Forge
	 * calls this for the fluid in which the item is deepest, where vanilla's check goes through every fluid it is in and
	 * takes the least multiplier.
	 */
	@Override
	public void setItemMovement(ItemEntity entity) {
		OptionalDouble multiplier = Module.INSTALLED ? Upstream.itemMultiplier(fluid, entity) : OptionalDouble.empty();
		if (multiplier.isPresent()) {
			// ItemEntity's private setFluidMovement.
			Vec3 movement = entity.getDeltaMovement();
			double factor = multiplier.getAsDouble();
			entity.setDeltaMovement(movement.x * factor, movement.y + (movement.y < 0.06F ? 5.0E-4F : 0.0F), movement.z * factor);
		} else {
			double gravity = entity.getGravity();
			if (gravity != 0.0) entity.addDeltaMovement(0.0, -gravity, 0.0);
		}
	}

	/**
	 * Whether Fabric API's block module is installed, read when first asked, as Forge asks for the type of every fluid
	 * (and so loads this class) whether or not a Fabric mod is there.
	 */
	private static final class Module {
		static final boolean INSTALLED = FabricLoader.getInstance().isModLoaded("fabric-block-api-v1");

		private Module() {
		}
	}

	/** Everything that names Fabric API's block module: loaded only once it is known to be installed. */
	private static final class Upstream {
		private Upstream() {
		}

		static boolean canDrownIn(Fluid fluid, LivingEntity entity) {
			return fluid instanceof FabricFluid fabric ? fabric.canEntityDrownInFluid(entity) : fluid.defaultFluidState().is(FluidTags.WATER);
		}

		static boolean supportsBoating(Fluid fluid, AbstractBoat boat) {
			return fluid instanceof FabricFluid fabric ? fabric.canSupportBoats(boat) : fluid.defaultFluidState().is(FluidTags.WATER);
		}

		static OptionalDouble itemMultiplier(Fluid fluid, ItemEntity item) {
			return fluid instanceof FabricFluid fabric ? fabric.getItemEntityMovementMultiplier(item) : OptionalDouble.empty();
		}
	}
}
