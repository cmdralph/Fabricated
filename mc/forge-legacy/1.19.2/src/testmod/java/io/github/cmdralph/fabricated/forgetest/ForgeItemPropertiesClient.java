package io.github.cmdralph.fabricated.forgetest;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.item.ClampedItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.renderer.item.ItemPropertyFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/**
 * Vanilla's {@code ItemProperties.registerGeneric} and {@code register} taking a clamped property function, which Forge
 * 43 replaced and the in-game mod restores, called from a Fabric mod's own class as Fabric API 0.77's transitive access
 * widener lets every mod call them (CORPUS-117: Create's, Tech Reborn's and Moonlight's client entrypoints register their
 * item properties so). The methods are looked up by their parameters, as this mod is compiled against Forge's class,
 * which lacks them, and called through a public lookup, which, as the JVM links a direct call, needs them public. The
 * properties registered are then those vanilla's lookup finds.
 */
@Environment(EnvType.CLIENT)
public final class ForgeItemPropertiesClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ForgeTestMod.run("item property methods", () -> {
			List<String> failed = new ArrayList<>();
			ClampedItemPropertyFunction function = (stack, level, entity, seed) -> 0.5F;
			ResourceLocation generic = new ResourceLocation(ForgeTestMod.NAMESPACE, "generic_property");
			ResourceLocation own = new ResourceLocation(ForgeTestMod.NAMESPACE, "item_property");
			try {
				call(restored(ClampedItemPropertyFunction.class, ResourceLocation.class, ClampedItemPropertyFunction.class), generic, function);
				call(restored(void.class, Item.class, ResourceLocation.class, ClampedItemPropertyFunction.class), ForgeTestMod.testItem, own, function);
				ItemPropertyFunction found = ItemProperties.getProperty(ForgeTestMod.testItem, own);
				if (found != function) failed.add("the test item's property is " + found);
				if (ItemProperties.getProperty(ForgeTestMod.testItem, generic) != function) failed.add("the generic property isn't found");
			} catch (Throwable e) {
				failed.add(e.toString());
			}
			if (failed.isEmpty()) {
				ForgeTestMod.LOGGER.info("FABRICATED-TEST item property methods OK");
			} else {
				ForgeTestMod.LOGGER.warn("FABRICATED-TEST item property methods: {}", failed);
			}
		});
	}

	/** The static method of {@code ItemProperties} with these types, which Forge's own overloads don't have. */
	private static Method restored(Class<?> returned, Class<?>... parameters) throws NoSuchMethodException {
		for (Method method : ItemProperties.class.getDeclaredMethods()) {
			if (Modifier.isStatic(method.getModifiers()) && method.getReturnType() == returned && List.of(method.getParameterTypes()).equals(List.of(parameters))) {
				return method;
			}
		}
		throw new NoSuchMethodException("ItemProperties has no static method " + returned.getSimpleName() + List.of(parameters));
	}

	/** Calls the method as another class's direct call reaches it: only if it is public. */
	private static void call(Method method, Object... arguments) throws Throwable {
		MethodHandle handle = MethodHandles.publicLookup().unreflect(method);
		handle.invokeWithArguments(arguments);
	}
}
