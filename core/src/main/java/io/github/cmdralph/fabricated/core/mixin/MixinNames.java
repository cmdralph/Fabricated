package io.github.cmdralph.fabricated.core.mixin;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The annotations and names mixin pre-flight reads, shared by the checker ({@link MixinPreflight}) and the repairs
 * ({@link MixinRepairs}).
 */
final class MixinNames {
	private MixinNames() {
	}

	static final String PSEUDO = "Lorg/spongepowered/asm/mixin/Pseudo;";

	static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";

	static final String FINAL = "Lorg/spongepowered/asm/mixin/Final;";

	static final String MUTABLE = "Lorg/spongepowered/asm/mixin/Mutable;";

	static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";

	static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";

	static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";

	static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";

	static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";

	static final String COERCE = "Lorg/spongepowered/asm/mixin/injection/Coerce;";

	static final String LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";
	static final String SHARE = "Lcom/llamalad7/mixinextras/sugar/Share;";
	static final String CANCELLABLE = "Lcom/llamalad7/mixinextras/sugar/Cancellable;";

	static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";

	static final String INTRINSIC = "Lorg/spongepowered/asm/mixin/Intrinsic;";

	static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";

	static final String GROUP = "Lorg/spongepowered/asm/mixin/injection/Group;";

	static final String WRAP_OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";

	static final String WRAP_METHOD = "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;";

	static final Set<String> WRAP_WITH_CONDITION = Set.of("Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;",
			"Lcom/llamalad7/mixinextras/injector/WrapWithCondition;");

	static final String MODIFY_EXPRESSION_VALUE = "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;";

	static final String MODIFY_RETURN_VALUE = "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;";

	/** The receiver, among the values {@link CallRepairs#insertedArgument(ClassNode, String, String, String)} sees pushed. */
	static final int THIS = Integer.MIN_VALUE;

	/**
	 * Fabric Loader's own calls, which its launcher adds to the game where it runs mods' entrypoints, to the calls the
	 * platforms' builds make at that step, in the same method: Fabricated runs those entrypoints in the platform's mod
	 * loading. A game build makes one of them. Mods inject after them to run once every mod has initialized (owo-lib
	 * freezes its registries after the server's, HOOK-1): the dedicated server's {@code Main.main} loads mods with
	 * NeoForge's {@code ServerModLoader.load(boolean)} from 1.21.11, its {@code load()} on 1.21.1, and Forge's
	 * {@code load()} on every Forge version (HOOK-4).
	 */
	static final Map<String, List<String>> LOADER_HOOKS = Map.of(
			"Lnet/fabricmc/loader/impl/game/minecraft/Hooks;startServer(Ljava/io/File;Ljava/lang/Object;)V",
			List.of("Lnet/neoforged/neoforge/server/loading/ServerModLoader;load(Z)V", "Lnet/neoforged/neoforge/server/loading/ServerModLoader;load()V",
					"Lnet/minecraftforge/server/loading/ServerModLoader;load()V"));

	/** NeoForge's marker for the enums only its own enum extension system may extend. */
	static final String EXTENSIBLE_ENUM = "net/neoforged/fml/common/asm/enumextension/IExtensibleEnum";
	/** Forge's marker of an enum it makes extensible, whose enum extender writes its {@code create} factories (ENUM-8). */
	static final String FORGE_EXTENSIBLE_ENUM = "net/minecraftforge/common/IExtensibleEnum";

	static final String MODIFY_VARIABLE = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";

	static final String MODIFY_ARG = "Lorg/spongepowered/asm/mixin/injection/ModifyArg;";

	static final String MODIFY_ARGS = "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;";

	/** Mixin's argument bundle, the first parameter of a {@code @ModifyArgs} handler. */
	static final String ARGS = "Lorg/spongepowered/asm/mixin/injection/invoke/arg/Args;";

	/** The injectors whose {@code at} is one injection point in NeoForge 1.21.11's Mixin and an array in Fabric's. */
	static final Set<String> SINGLE_POINT_INJECTORS = Set.of(REDIRECT, MODIFY_VARIABLE, MODIFY_ARG, MODIFY_ARGS);

	static final String MODIFY_CONSTANT = "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;";

	/**
	 * The injectors whose handler takes the value it modifies and then the target's first parameters, as many as it
	 * declares, else Mixin refuses it whatever its {@code require} ({@code Injector.validateParams}).
	 */
	static final Set<String> VALUE_MODIFIERS = Set.of(MODIFY_RETURN_VALUE, MODIFY_EXPRESSION_VALUE, MODIFY_VARIABLE, MODIFY_CONSTANT);

