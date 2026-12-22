package io.github.cmdralph.fabricated.forgetest;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import io.github.cmdralph.fabricated.testmod.TestCompat;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraftforge.common.crafting.conditions.ICondition;

/**
 * The forge test mod's part for a Fabric resource condition named in Forge's condition field {@code forge:condition}
 * (with fabric-resource-conditions-api-v1): of each pair of data files, the server must have loaded the one whose
 * condition holds and not the one whose condition doesn't, wherever Forge reads the field: recipes, advancements, loot
 * tables and a data pack registry's entries (damage types). The conditions are Fabric API's
 * {@code fabric:registry_contains}, which asks the registries of the decode; a kept one stands beside Forge's own
 * {@code forge:mod_loaded} inside {@code forge:and}. It also checks that a parsed Fabric condition is written back as
 * it was read, and that one which needs registries fails where a file is read without any.
 */
public final class ForgeRecipeConditionTest {
	private ForgeRecipeConditionTest() {
	}

	public static void check(MinecraftServer server) {
		Identifier recipeKept = id("condition_kept");
		Identifier recipeDropped = id("condition_dropped");
		report("recipe conditions", server.getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, recipeKept)).isPresent(),
				server.getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, recipeDropped)).isPresent());
		Identifier kept = id("forge_condition_kept");
		Identifier dropped = id("forge_condition_dropped");
		report("advancement forge:condition", server.getAdvancements().get(kept) != null, server.getAdvancements().get(dropped) != null);
		report("loot table forge:condition", hasLootTable(server, kept), hasLootTable(server, dropped));
		var damageTypes = TestCompat.registry(server.registryAccess(), Registries.DAMAGE_TYPE);
		report("registry entry forge:condition", damageTypes.containsKey(kept), damageTypes.containsKey(dropped));
		checkWrittenBack();
		checkWithoutRegistries();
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

	private static void checkWithoutRegistries() {
		JsonElement read = JsonParser.parseString("{\"type\":\"fabric:registry_contains\",\"registry\":\"minecraft:item\",\"values\":[\"minecraft:dirt\"]}");
		if (!ICondition.CODEC.parse(JsonOps.INSTANCE, read).getOrThrow().test(ICondition.IContext.EMPTY, JsonOps.INSTANCE)) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST forge:condition without registries OK");
		} else {
			ForgeTestMod.LOGGER.error("FABRICATED-TEST forge:condition without registries FAILED: it held");
		}
	}

	private static boolean hasLootTable(MinecraftServer server, Identifier id) {
		return server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id)) != LootTable.EMPTY;
	}

	private static void report(String check, boolean kept, boolean dropped) {
		if (kept && !dropped) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST {} OK", check);
		} else {
			ForgeTestMod.LOGGER.error("FABRICATED-TEST {} FAILED: the true condition's entry loaded {}, the false one's {}", check, kept, dropped);
		}
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ForgeTestMod.NAMESPACE, path);
	}
}
