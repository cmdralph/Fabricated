package absentmod.api;

/**
 * Compile-time stand-in for a class of an optional mod that isn't installed (Iris' {@code IrisProgram}); never packaged,
 * and in no game: the test mod's mixins name it in code that only runs with that mod (CORPUS-132).
 */
public class AbsentProgram {
	public static AbsentProgram basic = new AbsentProgram();
	public int uses;

	public static AbsentProgram named(String name) {
		return basic;
	}

	public String describe() {
		return "absent";
	}
}
