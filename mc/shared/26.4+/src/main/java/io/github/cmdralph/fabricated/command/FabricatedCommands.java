package io.github.cmdralph.fabricated.command;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import io.github.cmdralph.fabricated.core.config.FabricatedConfig;
import io.github.cmdralph.fabricated.core.json.JsonException;
import io.github.cmdralph.fabricated.core.report.Report;
import io.github.cmdralph.fabricated.loader.FabricatedState;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/**
 * {@code /fabricated}: prints a summary of Fabric mod loading. {@code /fabricated disabled} lists the Fabric mods that
 * didn't load, with why; {@code /fabricated why <mod>} tells one mod's outcome and what to do about it;
 * {@code /fabricated disable <mod>} and {@code enable <mod>} change {@code config/fabricated.json} for the next launch;
 * {@code /fabricated report} rewrites {@code logs/fabric-bridge-report.txt}. On a server all but the summary are limited
 * to the console, so players can't write files on the host or read its file names. Every platform's in-game mod
 * registers it, on its server's and its client's command events.
 *
 * <p>This is the version for Minecraft 26.4, whose server turns the dispatcher's tree into the one it sends to players
 * as it builds the commands, and takes only what that conversion knows: arguments and suggestions the game itself names,
 * and requirements that are permission checks. A requirement can't tell the console from a player, so on a server the
 * subcommands need the owner permission, which a player may have, and refuse a player when they run.
 */
public final class FabricatedCommands {
	/** The most mods {@code /fabricated disabled} lists in chat; the report has them all. */
	private static final int MAX_LISTED = 20;

	private FabricatedCommands() {
	}

	/**
	 * @param clientSide whether the dispatcher is the client's own, whose commands only its player runs
	 */
	public static void register(CommandDispatcher<CommandSourceStack> dispatcher, FabricatedState state, boolean clientSide) {
		dispatcher.register(Commands.literal("fabricated")
				.executes(context -> {
					CommandFeedback.success(context.getSource(), () -> summary(state));
					return 1;
				})
				.then(restricted(Commands.literal("disabled"), clientSide)
						.executes(consoleOnly(context -> {
							List<Report.ModRow> rows = state.report().mods().stream()
									.filter(r -> r.status() == Report.Status.DISABLED || r.status() == Report.Status.REJECTED).toList();
							if (rows.isEmpty()) CommandFeedback.success(context.getSource(), () -> "No Fabric mod was left out.");
							for (Report.ModRow row : rows.subList(0, Math.min(rows.size(), MAX_LISTED))) {
								String line = row.id() + (row.version().isEmpty() ? "" : " " + row.version()) + ": " + row.detail();
								CommandFeedback.success(context.getSource(), () -> line);
							}
							if (rows.size() > MAX_LISTED) {
								CommandFeedback.success(context.getSource(), () -> "... and " + (rows.size() - MAX_LISTED) + " more: see logs/" + Report.FILE_NAME);
							}
							return rows.size();
						}, clientSide)))
				.then(restricted(Commands.literal("why"), clientSide)
						.then(modArgument(state).executes(consoleOnly(context -> {
							String id = StringArgument.getString(context, "mod");
							List<Report.ModRow> rows = state.report().mods().stream().filter(r -> r.id().equals(id)).toList();
							if (rows.isEmpty()) context.getSource().sendFailure(Component.literal("No Fabric mod " + id + " was found."));
							for (Report.ModRow row : rows) CommandFeedback.success(context.getSource(), () -> why(row));
							return rows.size();
						}, clientSide))))
				.then(toggle("disable", true, state, clientSide))
				.then(toggle("enable", false, state, clientSide))
				.then(restricted(Commands.literal("report"), clientSide)
						.executes(consoleOnly(context -> {
							state.writeReport();
							CommandFeedback.success(context.getSource(), () -> "Wrote logs/" + Report.FILE_NAME);
							return 1;
						}, clientSide))));
	}

