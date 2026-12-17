package io.github.cmdralph.fabricated.neoforge.registry;

import java.util.List;
import java.util.function.Consumer;

/**
 * Where a client takes the command argument types Fabric initializers register through another mod's
 * {@code fabric-command-api-v2} (PROVIDER-12). Fabric API 26.4 has no argument type registry of its own: a mod registers
 * its {@code SerializableArgument.Type} in the game's {@code COMMAND_ARGUMENT_TYPE} registry as it does any entry, in the
 * registries that are open for its initializer, so there is nothing a provider keeps that the game lacks.
 */
public final class ProviderArgumentTypes {
	private ProviderArgumentTypes() {
	}

	/**
	 * @param module   the provider's module id
	 * @param problems where a failure would go (the report)
	 * @return the ids registered: none
	 */
	public static List<String> registerLate(String module, Consumer<String> problems) {
		return List.of();
	}
}
