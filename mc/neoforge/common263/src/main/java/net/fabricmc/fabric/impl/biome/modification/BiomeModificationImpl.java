/*
 * Copyright (c) 2016, 2017, 2018, 2019 FabricMC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.fabricmc.fabric.impl.biome.modification;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.neoforge.common.world.ModifiableBiomeInfo;

import net.fabricmc.fabric.api.biome.v1.BiomeModificationContext;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectionContext;
import net.fabricmc.fabric.api.biome.v1.ModificationPhase;
import net.fabricmc.fabric.api.biome.v1.data.BiomeModifier;
import net.fabricmc.fabric.api.biome.v1.data.BiomeModifiers;

/**
 * Upstream's list of biome modifiers, applied by NeoForge's biome modifiers instead of in {@code MinecraftServer}'s
 * constructor (Fabricated). NeoForge reads a biome's climate, attributes, effects and generation settings from its
 * modifiable biome info, captured when the biome was built, and keeps the biome's own fields private: upstream's way of
 * replacing them failed there ({@code IllegalAccessError} once a mod added a mob spawn on 26.3) and would change
 * nothing NeoForge reads. Fabricated's biome modifier ({@code FabricBiomeModifier}) calls {@link #modify} for each
 * biome and NeoForge phase, with NeoForge's builder of the biome's modified info. The modifiers data packs declare
 * ({@link BiomeModifiers#REGISTRY_KEY}) join the list as upstream's do, so each applies once, in its phase.
 */
public class BiomeModificationImpl {
	private static final Comparator<ModifierRecord> MODIFIER_ORDER_COMPARATOR = Comparator.<ModifierRecord>comparingInt(r -> r.phase.ordinal()).thenComparingInt(r -> r.order).thenComparing(r -> r.id);

	public static final BiomeModificationImpl INSTANCE = new BiomeModificationImpl();

	private final List<ModifierRecord> modifiers = new ArrayList<>();

	private BiomeModificationImpl() {
	}

	public void addModifier(Identifier id, ModificationPhase phase, Predicate<BiomeSelectionContext> selector, BiConsumer<BiomeSelectionContext, BiomeModificationContext> modifier) {
		Objects.requireNonNull(selector);
		Objects.requireNonNull(modifier);

		modifiers.add(new ModifierRecord(phase, id, selector, modifier));
	}

	public void addModifier(Identifier id, ModificationPhase phase, Predicate<BiomeSelectionContext> selector, Consumer<BiomeModificationContext> modifier) {
		Objects.requireNonNull(selector);
		Objects.requireNonNull(modifier);

		modifiers.add(new ModifierRecord(phase, id, selector, modifier));
	}

	/**
	 * This is currently not publicly exposed but likely useful for modpack support mods.
	 */
	void changeOrder(Identifier id, int order) {
		for (ModifierRecord modifierRecord : modifiers) {
			if (id.equals(modifierRecord.id)) {
				modifierRecord.setOrder(order);
			}
		}
	}

	/**
	 * The modifiers mods added in code and those their data packs declare ({@code fabric:biome_modifier}), in upstream's
	 * order. A data pack's are read from {@code registries} each time, as the registry belongs to the world being started.
	 */
	private List<ModifierRecord> getSortedModifiers(RegistryAccess registries) {
		List<ModifierRecord> combinedModifiers = new ArrayList<>(modifiers);

		for (Map.Entry<ResourceKey<BiomeModifier>, BiomeModifier> entry : registries.lookupOrThrow(BiomeModifiers.REGISTRY_KEY).entrySet()) {
			BiomeModifier modifier = entry.getValue();
			combinedModifiers.add(new ModifierRecord(modifier.getPhase(), entry.getKey().identifier(), modifier::matches, modifier::modify));
		}

		combinedModifiers.sort(MODIFIER_ORDER_COMPARATOR);
		return combinedModifiers;
	}

	/**
	 * Applies the modifiers of {@code phase} whose selector picks {@code biome}, in upstream's order, to NeoForge's
	 * builder of the biome's modified info. Selectors see the biome as it was built, as upstream's do: NeoForge's info
	 * becomes the modified one only once every phase ran.
	 */
	public void modify(RegistryAccess registries, Holder<Biome> biome, ModificationPhase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
		BiomeSelectionContext context = null;
		BiomeModificationContextImpl modificationContext = null;

		for (ModifierRecord modifier : getSortedModifiers(registries)) {
			if (modifier.phase != phase) continue;
			if (context == null) context = new BiomeSelectionContextImpl(registries, biome.unwrapKey().orElseThrow(), biome.value());
			if (!modifier.selector.test(context)) continue;
			if (modificationContext == null) modificationContext = new BiomeModificationContextImpl(registries, builder);
			modifier.apply(context, modificationContext);
		}
		if (modificationContext != null) modificationContext.finish();
	}

	private static class ModifierRecord {
		private final ModificationPhase phase;

		private final Identifier id;

		private final Predicate<BiomeSelectionContext> selector;

		private final BiConsumer<BiomeSelectionContext, BiomeModificationContext> contextSensitiveModifier;

		private final Consumer<BiomeModificationContext> modifier;

		// Whenever this is modified, the modifiers need to be resorted
		private int order;

		ModifierRecord(ModificationPhase phase, Identifier id, Predicate<BiomeSelectionContext> selector, Consumer<BiomeModificationContext> modifier) {
			this.phase = phase;
			this.id = id;
			this.selector = selector;
			this.modifier = modifier;
			this.contextSensitiveModifier = null;
		}

		ModifierRecord(ModificationPhase phase, Identifier id, Predicate<BiomeSelectionContext> selector, BiConsumer<BiomeSelectionContext, BiomeModificationContext> modifier) {
			this.phase = phase;
			this.id = id;
			this.selector = selector;
			this.contextSensitiveModifier = modifier;
			this.modifier = null;
		}

		@Override
		public String toString() {
			if (modifier != null) {
				return modifier.toString();
			} else {
				return contextSensitiveModifier.toString();
			}
		}

		public void apply(BiomeSelectionContext context, BiomeModificationContextImpl modificationContext) {
			if (contextSensitiveModifier != null) {
				contextSensitiveModifier.accept(context, modificationContext);
			} else {
				modifier.accept(modificationContext);
			}
		}

		public void setOrder(int order) {
			this.order = order;
		}
	}
}
