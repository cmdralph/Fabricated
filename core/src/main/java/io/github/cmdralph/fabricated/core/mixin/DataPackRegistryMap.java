package io.github.cmdralph.fabricated.core.mixin;

import java.util.Map;
import java.util.Objects;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Forge 43's map of the data pack registries kept where a Fabric mod's mixin replaces it (CORPUS-128). Forge 43 patches
 * the initializer of vanilla's {@code RegistryAccess} so the map it assigns to {@code REGISTRIES} is a view of Forge's own
 * ({@code DataPackRegistriesHooks.grabBuiltinRegistries}), into which Forge and Forge mods add their data pack registries
 * later ({@code addRegistryCodec}: {@code forge:biome_modifier}, {@code forge:structure_modifier}). BCLib 2.1's
 * {@code @ModifyArg} has the map built from a supplier of its own, which copies Forge's view into an immutable map with
 * its own registry added, as the class loads, so the copy misses what Forge adds later and the server stops making its
 * world ("Missing registry: ResourceKey[minecraft:root / forge:biome_modifier]").
 *
 * <p>Once {@code RegistryAccess}'s mixins have applied, {@link #transform} has the map its initializer assigns go through
 * the in-game mod's {@link #HELPER} first, which hands it to {@link #kept} with Forge's view and Forge's map. That is sound
 * because of when it acts and what it keeps:
 * <ul>
 * <li>Only Forge 43's {@code RegistryAccess} is changed: the class that calls {@code grabBuiltinRegistries}. Forge 47 and
 * later have no such map there, and {@link #transform} changes nothing in them.</li>
 * <li>Where the map assigned is Forge's view, no mod touched it, and it is assigned as it is.</li>
 * <li>Where it holds every entry of Forge's view as Forge's view holds it, a mod only added entries: those go into Forge's
 * map, and the field gets Forge's view. The field then holds what the mod's map held, and what Forge adds later too, as
 * vanilla's map holds every registry on Fabric.</li>
 * <li>Where it lacks one of Forge's entries or holds another value for it, a mod removed or replaced it, which keeping
 * Forge's view would undo: its map is assigned as it is, as before.</li>
 * </ul>
 */
public final class DataPackRegistryMap {
	/** The class whose initializer Forge 43 patches. */
	static final String REGISTRY_ACCESS = "net/minecraft/core/RegistryAccess";
	/** Forge 43's hook returning a view of its map, which the patched initializer calls. */
	static final String FORGE_HOOKS = "net/minecraftforge/registries/DataPackRegistriesHooks";
	/** The in-game mod's helper, which knows Forge's view and map, calling {@link #kept}. */
	static final String HELPER = "io/github/cmdralph/fabricated/forge/DataPackRegistries";
	static final String HELPER_METHOD = "kept";
	private static final String MAP = "Ljava/util/Map;";

	private DataPackRegistryMap() {
	}

	/**
	 * Has the map {@code RegistryAccess}'s initializer assigns to its static map field go through {@link #HELPER} first,
	 * in Forge 43's patched class only; whether it changed the class.
	 */
	public static boolean transform(ClassNode node) {
		if (!node.name.equals(REGISTRY_ACCESS) || !callsForgeHooks(node)) return false;
		boolean changed = false;
		for (MethodNode method : node.methods) {
			if (!method.name.equals("<clinit>")) continue;
			for (AbstractInsnNode insn : method.instructions.toArray()) {
				if (insn.getOpcode() != Opcodes.PUTSTATIC || !(insn instanceof FieldInsnNode field) || !field.owner.equals(node.name) || !field.desc.equals(MAP)) {
					continue;
				}
				AbstractInsnNode before = insn.getPrevious();
				if (before instanceof MethodInsnNode call && call.owner.equals(HELPER)) continue;
				method.instructions.insertBefore(insn, new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, HELPER_METHOD, "(" + MAP + ")" + MAP, false));
				changed = true;
			}
		}
		return changed;
	}

	private static boolean callsForgeHooks(ClassNode node) {
		for (MethodNode method : node.methods) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call && call.owner.equals(FORGE_HOOKS)) return true;
			}
		}
		return false;
	}

	/**
	 * The map the field gets ({@link DataPackRegistryMap}): {@code assigned} as it is where it is Forge's view, or where
	 * it lacks or replaced one of Forge's entries; else Forge's view, the entries only {@code assigned} has put into
	 * Forge's map.
	 *
	 * @param forgesView the view {@code grabBuiltinRegistries} returned, or null where it wasn't called
	 * @param forgesMap  the map it is a view of
	 */
	public static <K, V> Map<K, V> kept(Map<K, V> assigned, Map<K, V> forgesView, Map<K, V> forgesMap) {
		if (assigned == null || forgesView == null || assigned == forgesView) return assigned;
		for (Map.Entry<K, V> e : forgesView.entrySet()) {
			if (!assigned.containsKey(e.getKey()) || !Objects.equals(assigned.get(e.getKey()), e.getValue())) return assigned;
		}
		assigned.forEach(forgesMap::putIfAbsent);
		return forgesView;
	}
}
