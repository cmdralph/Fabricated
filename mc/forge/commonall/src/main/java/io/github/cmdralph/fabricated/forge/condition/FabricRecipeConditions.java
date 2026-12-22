package io.github.cmdralph.fabricated.forge.condition;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;

import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditionType;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import net.minecraftforge.common.crafting.conditions.ICondition;

/**
 * Fabric API's resource conditions where Forge 52 and 61 to 67 read a {@code forge:condition} (CI-8): of recipes,
 * advancements, loot tables and data pack registries' entries, as Forge 43 and 47 ask them in a recipe's
 * {@code conditions} (CORPUS-97). Forge decodes a condition by its {@code type} among its own condition codecs. To it a
 * type it has no codec of is false without a word in a JSON data loader's file ({@code ICondition.SAFE_CODEC}), so a
 * Fabric mod's recipe naming a Fabric condition there never loaded, and an error in a data pack registry's entry, which
 * fails the world's load (from Minecraft 26.3 recipes, advancements and loot tables are such entries too). Such a type is
 * now Fabric API's condition of that id, decoded and written back by that condition's codec and tested with the
 * registries the file is read with ({@code ConditionRegistries}, which each game version has its own of), also inside
 * Forge's {@code and}, {@code or} and {@code not}. A type neither knows stays false or an error, whose text now says why
 * each of the two didn't decode it.
 * <p>
 * Where another mod provides Fabric API's resource conditions module, this stands down with it: Forge's condition field
 * then asks none of its conditions.
 */
public final class FabricRecipeConditions {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");
	/** Fabric API's resource conditions module is installed. Its classes are only touched then. */
	private static final boolean ENABLED = FabricLoader.getInstance().isModLoaded("fabric-resource-conditions-api-v1");

	private FabricRecipeConditions() {
	}

	/** Forge's codec of the condition codecs by id, with Fabric API's conditions for the ids Forge doesn't know. */
	public static Codec<MapCodec<? extends ICondition>> withFabric(Codec<MapCodec<? extends ICondition>> forge) {
		if (!ENABLED) return forge;
		// Codec.withAlternative, which writes with the first codec alone, but a Fabric condition's codec under its own id
		return Codec.either(forge, Upstream.CODECS).xmap(either -> either.map(Function.identity(), Function.identity()),
				codec -> Upstream.IDS.containsKey(codec) ? Either.right(codec) : Either.left(codec));
	}

	/** Everything that names Fabric's resource conditions module: loaded only once {@link #ENABLED} is known to be true. */
	private static final class Upstream {
		/** The id of each codec made for a Fabric condition's type, which it is written back under. */
		static final Map<MapCodec<? extends ICondition>, Identifier> IDS = new ConcurrentHashMap<>();
		private static final Map<ResourceConditionType<?>, MapCodec<? extends ICondition>> BY_TYPE = new ConcurrentHashMap<>();
		/** The condition types already warned about, asked where no registries are known. */
		private static final Set<Identifier> WITHOUT_REGISTRIES = ConcurrentHashMap.newKeySet();
		static final Codec<MapCodec<? extends ICondition>> CODECS = Identifier.CODEC.flatXmap(Upstream::byId,
				codec -> DataResult.success(Upstream.IDS.get(codec)));

		private Upstream() {
		}

		private static DataResult<MapCodec<? extends ICondition>> byId(Identifier id) {
			ResourceConditionType<?> type = ResourceConditions.getConditionType(id);
			return type == null ? DataResult.error(() -> "Unknown resource condition: " + id) : DataResult.success(codec(type));
		}

		private static MapCodec<? extends ICondition> codec(ResourceConditionType<?> type) {
			return BY_TYPE.computeIfAbsent(type, added -> {
				MapCodec<? extends ICondition> codec = forge(added);
				IDS.put(codec, added.id());
				return codec;
			});
		}

		@SuppressWarnings("unchecked") // a condition of a type is of the class its codec reads and writes
		private static <T extends ResourceCondition> MapCodec<FabricCondition> forge(ResourceConditionType<T> type) {
			return type.codec().xmap(FabricCondition::new, condition -> (T) condition.condition());
		}

		/** A Fabric API condition as Forge tests one. */
		private record FabricCondition(ResourceCondition condition) implements ICondition {
			@Override
			public boolean test(IContext context, DynamicOps<?> ops) {
				var registries = ConditionRegistries.of(ops);
				if (registries == null && WITHOUT_REGISTRIES.add(condition.getType().id())) {
					LOGGER.warn("A forge:condition asks the Fabric resource condition {} where Fabricated knows no registries of the read: "
							+ "a condition that needs them fails", condition.getType().id());
				}
				return condition.test(registries);
			}

			@Override
			public MapCodec<? extends ICondition> codec() {
				return Upstream.codec(condition.getType());
			}
		}
	}
}
