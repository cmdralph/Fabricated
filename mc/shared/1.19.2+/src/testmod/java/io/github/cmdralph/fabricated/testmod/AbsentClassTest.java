package io.github.cmdralph.fabricated.testmod;

import java.util.function.Supplier;

import absentmod.api.AbsentEffect;
import absentmod.api.AbsentTexture;
import net.fabricmc.loader.api.FabricLoader;

/**
 * CORPUS-132: mixins whose code names a class of an optional mod that isn't installed, behind a check that it is, as
 * Fabric mods use Iris' API. Fabric Loader's Mixin looks up no class but mixins as it merges a mixin's code, so the mixins
 * apply and the code never runs; SpongePowered's, which Forge runs, and Fabric's before 0.17.0, which NeoForge 1.21.1 and
 * 1.21.11 run, look up the class of every field and method the code names and stop the game on one they can't find.
 * {@code AbsentMembersMixin} names the class's fields and methods, in its handler, a lambda and a method of its own;
 * {@code AbsentDescriptorsMixin} has a nested class, for which Mixin looks up the types of descriptors too.
 * {@code AbsentFramesMixin} keeps an object of one, or of a class extending one, where another path keeps something else:
 * every platform's class writer looks the class up as it works out the frames of the classes Mixin makes.
 * {@code AbsentClientMixin} names a class of the client's, which a dedicated server lacks, on Fabric too. Each names
 * classes of its own, as one Fabricated has told Mixin of is known from then on.
 */
public final class AbsentClassTest {
	private AbsentClassTest() {
	}

	/** {@code AbsentMembersMixin}'s target; each a class of its own, so that failing to load it fails this check alone. */
	public static final class Members {
		private Members() {
		}

		static String hooked() {
			return "members";
		}
	}

	/** {@code AbsentDescriptorsMixin}'s target. */
	public static final class Descriptors {
		private Descriptors() {
		}

		static String hooked() {
			return "descriptors";
		}
	}

	/** {@code AbsentFramesMixin}'s target, whose own code keeps an object of such a class where another path keeps a string. */
	public static final class Frames {
		private Frames() {
		}

		static String hooked() {
			Object own = installed() ? AbsentTexture.basic : "frames";
			return own.toString();
		}
	}

	/** {@code AbsentClientMixin}'s target. */
	public static final class Client {
		private Client() {
		}

		static String hooked() {
			return "client";
		}
	}

	/** Used by {@code AbsentFramesMixin} where the other mod is installed: a class of this mod that extends one of its. */
	public static final class Extending extends AbsentEffect implements Supplier<String> {
		@Override
		public String get() {
			return describe();
		}
	}

	/** Another. */
	public static final class ExtendingToo extends AbsentEffect implements Supplier<String> {
		@Override
		public String get() {
			return describe();
		}
	}

	/** Whether the mod with the class the mixins name is installed: never. */
	public static boolean installed() {
		return FabricLoader.getInstance().isModLoaded("absentmod");
	}

	/** What a target's method gives, hooked, or how the target's class failed to load. */
	private static String hooked(Supplier<String> target) {
		try {
			return target.get();
		} catch (RuntimeException | Error e) { // Mixin's own failures are errors
			TestMod.LOGGER.error("A class whose mixin names an absent class didn't load", e);
			return e.toString();
		}
	}

	/** At the main entrypoint. */
	public static void check() {
		// Not method references, which would load the class here, outside the catch.
		String result = hooked(() -> Members.hooked()) + " " + hooked(() -> Descriptors.hooked()) + " " + hooked(() -> Frames.hooked())
				+ " " + hooked(() -> Client.hooked());
		boolean absent;
		try {
			Class.forName("absentmod.api.AbsentProgram", false, AbsentClassTest.class.getClassLoader());
			absent = false;
		} catch (ClassNotFoundException e) {
			absent = true;
		}
		// A mod telling by the class whether the other is installed must still find none.
		if (absent && "members+hook descriptors+hook frames+hook+nested client+hook".equals(result)) {
			TestMod.LOGGER.info("FABRICATED-TEST absent class OK");
		} else {
			TestMod.LOGGER.error("FABRICATED-TEST absent class FAILED: the hooks gave \"{}\", and the class is {}", result, absent ? "absent" : "there");
		}
	}
}
