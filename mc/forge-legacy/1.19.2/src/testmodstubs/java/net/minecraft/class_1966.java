package net.minecraft;

import java.util.Set;

/**
 * Vanilla 1.19.2's {@code BiomeSource}, in Intermediary's names, as a Fabric mod for 1.19.2 is compiled against it: the
 * test mod reads and replaces its possible biomes as FrozenLib does, a field Forge 43 replaced with a supplier of its
 * own, so the reads and the write must name vanilla's, which Forge's game this compiles against doesn't have
 * ({@code ForgePossibleBiomesTest}). Never packaged.
 */
public abstract class class_1966 {
	/** {@code possibleBiomes}, opened and made mutable as FrozenLib's access widener does. */
	public Set<?> field_20643;
}
