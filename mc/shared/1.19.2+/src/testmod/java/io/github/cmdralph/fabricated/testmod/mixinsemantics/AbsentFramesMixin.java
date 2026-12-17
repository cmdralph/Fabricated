package io.github.cmdralph.fabricated.testmod.mixinsemantics;

import java.util.function.Supplier;

import absentmod.api.AbsentProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.testmod.AbsentClassTest;

/**
 * Keeps an object of a class no mod here has where another path keeps something else, in its handler and in an anonymous
 * class, and so an object of a class of the test mod's own that extends it: the platform's class writer looks for what
 * the two classes have in common ({@link AbsentClassTest}, CORPUS-132).
 */
@Mixin(AbsentClassTest.Frames.class)
public abstract class AbsentFramesMixin {
	@Inject(method = "hooked", at = @At("RETURN"), cancellable = true, remap = false)
	private static void fabricatedTest$hook(CallbackInfoReturnable<String> cir) {
		Object local = AbsentClassTest.installed() ? AbsentProgram.basic : "+local";
		Supplier<String> nested = new Supplier<>() {
			@Override
			public String get() {
				Object hooked = AbsentClassTest.installed() ? AbsentProgram.named("nested") : "+nested";
				return hooked.toString();
			}
		};
		Supplier<String> chosen = AbsentClassTest.installed() ? new AbsentClassTest.Extending() : new AbsentClassTest.Plain();
		cir.setReturnValue(cir.getReturnValue() + local + nested.get() + chosen.get());
	}
}
