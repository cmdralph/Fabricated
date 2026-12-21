package net.fabricmc.fabric.impl.client.keymapping;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;

/**
 * Which key mappings a key's press or release reaches ({@code fabric-key-mapping-api-v1}, on Forge 66 and 67). Forge
 * picks the key mappings of a key in {@code KeyMappingLookup.getAll}, from the mappings' own conflict contexts and
 * modifiers, and takes the ones with a modifier only if any is active; the lookup asks this class about each mapping,
 * so a mapping whose Fabric context is not active is not one of the candidates a plain mapping stands behind. A
 * mapping without a Fabric context always takes the input (Forge's own conflict context still applies to it, as
 * before). A release reaches every mapping, so none stays held once its context goes inactive.
 *
 * <p>The game handles input on the render thread alone, which is why the state here is not guarded.
 */
public final class KeyMappingDispatch {
	/** Which of the key mappings an input is for: the key mapping API hands input from screens to one kind at a time. */
	private enum Scope {
		ALL, WITHOUT_CONTEXT, WITH_CONTEXT
	}

	private static Scope scope = Scope.ALL;
	private static boolean releasing;

	private KeyMappingDispatch() {
	}

	/** Whether the mapping may be given the input being dispatched. */
	public static boolean accepts(KeyMapping mapping) {
		KeyMappingContext context = ((KeyMappingExtensions) mapping).fabric_getContext();
		if (scope == Scope.WITHOUT_CONTEXT && context != null) return false;
		if (scope == Scope.WITH_CONTEXT && context == null) return false;
		return releasing || context == null || context.isActive(Minecraft.getInstance());
	}

	/** Whether the mapping has no context or its context is active now. */
	public static boolean isActive(KeyMapping mapping) {
		KeyMappingContext context = ((KeyMappingExtensions) mapping).fabric_getContext();
		return context == null || context.isActive(Minecraft.getInstance());
	}

	/** Marks the input being dispatched as a release (or not); returns what it was, to be set again after it. */
	public static boolean setReleasing(boolean releasing) {
		boolean previous = KeyMappingDispatch.releasing;
		KeyMappingDispatch.releasing = releasing;
		return previous;
	}

	/** Runs the input for the key mappings that have no context. */
	public static void withoutContext(Runnable input) {
		run(Scope.WITHOUT_CONTEXT, input);
	}

	/** Runs the input for the key mappings that have a context. */
	public static void withContext(Runnable input) {
		run(Scope.WITH_CONTEXT, input);
	}

	private static void run(Scope inputScope, Runnable input) {
		Scope previous = scope;
		scope = inputScope;
		try {
			input.run();
		} finally {
			scope = previous;
		}
	}
}