	/** The owner permission on a server, which the console has; the client's own commands are the player's. */
	private static <B extends ArgumentBuilder<CommandSourceStack, B>> B restricted(B builder, boolean clientSide) {
		return clientSide ? builder : builder.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_OWNERS));
	}

	/** {@code command}, refusing a player on a server: the owner permission a player may have doesn't make them the console. */
	private static Command<CommandSourceStack> consoleOnly(Command<CommandSourceStack> command, boolean clientSide) {
		if (clientSide) return command;
		return context -> {
			if (context.getSource().getPlayer() != null) {
				context.getSource().sendFailure(Component.literal("Only the server console may run this."));
				return 0;
			}
			return command.run(context);
		};
	}

	/** A Fabric mod id, completed from the mods in the report (any id is accepted: one may be added next launch). */
	private static RequiredArgumentBuilder<CommandSourceStack, String> modArgument(FabricatedState state) {
		return Commands.argument("mod", StringArgument.word()).suggests(new ModIds(state).toBrigadier());
	}

	/**
	 * The ids of the Fabric mods in the report. Server-only as the game names it, though the client's own command tree
	 * asks it as well (its player has no server), so it takes none.
	 */
	private record ModIds(FabricatedState state) implements ServerOnlyCustomSuggestion {
		@Override
		public CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder) {
			Stream<String> ids = state.report().mods().stream().map(Report.ModRow::id).distinct();
			return SuggestionContext.suggest(ids, builder);
		}

		@Override
		public CompletableFuture<Suggestions> generate(MinecraftServer server, CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder) {
			return generate(context, builder);
		}
	}

	/** {@code disable <mod>} or {@code enable <mod>}: the mod's entry in the config file, for the next launch. */
	private static LiteralArgumentBuilder<CommandSourceStack> toggle(String name, boolean disabled, FabricatedState state, boolean clientSide) {
		return restricted(Commands.literal(name), clientSide).then(modArgument(state).executes(consoleOnly(context -> {
			String id = StringArgument.getString(context, "mod");
			try {
				FabricatedConfig.setModDisabled(state.runtime().getConfigDir(), id, disabled);
			} catch (IOException | JsonException e) {
				context.getSource().sendFailure(Component.literal("Could not change config/" + FabricatedConfig.FILE_NAME + ": " + e.getMessage()));
				return 0;
			}
			CommandFeedback.success(context.getSource(), () -> "Fabric mod " + id + " will be " + (disabled ? "disabled" : "enabled")
					+ " from the next launch (config/" + FabricatedConfig.FILE_NAME + ").");
			return 1;
		}, clientSide)));
	}

	/** One mod's outcome, why, and what to do about it. */
	private static String why(Report.ModRow row) {
		String outcome = switch (row.status()) {
			case LOADED -> "loaded";
			case DISABLED -> "disabled";
			case REJECTED -> "rejected";
			case PROVIDED_NATIVELY -> "provided by Fabricated";
			case PROVIDED_BY_MOD -> "provided by " + row.source();
			case SKIPPED -> "skipped";
		};
		return row.id() + (row.version().isEmpty() ? "" : " " + row.version()) + ": " + outcome
				+ (row.detail().isEmpty() ? "" : ". " + row.detail())
				+ (row.suggestion().isEmpty() ? "" : " Fix: " + row.suggestion());
	}

	private static String summary(FabricatedState state) {
		Report report = state.report();
		return "Fabricated: " + report.count(Report.Status.LOADED) + " Fabric mod(s) loaded, "
				+ report.count(Report.Status.DISABLED) + " disabled, " + report.count(Report.Status.REJECTED) + " rejected, "
				+ report.count(Report.Status.PROVIDED_NATIVELY) + " Fabric API module(s) provided natively, "
				+ report.count(Report.Status.PROVIDED_BY_MOD) + " by other mods. "
				+ "Details: logs/" + Report.FILE_NAME;
	}
}
