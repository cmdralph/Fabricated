package io.github.cmdralph.fabricated.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * SEAM-8: {@link KeepsDefault#keepsMethodsNamed}, which the rewritten game class runs for a sound set's defaults, naming the
 * classes declaring the methods because the class can't tell which platform's interfaces its game has.
 */
class KeepsDefaultTest {
	private static final String BASE = Base.class.getName(), ABSENT = "net.minecraftforge.common.extensions.NotInThisGame";

	/** A platform's extension interface, whose defaults a class keeps or declares again. */
	public interface Base {
		default int first() {
			return 1;
		}

		default int second() {
			return 2;
		}
	}

	static class Plain implements Base {
	}

	static class Sized implements Base {
		@Override
		public int first() {
			return 3;
		}
	}

	private static boolean keeps(ClassValue<Object[]> known, Object object, String[] bases, String[] names) {
		Class<?>[][] params = new Class<?>[names.length][];
		for (int i = 0; i < names.length; i++) params[i] = new Class<?>[0];
		return KeepsDefault.keepsMethodsNamed(known, object, KeepsDefaultTest.class, bases, names, params);
	}

	@Test
	void aClassTheLoaderHasIsAskedAndADeclaredAgainMethodIsAnOverride() {
		assertFalse(keeps(newKnown(), new Sized(), new String[] {BASE}, new String[] {"first"}));
		assertTrue(keeps(newKnown(), new Plain(), new String[] {BASE}, new String[] {"second"}));
	}

	@Test
	void aClassTheLoaderHasNotIsTheOtherPlatformsAndItsMethodsCountAsKept() {
		// Both platforms' interfaces are named; the game has the first's only. The second's absence overrides nothing.
		assertTrue(keeps(newKnown(), new Plain(), new String[] {ABSENT, BASE}, new String[] {"first", "second"}));
		assertTrue(keeps(newKnown(), new Sized(), new String[] {ABSENT}, new String[] {"first"}));
		// The present interface's method still counts where the absent one is listed first.
		assertFalse(keeps(newKnown(), new Sized(), new String[] {ABSENT, BASE}, new String[] {"first", "first"}));
	}

	@Test
	void theClassKeepsOneAnswerForAllTheMethods() {
		ClassValue<Object[]> known = newKnown();
		assertFalse(keeps(known, new Sized(), new String[] {BASE}, new String[] {"first"}));
		// Asked again with other methods: the answer kept for the class is the one given.
		assertFalse(keeps(known, new Sized(), new String[] {BASE}, new String[] {"second"}));
	}

	private static ClassValue<Object[]> newKnown() {
		return new ClassValue<>() {
			@Override
			protected Object[] computeValue(Class<?> type) {
				return new Object[1];
			}
		};
	}
}
