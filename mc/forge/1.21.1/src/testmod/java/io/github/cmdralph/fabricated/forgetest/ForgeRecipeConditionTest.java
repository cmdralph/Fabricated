package io.github.cmdralph.fabricated.forgetest;

import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import io.github.cmdralph.fabricated.testmod.TestCompat;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.common.crafting.conditions.ICondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditionType;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;

/**
 * The Forge 52 test mod's part for Fabric API's resource conditions in Forge 52's own recipe condition field
 * {@code forge:condition} (CI-8, with Fabric API), as Forge 43's and 47's test mods name one in {@code conditions}
 * (CORPUS-97). The test mod registers {@code fabricated-forge-testmod:enabled} (its {@code value}) as a Fabric resource
 * condition, and ships two recipes naming it: {@code condition_kept}, true, inside Forge's own {@code forge:and} after
 * {@code forge:mod_loaded} of the module, must load, and {@code condition_dropped}, false, alone, must not, with no
 * parsing error. The condition logs each answer it gives, and the first server tick looks both recipes up in the recipe
 * manager ({@link #check}).
 * <p>
 * It also ships three damage types, a data pack registry's entries, naming Fabric API's {@code fabric:registry_contains}
 * there: {@code condition_kept}, of an item the game has, must load, and neither {@code condition_dropped}, of one it
 * hasn't, nor {@code condition_negated}, the first's condition inside {@code forge:not}. And it checks that a parsed
 * Fabric condition is written back as it was read, and that where the registries of a read are of a kind Fabricated
 * doesn't know, the condition that needs them fails.
 */
public final class ForgeRecipeConditionTest {
	private ForgeRecipeConditionTest() {
	}

	/** From the main entrypoint, as a Fabric mod registers its resource conditions; only with Fabric API's module. */
	static void register() {
		ResourceConditions.register(Enabled.TYPE);
	}

	/**
	 * At the first server tick, with Fabric API: of the recipes and the damage types, those whose condition holds are
	 * loaded and the others aren't.
	 */
	public static void check(MinecraftServer server) {
		checkRecipes(server.getRecipeManager());
		checkRegistryEntries(server);
		checkWrittenBack();
		checkUnknownRegistries();
	}

	private static void checkRecipes(RecipeManager recipes) {
		boolean kept = recipes.byKey(ResourceLocation.fromNamespaceAndPath(ForgeTestMod.NAMESPACE, "condition_kept")).isPresent();
		boolean dropped = recipes.byKey(ResourceLocation.fromNamespaceAndPath(ForgeTestMod.NAMESPACE, "condition_dropped")).isPresent();
		if (kept && !dropped) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST recipe conditions OK");
		} else {
			ForgeTestMod.LOGGER.warn("FABRICATED-TEST recipe conditions: the true condition's recipe loaded {}, the false one's {}", kept, dropped);
		}
	}

	private static void checkRegistryEntries(MinecraftServer server) {
		var damageTypes = TestCompat.registry(server.registryAccess(), Registries.DAMAGE_TYPE);
		boolean kept = damageTypes.containsKey(ResourceLocation.fromNamespaceAndPath(ForgeTestMod.NAMESPACE, "condition_kept"));
		boolean dropped = damageTypes.containsKey(ResourceLocation.fromNamespaceAndPath(ForgeTestMod.NAMESPACE, "condition_dropped"));
		boolean negated = damageTypes.containsKey(ResourceLocation.fromNamespaceAndPath(ForgeTestMod.NAMESPACE, "condition_negated"));
		if (kept && !dropped && !negated) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST registry entry forge:condition OK");
		} else {
			ForgeTestMod.LOGGER.error("FABRICATED-TEST registry entry forge:condition FAILED: the true condition's entry loaded {}, the false one's {}, "
					+ "the negated true one's {}", kept, dropped, negated);
		}
	}

	private static void checkWrittenBack() {
		JsonElement read = JsonParser.parseString("{\"type\":\"forge:not\",\"value\":{\"type\":\"fabric:all_mods_loaded\",\"values\":[\"minecraft\"]}}");
		DataResult<JsonElement> written = ICondition.CODEC.parse(JsonOps.INSTANCE, read)
				.flatMap(condition -> ICondition.CODEC.encodeStart(JsonOps.INSTANCE, condition));
		if (written.result().filter(read::equals).isPresent()) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST forge:condition written back OK");
		} else {
			ForgeTestMod.LOGGER.error("FABRICATED-TEST forge:condition written back FAILED: {}", written);
		}
	}

	private static void checkUnknownRegistries() {
		RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, new RegistryOps.RegistryInfoLookup() {
			@Override
			public <T> Optional<RegistryOps.RegistryInfo<T>> lookup(ResourceKey<? extends Registry<? extends T>> key) {
				return Optional.empty();
			}
		});
		JsonElement read = JsonParser.parseString("{\"type\":\"fabric:registry_contains\",\"registry\":\"minecraft:item\",\"values\":[\"minecraft:dirt\"]}");
		if (!ICondition.CODEC.parse(ops, read).getOrThrow().test(ICondition.IContext.EMPTY, ops)) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST forge:condition without registries OK");
		} else {
			ForgeTestMod.LOGGER.error("FABRICATED-TEST forge:condition without registries FAILED: it held");
		}
	}

	private record Enabled(boolean value) implements ResourceCondition {
		static final MapCodec<Enabled> CODEC = Codec.BOOL.fieldOf("value").xmap(Enabled::new, Enabled::value);
		static final ResourceConditionType<Enabled> TYPE =
				ResourceConditionType.create(ResourceLocation.fromNamespaceAndPath(ForgeTestMod.NAMESPACE, "enabled"), CODEC);

		@Override
		public ResourceConditionType<?> getType() {
			return TYPE;
		}

		@Override
		public boolean test(HolderLookup.Provider registries) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST recipe condition asked: {}", value);
			return value;
		}
	}
}
