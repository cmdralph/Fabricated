package io.github.cmdralph.fabricated.forgetest;

import io.github.cmdralph.fabricated.forgetest.mixin.ParticleEngineProvidersAccessor;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * The particle engine's providers by their type's raw id through a mixin's {@code @Shadow} of vanilla's field, as
 * Friends and Foes' mixin puts its particles' providers there, where Forge 43 and 47 keep them by the type's id:
 * pre-flight points the mixin's reads of the shadow at the in-game mod's bridge (CORPUS-123), so the mixin applies,
 * reads the flame's provider and puts one into Forge's map, which the accessor's view of it then gives.
 */
@Environment(EnvType.CLIENT)
public final class ForgeParticleShadowClient {
	/** What {@code mixin/ParticleEngineProvidersShadowMixin} adds to the particle engine. */
	public interface Providers {
		ParticleProvider<?> fabricatedForgeTest$provider(int rawId);

		void fabricatedForgeTest$putProvider(int rawId, ParticleProvider<?> provider);
	}

	private ForgeParticleShadowClient() {
	}

	/** After the first tick of the client's integrated server, when the particle engine has its providers. */
	public static void check() {
		Object engine = Minecraft.getInstance().particleEngine;
		Int2ObjectMap<Object> byRawId = ((ParticleEngineProvidersAccessor) engine).fabricatedtest$providers();
		int flame = BuiltInRegistries.PARTICLE_TYPE.getId(ParticleTypes.FLAME);
		Providers shadow = (Providers) engine;
		ParticleProvider<?> provider = shadow.fabricatedForgeTest$provider(flame);
		ParticleProvider<SimpleParticleType> stand = (type, level, x, y, z, dx, dy, dz) -> null;
		shadow.fabricatedForgeTest$putProvider(flame, stand);
		boolean written = byRawId.get(flame) == stand;
		shadow.fabricatedForgeTest$putProvider(flame, provider);
		if (provider != null && provider == byRawId.get(flame) && written) {
			ForgeTestMod.LOGGER.info("FABRICATED-TEST particle providers through a shadow OK");
		} else {
			ForgeTestMod.LOGGER.error("FABRICATED-TEST particle providers through a shadow FAILED: the shadow read {} for the flame's raw id {}, and its"
					+ " write reached Forge's map: {}", provider, flame, written);
		}
	}
}
