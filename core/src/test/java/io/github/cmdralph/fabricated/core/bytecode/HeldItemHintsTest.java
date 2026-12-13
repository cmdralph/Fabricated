package io.github.cmdralph.fabricated.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricated.core.testutil.TestSources;

/**
 * SEAM-6: the client's held item renderer, which NeoForge's code asks whether the held item is a {@code MapItem} or a
 * {@code CrossbowItem} (NeoForge 21.1 to 26.2's {@code ItemInHandRenderer}, its method {@code renderArmWithItem} up to 26.1.2 and
 * {@code submitArmWithItem} from 26.2; 26.3's and 26.4's, the renamed {@code FirstPersonHandsAndItemsRenderer}), where vanilla asks whether it is the
 * vanilla item: a hook of vanilla's check there stays out, the hint saying why, whichever class the renderer is.
 */
public class HeldItemHintsTest {
	private static final String STACK = "net/minecraft/world/item/ItemStack";

	private static Map<String, String> sources(String renderer, String method, boolean platform) {
		Map<String, String> sources = new HashMap<>();
		sources.put("net/minecraft/world/item/Item.java", "package net.minecraft.world.item; public class Item { }");
		sources.put("net/minecraft/world/item/MapItem.java", "package net.minecraft.world.item; public class MapItem extends Item { }");
		sources.put("net/minecraft/world/item/ItemStack.java", "package net.minecraft.world.item; public class ItemStack { public Item getItem() { return new Item(); }"
				+ " public boolean is(Item item) { return true; } }");
		sources.put("net/neoforged/neoforge/client/ClientHooks.java", "package net.neoforged.neoforge.client; public class ClientHooks { public static void hand() { } }");
		String name = renderer.substring(renderer.lastIndexOf('/') + 1);
		sources.put(renderer + ".java", "package net.minecraft.client.renderer; public class " + name + " { public boolean " + method
				+ "(net.minecraft.world.item.ItemStack stack) { " + (platform ? "net.neoforged.neoforge.client.ClientHooks.hand(); " : "")
				+ "return stack.getItem() instanceof net.minecraft.world.item.MapItem; } }");
		return sources;
	}

	private static String hint(Path dir, String renderer, String method, boolean platform) throws Exception {
		Map<String, byte[]> classes = TestSources.compileWithLocals(dir, sources(renderer, method, platform));
		ClassNode node = new ClassNode();
		new ClassReader(classes.get(renderer)).accept(node, 0);
		return VanillaSeams.callNotPutBack(node, method, "(L" + STACK + ";)Z", STACK, "is", null);
	}

	@Test
	void theHintNamesTheRendererTheGameHas(@TempDir Path dir) throws Exception {
		String why = " asks whether the held item is a MapItem or a CrossbowItem instead, which other mods' map and crossbow items are too, so Fabricated"
				+ " doesn't put vanilla's check back there (SEAM-6).";
		assertEquals("NeoForge's ItemInHandRenderer" + why, hint(dir.resolve("old"), "net/minecraft/client/renderer/ItemInHandRenderer", "renderArmWithItem", true));
		assertEquals("NeoForge's ItemInHandRenderer" + why, hint(dir.resolve("renamed"), "net/minecraft/client/renderer/ItemInHandRenderer", "submitArmWithItem", true));
		assertEquals("NeoForge's FirstPersonHandsAndItemsRenderer" + why,
				hint(dir.resolve("new"), "net/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer", "submitArmWithItem", true));
		// A renderer without the platform's code in it: vanilla's check stays, no hint.
		assertNull(hint(dir.resolve("vanilla"), "net/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer", "submitArmWithItem", false));
	}

	/**
	 * SEAM-8: a sheep's mobInteract of NeoForge 26.4 keeps its check of a tag (the dyes) and has no check of the shears, which
	 * it makes through the shearable extension: a hook of vanilla's check of an item there gets the hint, one of the check of
	 * a tag, which the platform makes as vanilla does, none.
	 */
	@Test
	void theShearsHintIsForTheCheckOfAnItemNotOfATag(@TempDir Path dir) throws Exception {
		Map<String, String> sources = new HashMap<>();
		sources.put("net/minecraft/tags/TagKey.java", "package net.minecraft.tags; public class TagKey { }");
		sources.put("net/minecraft/world/item/Item.java", "package net.minecraft.world.item; public class Item { }");
		sources.put("net/minecraft/world/item/ItemStack.java", "package net.minecraft.world.item; public class ItemStack { public boolean is(Item item) { return true; }"
				+ " public boolean is(net.minecraft.tags.TagKey tag) { return true; } }");
		sources.put("net/minecraft/world/entity/animal/sheep/Sheep.java", "package net.minecraft.world.entity.animal.sheep; public class Sheep {"
				+ " public boolean mobInteract(net.minecraft.world.item.ItemStack stack) { return stack.is(new net.minecraft.world.item.Item())"
				+ " || stack.is(new net.minecraft.tags.TagKey()); } }");
		Map<String, byte[]> classes = TestSources.compileWithLocals(dir, sources);
		ClassNode node = new ClassNode();
		new ClassReader(classes.get("net/minecraft/world/entity/animal/sheep/Sheep")).accept(node, 0);
		MethodNode mobInteract = node.methods.stream().filter(m -> m.name.equals("mobInteract")).findFirst().orElseThrow();
		Map<String, String> hints = new LinkedHashMap<>();
		for (AbstractInsnNode insn : mobInteract.instructions) {
			if (insn instanceof MethodInsnNode call && call.name.equals("is")) {
				hints.put(call.desc, VanillaSeams.callNotPutBack(node, "mobInteract", mobInteract.desc, call.owner, "is", call.desc));
			}
		}
		assertEquals(2, hints.size(), hints.toString());
		assertEquals("Sheep's mobInteract asks for no shears here: the platform shears it from the shears item, through its shearable extension (NeoForge's"
				+ " IShearable, Forge's IForgeShearable), which posts its events and drops what its loot says, so Fabricated doesn't put vanilla's check back"
				+ " there (SEAM-6).", hints.get("(Lnet/minecraft/world/item/Item;)Z"));
		assertNull(hints.get("(Lnet/minecraft/tags/TagKey;)Z"), hints.toString());
		// 26.x's erased check of an item, and a hook that gave no descriptor, are told as before.
		assertTrue(VanillaSeams.callNotPutBack(node, "mobInteract", mobInteract.desc, "net/minecraft/world/item/ItemStack", "is", "(Ljava/lang/Object;)Z") != null);
		assertTrue(VanillaSeams.callNotPutBack(node, "mobInteract", mobInteract.desc, "net/minecraft/world/item/ItemStack", "is", null) != null);
	}
}
