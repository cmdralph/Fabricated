package io.github.cmdralph.fabricated.neoforge.objectbuilder;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * Fabric's {@code alwaysUpdateVelocity} where vanilla's entity type builder has no flag of its own for it (up to 26.2): it
 * is NeoForge's {@code setShouldReceiveVelocityUpdates}, which backs {@code EntityType.trackDeltas()} there. 26.3 and later
 * have their own ({@link ObjectBuilderBridge}), 26.4 without NeoForge's method.
 */
final class VelocityCompat {
	private VelocityCompat() {
	}

	static <T extends Entity> EntityType.Builder<T> neoForgeFlag(EntityType.Builder<T> builder, boolean value) {
		return builder.setShouldReceiveVelocityUpdates(value);
	}
}
