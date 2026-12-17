package io.github.cmdralph.fabricated.testmod.mixinsemantics;

import java.util.function.Supplier;

import absentmod.api.AbsentProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.testmod.AbsentClassTest;

/**
 * Names a class no mod here has as the type of a field, a parameter, a cast and an array, beside an anonymous class:
 * Mixin then looks up the types of the mixin's descriptors too ({@link AbsentClassTest}, CORPUS-132).
 */
@Mixin(AbsentClassTest.Descriptors.class)
public abstract class AbsentDescriptorsMixin {
	@Unique
	private static AbsentProgram fabricatedTest$program;

	@Inject(method = "hooked", at = @At("RETURN"), cancellable = true, remap = false)
	private static void fabricatedTest$hook(CallbackInfoReturnable<String> cir) {
		Supplier<String> hooked = new Supplier<>() {
			@Override
			public String get() {
				return AbsentClassTest.installed() ? AbsentProgram.basic.describe() : "+hook";
			}
		};
		if (AbsentClassTest.installed()) fabricatedTest$keep(new AbsentProgram[1], "test");
		cir.setReturnValue(cir.getReturnValue() + hooked.get());
	}

	@Unique
	private static void fabricatedTest$keep(AbsentProgram[] programs, Object program) {
		programs[0] = (AbsentProgram) program;
		fabricatedTest$program = programs[0];
	}
}
