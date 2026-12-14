package io.github.cmdralph.fabricated.neoforge.objectbuilder;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * Where {@link ObjectBuilderBridge} falls back to NeoForge's velocity flag on the entity type builder: 26.4 has only
 * vanilla's, which the bridge sets itself, and the flag it looks for being gone is a change to take note of, not to
 * ignore.
 */
final class VelocityCompat {
	private VelocityCompat() {
	}

	static <T extends Entity> EntityType.Builder<T> neoForgeFlag(EntityType.Builder<T> builder, boolean value) {
		throw new IllegalStateException("EntityType.Builder has no velocity flag Fabricated can set (alwaysUpdateVelocity: " + value + ")");
	}
}
