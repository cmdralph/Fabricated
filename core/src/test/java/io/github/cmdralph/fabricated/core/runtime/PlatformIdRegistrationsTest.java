package io.github.cmdralph.fabricated.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The platform's own entries registered as Fabric mods' entrypoints run, for the failure as the platform registers them again (CORPUS-121). */
class PlatformIdRegistrationsTest {
	@AfterEach
	void forget() {
		PlatformIdRegistrations.clear();
	}

	@Test
	void onlyWhatIsRegisteredInThePlatformsNamespaceAsAnEntrypointRunsIsRecordedTheFirstForEach() {
		PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
		assertNull(PlatformIdRegistrations.registrant("minecraft:loot_condition_type", "forge:loot_table_id"), "no entrypoint running: the platform's own");
		PlatformIdRegistrations.running("create", "main");
		PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
		PlatformIdRegistrations.registered("minecraft:block", "create:cogwheel", "forge");
		PlatformIdRegistrations.running("other", "client");
		PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
		PlatformIdRegistrations.running(null, null);
		PlatformIdRegistrations.Registration first = PlatformIdRegistrations.registrant("minecraft:loot_condition_type", "forge:loot_table_id");
		assertEquals("create", first.modId());
		assertEquals("main", first.entrypoint());
		assertNull(PlatformIdRegistrations.registrant("minecraft:block", "create:cogwheel"), "the mod's own namespace");
		assertNull(PlatformIdRegistrations.registrant("minecraft:item", "forge:loot_table_id"), "another registry");
	}

	/** The frames start at the recorder's caller, the platform's hook, without the recorder's own, and are bounded. */
	@Test
	void theFramesStartAtTheRecordersCaller() {
		PlatformIdRegistrations.running("create", "main");
		PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
		PlatformIdRegistrations.Registration r = PlatformIdRegistrations.registrant("minecraft:loot_condition_type", "forge:loot_table_id");
		StackTraceElement top = r.frames().get(0);
		assertEquals(PlatformIdRegistrationsTest.class.getName() + ".theFramesStartAtTheRecordersCaller", top.getClassName() + "." + top.getMethodName());
		assertTrue(r.frames().size() <= PlatformIdRegistrations.MAX_FRAMES, "JUnit's frames below, without a runner to stop at");
	}
}
