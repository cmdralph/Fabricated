package io.github.cmdralph.fabricated.core.mixin;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricated.core.bytecode.Annotations;

/**
 * The vanilla methods Fabricated's own mixins restore where the platform removed them ({@link RestoredFields}), opened
 * once Mixin has merged them into the game's class, as an access widener's {@code accessible} opens vanilla's on Fabric
 * (CORPUS-117). Mixin refuses a mixin's static method that isn't private, while Fabric mods call these methods from
 * their own classes where an access widener opens vanilla's for them: Fabric API 0.77's transitive one opens
 * {@code ItemProperties}' overloads taking a clamped property function, which Forge 43 replaced, for every mod, and
 * Create, Tech Reborn and Moonlight, among others, register their item properties through them. A restored method
 * exists for Fabric mods to reach: each is made public, and a private instance one final too, as Fabric's widener makes
 * it, so no subclass's method of that name overrides it. Fabricated's Mixin extension calls {@link #open} as Mixin
 * finishes a class.
 */
public final class RestoredMethods {
	/** The package a merged method's mixin is in when it is one of Fabricated's own. */
	private static final String FABRICATED = "io.github.cmdralph.fabricated.";

	private RestoredMethods() {
	}

	/**
	 * Opens the restored methods Mixin merged into {@code node} from Fabricated's mixins: those named as vanilla's under
	 * SRG's names and marked as merged by a mixin in Fabricated's packages. A method another mod's mixin merged, and one
	 * of the game's own, keep their access. Returns each one opened, as name and descriptor.
	 */
	public static List<String> open(ClassNode node) {
		List<String> opened = new ArrayList<>();
		for (MethodNode method : node.methods) {
			if ((method.access & Opcodes.ACC_PUBLIC) != 0 || !RestoredFields.RESTORED_METHOD.matcher(method.name).matches()) continue;
			AnnotationNode merged = Annotations.find(method, MixinNames.MIXIN_MERGED);
			if (merged == null || !(Annotations.value(merged, "mixin") instanceof String mixin) || !mixin.startsWith(FABRICATED)) continue;
			boolean instancePrivate = (method.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == Opcodes.ACC_PRIVATE;
			method.access = method.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC | (instancePrivate ? Opcodes.ACC_FINAL : 0);
			opened.add(method.name + method.desc);
		}
		return opened;
	}
}
