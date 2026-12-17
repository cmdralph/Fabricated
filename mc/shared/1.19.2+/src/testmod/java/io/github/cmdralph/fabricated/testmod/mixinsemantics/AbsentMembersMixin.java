package io.github.cmdralph.fabricated.testmod.mixinsemantics;

import java.util.function.Function;

import absentmod.api.AbsentProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricated.testmod.AbsentClassTest;

/** Uses the fields and methods of a class no mod here has, where its mod is installed ({@link AbsentClassTest}, CORPUS-132). */
@Mixin(AbsentClassTest.Members.class)
public abstract class AbsentMembersMixin {
	@Inject(method = "hooked", at = @At("RETURN"), cancellable = true, remap = false)
	private static void fabricatedTest$hook(CallbackInfoReturnable<String> cir) {
		String hooked = "+hook";
		if (AbsentClassTest.installed()) {
			AbsentProgram program = AbsentProgram.named("test");
			program.uses++;
			AbsentProgram.basic = program;
			Function<AbsentProgram, String> describe = p -> p.describe() + p.uses;
			hooked = describe.apply(program) + fabricatedTest$describe(program);
		}
		cir.setReturnValue(cir.getReturnValue() + hooked);
	}

	@Unique
	private static String fabricatedTest$describe(AbsentProgram program) {
		return program.describe();
	}
}
