package io.github.cmdralph.fabricated.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The platform's own entries Fabric mods' entrypoints register, for the failure as the platform registers them again (CORPUS-121). */
class PlatformIdRegistrationsTest {
	@AfterEach
	void forget() {
		PlatformIdRegistrations.clear();
	}

	@Test
	void onlyWhatAFabricModsEntrypointRegistersInThePlatformsNamespaceIsRecordedTheFirstModForEach() {
		PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
		assertNull(PlatformIdRegistrations.registrant("minecraft:loot_condition_type", "forge:loot_table_id"), "no entrypoint running: the platform's own");
		PlatformIdRegistrations.running("create");
		PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
		PlatformIdRegistrations.registered("minecraft:block", "create:cogwheel", "forge");
		PlatformIdRegistrations.running("other");
		PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
		PlatformIdRegistrations.running(null);
		assertEquals("create", PlatformIdRegistrations.registrant("minecraft:loot_condition_type", "forge:loot_table_id"));
		assertNull(PlatformIdRegistrations.registrant("minecraft:block", "create:cogwheel"), "the mod's own namespace");
		assertNull(PlatformIdRegistrations.registrant("minecraft:item", "forge:loot_table_id"), "another registry");
	}
}