	/**
	 * The injectors Mixin refuses with a handler that isn't static on a static target ({@code Injector.checkTargetModifiers},
	 * before they inject or at each point); MixinExtras' don't check.
	 */
	static final Set<String> STATIC_TARGET_CHECKED = Set.of(INJECT, MODIFY_CONSTANT, MODIFY_ARG, MODIFY_ARGS);

	static final String OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;";

	/** The name prefix javac gives the fields holding the local variables an anonymous or local class captures. */
	static final String CAPTURED_PREFIX = "val$";

	/**
	 * The prefixes of a method Fabricated's in-game mod adds to a game class for a field the platform gave another type
	 * or replaced, followed by the field's name: it gets or sets what vanilla's field holds as vanilla's type, and an
	 * {@code @Accessor} of the field invokes it instead ({@code MixinRepairs.retypedFieldBridge}, CORPUS-37, CORPUS-94).
	 */
	static final String BRIDGE_GETTER = "fabricated$get$";
	static final String BRIDGE_SETTER = "fabricated$set$";

	/** The mark of a bridge getter giving a stand-in for the platform's value ({@link StandInBridge}). */
	static final String STAND_IN_BRIDGE = "Lio/github/cmdralph/fabricated/core/mixin/StandInBridge;";

	/**
	 * The prefix of a method Fabricated's in-game mod adds to a game class for a method of it the platform gave other
	 * parameters, or the class declares as it loads where the platform only gave it one it passes on to its extensions'
	 * defaults ({@link InvokerBridge}), followed by the method's name: it takes vanilla's parameters and calls the
	 * platform's method with a value for each parameter vanilla's hasn't, and an {@code @Invoker} of vanilla's method
	 * invokes it instead ({@code MixinRepairs.changedMethodBridge}, LEAVE-5, LEAVE-6).
	 */
	static final String BRIDGE_INVOKER = "fabricated$invoke$";

	/**
	 * The prefixes of a seam Fabricated's in-game mod adds to a game class for a method of it the platform never calls
	 * (Forge 47's GUI overrides vanilla's HUD method), followed by that method's name, with its descriptor: Fabricated's
	 * code calls the start seam where the platform's override starts and the end seam where it returns, and Fabric mods'
	 * hooks at the method's start and end are pointed at them ({@code SkippedCode.seamRepairs}, HUD-4).
	 */
	static final String SEAM_START = "fabricated$start$";
	static final String SEAM_END = "fabricated$end$";
	/**
	 * The prefix of a seam Fabricated's in-game mod adds to a game class for a read of one of its fields that vanilla's
	 * constructor makes and the platform's doesn't, followed by the field's name, with the constructor's descriptor: it
	 * holds vanilla's locals there, as vanilla's types, and reads the field; Fabricated's code calls it where the
	 * platform's constructor has built what vanilla's had at the read, and Fabric mods' hooks at the read are pointed at
	 * it ({@code SkippedCode.readSeamRepairs}, HUD-7). Pre-flight reads its code, as Mixin merges it.
	 */
	static final String SEAM_READ = "fabricated$read$";
	/**
	 * Mixin's mark on a method a mixin merged, with that mixin's name and priority: Mixin lets an injector of another mixin
	 * inject there at a call or a field access only where that mixin's priority is higher ({@code Injector.findTargetNodes}).
	 */
	static final String MIXIN_MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
	/** The priority of a mixin that sets none, nor its config ({@code IMixinConfig.DEFAULT_PRIORITY}). */
	static final int DEFAULT_PRIORITY = 1000;

	/** javac's name for a lambda body: the enclosing method's name and the lambda's index in the class. */
	static final Pattern LAMBDA = Pattern.compile("lambda\\$(.+)\\$\\d+");

	static final String NEOFORGE_PACKAGE = "net/neoforged/";

	/**
	 * The packages of the platforms' own code (NeoForge's, Forge's): where their patches put the hooks a game call moves
	 * into, which pre-flight follows to the call (HOOK-2, HOOK-3). Each platform has only its own, so both are named.
	 */
	static final List<String> PLATFORM_PACKAGES = List.of(NEOFORGE_PACKAGE, "net/minecraftforge/");

	/** Whether a class (internal name) is the platform's own code: NeoForge's or Forge's ({@link #PLATFORM_PACKAGES}). */
	static boolean isPlatformCode(String internalName) {
		if (internalName == null) return false;
		for (String prefix : PLATFORM_PACKAGES) {
			if (internalName.startsWith(prefix)) return true;
		}
		return false;
	}

	static final String CALLBACK_INFO_RETURNABLE = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";
}
