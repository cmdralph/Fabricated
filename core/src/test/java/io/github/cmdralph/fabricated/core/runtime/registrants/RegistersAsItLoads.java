package io.github.cmdralph.fabricated.core.runtime.registrants;

import io.github.cmdralph.fabricated.core.runtime.PlatformIdRegistrations;

/**
 * A class of another Fabric mod than the one whose entrypoint initializes it, which registers an entry of the platform's
 * as it is initialized, as the platform's hook records it (CORPUS-121).
 */
public final class RegistersAsItLoads {
	public static final boolean REGISTERED;

	static {
		PlatformIdRegistrations.registered("minecraft:loot_condition_type", "forge:loot_table_id", "forge");
		REGISTERED = true;
	}

	private RegistersAsItLoads() {
	}
}
