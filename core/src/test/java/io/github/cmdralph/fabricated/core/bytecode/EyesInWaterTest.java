package io.github.cmdralph.fabricated.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricated.core.testutil.TestSources;

/**
 * SEAM-9: vanilla's {@code isEyeInFluid(FluidTags.WATER)}, which NeoForge 26.1.2 to 26.3 ask as the entity's fluid
 * interaction's {@code isEyeInFluidMatching(entity, predicate)} of the fluid types at its eyes and 26.4 as the entity's own
 * {@code isEyeInFluidMatching(entity, predicate)} of the fluids there, in {@code Player.getDestroySpeed} (water-like types,
 * fluids reducing the mining speed) and the HUD's air bubbles (types and fluids the entity can drown in), put back for the
 * entities whose eyes are in vanilla's water, lava or no fluid where the two answer alike. Each fixture is NeoForge's
 * code in its form (26.1.2's fluid interaction, keyed by fluid type in an array map; 26.3's, a list of trackers by fluid,
 * which answers a tag by the fluid's tags, each question a pass through the list's iterator; 26.4's, trackers by fluid
 * holder, the predicate taking the holder, and the check on the entity) against stand-ins whose defaults are NeoForge's. The class rewritten answers what NeoForge's did for every entity and every fluid at its eyes; a hook of
 * vanilla's call (Artifacts' underwater mining speed, FrozenLib's air bubbles) runs where it goes back (water at the
 * eyes passing NeoForge's predicate, a mod's fluid there or not), and only there; and the put-back's own code makes
 * nothing on the common path (an entity with no fluid at its eyes).
 */
public class EyesInWaterTest {
	private static final String PLAYER = "net/minecraft/world/entity/player/Player";
	private static final String GUI = "net/minecraft/client/gui/Gui";
	private static final String HUD = "net/minecraft/client/gui/Hud";

	/** NeoForge 26.x's fluid interaction: 26.1.2's and 26.2's trackers by fluid type, 26.3's by fluid, 26.4's by fluid holder. */
	enum Form {
		BY_TYPE, BY_FLUID, BY_HOLDER
	}

	/** The class holding the air bubbles' place: the HUD's class from 26.2 on; the fixtures of the earlier forms use Gui's. */
	private static String gui(Form form) {
		return form == Form.BY_HOLDER ? HUD : GUI;
	}

	static Map<String, String> sources(Form form) {
		return sources(form, null);
	}

	/**
	 * {@link #sources(Form)}, or a variant of NeoForge's places that mustn't be rewritten: {@code "deep"}, the mining speed's
	 * predicate reading the height; {@code "mixed"}, the air bubbles asking one player's fluid interaction about another.
	 */
	static Map<String, String> sources(Form form, String variant) {
		if (form == Form.BY_HOLDER) return holderSources(variant);
		Map<String, String> sources = new HashMap<>();
		put(sources, "net.minecraft.core.Holder", "public interface Holder<T> { T value(); }");
		put(sources, "net.minecraft.tags.TagKey", "public record TagKey<T>(String name) { }");
		put(sources, "net.minecraft.tags.FluidTags", "public class FluidTags { public static final TagKey<Object> WATER = new TagKey<>(\"water\"),"
				+ " LAVA = new TagKey<>(\"lava\"); }");
		put(sources, "net.neoforged.neoforge.fluids.FluidType", """
				public class FluidType {
					final String name; final boolean waterLike, canDrown;
					public FluidType(String name, boolean waterLike, boolean canDrown) { this.name = name; this.waterLike = waterLike; this.canDrown = canDrown; }
					public boolean getIsWaterLike() { return waterLike; }
					public boolean canDrownIn(net.minecraft.world.entity.LivingEntity entity) { return canDrown; }
					public String toString() { return name; }
				}""");
		put(sources, "net.neoforged.neoforge.fluids.InFluidPredicate", "public interface InFluidPredicate<E extends net.minecraft.world.entity.Entity> {"
				+ " boolean test(E entity, FluidType fluidType, double height); }");
		put(sources, "net.neoforged.neoforge.common.NeoForgeMod", """
				public class NeoForgeMod {
					public static final net.minecraft.core.Holder<net.neoforged.neoforge.fluids.FluidType> WATER_TYPE = holder(new net.neoforged.neoforge.fluids.FluidType("water", true, true)),
							LAVA_TYPE = holder(new net.neoforged.neoforge.fluids.FluidType("lava", false, false));
					public static final net.neoforged.neoforge.fluids.FluidType MUD = new net.neoforged.neoforge.fluids.FluidType("mud", true, true);
					static net.minecraft.core.Holder<net.neoforged.neoforge.fluids.FluidType> holder(net.neoforged.neoforge.fluids.FluidType type) { return () -> type; }
				}""");
		// The fluid interaction: a tracker for each fluid the entity touches, whose eyes are inside or not. 26.1.2's and 26.2's
		// by fluid type, in an array map (fastutil's Reference2ObjectArrayMap): a type looked up in its keys (LOOKUPS), its
		// entries passed by isEyeInFluidMatching alone (PASSES), the tag's check the water type's or lava's. 26.3's by fluid,
		// each with its tag, in a list each check passes through its iterator (PASSES), the tag's check asking the fluids' tags.
		String interaction = form == Form.BY_TYPE ? """
				import net.neoforged.neoforge.fluids.FluidType;
				public class EntityFluidInteraction {
					public static int LOOKUPS, PASSES;
					final FluidType[] types = new FluidType[4];
					final boolean[] eyes = new boolean[4];
					final double[] heights = new double[4];
					int count;
					public void touch(FluidType type, net.minecraft.tags.TagKey<?> tag, boolean eyesInside, double height) {
						for (int i = 0; i < count; i++) if (types[i] == type) { eyes[i] |= eyesInside; heights[i] = Math.max(heights[i], height); return; }
						types[count] = type; eyes[count] = eyesInside; heights[count++] = height;
					}
					public <E extends Entity> boolean isEyeInFluidMatching(E entity, net.neoforged.neoforge.fluids.InFluidPredicate<E> predicate) {
						PASSES++;
						for (int i = 0; i < count; i++) if (eyes[i] && predicate.test(entity, types[i], heights[i])) return true;
						return false;
					}
					public boolean isEyeInFluid(FluidType fluid) {
						LOOKUPS++;
						for (int i = 0; i < count; i++) if (types[i] == fluid) return eyes[i];
						return false;
					}
					public boolean isEyeInFluid(net.minecraft.tags.TagKey<?> fluid) { return this.isEyeInFluid(getFluidTypeByTag(fluid)); }
					static FluidType getFluidTypeByTag(net.minecraft.tags.TagKey<?> fluid) {
						return fluid == net.minecraft.tags.FluidTags.WATER ? net.neoforged.neoforge.common.NeoForgeMod.WATER_TYPE.value()
								: net.neoforged.neoforge.common.NeoForgeMod.LAVA_TYPE.value();
					}
				}""" : """
				import net.neoforged.neoforge.fluids.FluidType;
				public class EntityFluidInteraction {
					public static int LOOKUPS, PASSES;
					private final java.util.List<Tracker> trackers = new java.util.ArrayList<>();
					public void touch(FluidType type, net.minecraft.tags.TagKey<?> tag, boolean eyesInside, double height) {
						trackers.add(new Tracker(type, tag, eyesInside, height));
					}
					public <E extends Entity> boolean isEyeInFluidMatching(E entity, net.neoforged.neoforge.fluids.InFluidPredicate<E> predicate) {
						PASSES++;
						for (Tracker tracker : this.trackers) if (tracker.eyesInside && predicate.test(entity, tracker.type, tracker.height)) return true;
						return false;
					}
					public boolean isEyeInFluid(FluidType fluid) {
						PASSES++;
						for (Tracker tracker : this.trackers) if (tracker.eyesInside && tracker.type == fluid) return true;
						return false;
					}
					public boolean isEyeInFluid(net.minecraft.tags.TagKey<?> fluid) {
						PASSES++;
						for (Tracker tracker : this.trackers) if (tracker.eyesInside && tracker.tag == fluid) return true;
						return false;
					}
					static FluidType getFluidTypeByTag(net.minecraft.tags.TagKey<?> fluid) {
						return fluid == net.minecraft.tags.FluidTags.WATER ? net.neoforged.neoforge.common.NeoForgeMod.WATER_TYPE.value()
								: net.neoforged.neoforge.common.NeoForgeMod.LAVA_TYPE.value();
					}
					private record Tracker(FluidType type, net.minecraft.tags.TagKey<?> tag, boolean eyesInside, double height) { }
				}""";
		put(sources, "net.minecraft.world.entity.EntityFluidInteraction", interaction);
		put(sources, "net.minecraft.world.entity.Entity", """
				public class Entity {
					final EntityFluidInteraction fluidInteraction = new EntityFluidInteraction();
					public EntityFluidInteraction getFluidInteraction() { return fluidInteraction; }
					public boolean isEyeInFluid(net.minecraft.tags.TagKey<?> type) { return %s; }
					public boolean isEyeInFluid(net.neoforged.neoforge.fluids.FluidType type) { return this.fluidInteraction.isEyeInFluid(type); }
				}""".formatted(form == Form.BY_TYPE ? "this.isEyeInFluid(EntityFluidInteraction.getFluidTypeByTag(type))"
						: "this.fluidInteraction.isEyeInFluid(type)"));
		put(sources, "net.minecraft.world.entity.LivingEntity", """
				public class LivingEntity extends Entity {
					public boolean canBreatheUnderwater() { return false; }
					public boolean canDrownInFluidType(net.neoforged.neoforge.fluids.FluidType type) {
						if (type == net.neoforged.neoforge.common.NeoForgeMod.WATER_TYPE.value()) return !this.canBreatheUnderwater();
						return type.canDrownIn(this);
					}
				}""");
		// NeoForge's forms of the two places: the mining speed (water-like types), the air bubbles (drowning types). The
		// variants: a predicate reading the height, which the put-back can't ask without it; another player's eyes asked.
		put(sources, "net.minecraft.world.entity.player.Player", """
				public class Player extends net.minecraft.world.entity.LivingEntity {
					public float getDestroySpeed() {
						float speed = 1.0F;
						if (this.getFluidInteraction().isEyeInFluidMatching(this, (e, type, h) -> %stype.getIsWaterLike())) speed *= 0.2F;
						return speed;
					}
				}""".formatted("deep".equals(variant) ? "h > 0.5 && " : ""));
		put(sources, "net.minecraft.client.gui.Gui", """
				public class Gui {
					public String extractAirBubbles(net.minecraft.world.entity.player.Player player) {
						%s
						boolean isUnderWater = player.getFluidInteraction().isEyeInFluidMatching(%s, (e, type, h) -> e.canDrownInFluidType(type));
						return isUnderWater ? "bubbles" : "none";
					}
				}""".formatted("mixed".equals(variant) ? "net.minecraft.world.entity.player.Player other = new net.minecraft.world.entity.player.Player();" : "",
						"mixed".equals(variant) ? "other" : "player"));
		put(sources, "com.example.Gills", "public class Gills extends net.minecraft.world.entity.player.Player { @Override public boolean canBreatheUnderwater() {"
				+ " return true; } }");
		// An entity that can drown in any fluid, lava among them.
		put(sources, "com.example.Drowns", "public class Drowns extends net.minecraft.world.entity.player.Player { @Override public boolean canDrownInFluidType("
				+ "net.neoforged.neoforge.fluids.FluidType type) { return true; } }");
		put(sources, "com.example.OwnEyes", "public class OwnEyes extends net.minecraft.world.entity.player.Player { @Override public boolean isEyeInFluid("
				+ "net.minecraft.tags.TagKey<?> type) { Hook.LOG.add(\"own eyes asked\"); return true; } }");
		// An entity overriding the fluid type's check alone, which 26.1.2's check of the tag calls.
		put(sources, "com.example.OwnTypeEyes", "public class OwnTypeEyes extends net.minecraft.world.entity.player.Player { @Override public boolean"
				+ " isEyeInFluid(net.neoforged.neoforge.fluids.FluidType type) { Hook.LOG.add(\"own type eyes asked\"); return true; } }");
		// The hooks, as Artifacts' and FrozenLib's make them: of vanilla's call, its answer passed on.
		put(sources, "com.example.Hook", """
				public class Hook {
					public static final java.util.List<String> LOG = new java.util.ArrayList<>();
					public static boolean eyes(boolean underwater) { LOG.add("eyes hooked " + underwater); return underwater; }
				}""");
		return sources;
	}

	/**
	 * NeoForge 26.4's code: the trackers are of fluids (a holder each), the predicate takes the holder, the check is the entity's
	 * own method (a default of its extension) asking the fluid interaction, and the fluids themselves decide the mining speed
	 * (reduced where tagged water, a mod's by its own answer) and the drowning (water's by the entity's gills).
	 */
	private static Map<String, String> holderSources(String variant) {
		Map<String, String> sources = new HashMap<>();
		put(sources, "net.minecraft.core.Holder", "public interface Holder<T> { T value(); }");
		put(sources, "net.minecraft.tags.TagKey", "public record TagKey<T>(String name) { }");
		put(sources, "net.minecraft.tags.FluidTags", "public class FluidTags { public static final TagKey<Object> WATER = new TagKey<>(\"water\"),"
				+ " LAVA = new TagKey<>(\"lava\"); }");
		put(sources, "net.minecraft.world.level.material.Fluid", """
				public class Fluid {
					final String name; final boolean reduced, canDrown; final java.util.List<Object> tags;
					public Fluid(String name, boolean reduced, boolean canDrown, Object... tags) {
						this.name = name; this.reduced = reduced; this.canDrown = canDrown; this.tags = java.util.List.of(tags);
					}
					public net.minecraft.core.Holder<Fluid> builtInRegistryHolder() { return () -> this; }
					public boolean is(net.minecraft.tags.TagKey<?> tag) { return tags.contains(tag); }
					public boolean isReducedMiningSpeed(net.minecraft.world.entity.player.Player player) { return reduced; }
					public boolean canDrownIn(net.minecraft.world.entity.LivingEntity entity) { return canDrown; }
					public String toString() { return name; }
				}""");
		put(sources, "net.minecraft.world.level.material.FlowingFluid", "public class FlowingFluid extends Fluid { public FlowingFluid(String name, boolean reduced,"
				+ " boolean canDrown, Object... tags) { super(name, reduced, canDrown, tags); } }");
		put(sources, "net.minecraft.world.level.material.Fluids", "public class Fluids { public static final FlowingFluid WATER = new FlowingFluid(\"water\", true, true,"
				+ " net.minecraft.tags.FluidTags.WATER), LAVA = new FlowingFluid(\"lava\", false, false, net.minecraft.tags.FluidTags.LAVA); }");
		// A mod's fluids: one the tags don't name water that still slows the mining and drowns, one the tags name water.
		put(sources, "com.example.ModFluids", "public class ModFluids { public static final net.minecraft.world.level.material.Fluid MUD ="
				+ " new net.minecraft.world.level.material.Fluid(\"mud\", true, true), TAGGED = new net.minecraft.world.level.material.Fluid(\"tagged\", true, true,"
				+ " net.minecraft.tags.FluidTags.WATER); }");
		put(sources, "net.neoforged.neoforge.fluids.InFluidPredicate", "public interface InFluidPredicate<E extends net.minecraft.world.entity.Entity> {"
				+ " boolean test(E entity, net.minecraft.core.Holder<net.minecraft.world.level.material.Fluid> fluid, double height); }");
		// Each question, the tag's and the predicate's, a pass over the trackers (a list, each through its iterator).
		put(sources, "net.minecraft.world.entity.EntityFluidInteraction", """
				import net.minecraft.core.Holder;
				import net.minecraft.world.level.material.Fluid;
				public class EntityFluidInteraction {
					public static int LOOKUPS, PASSES;
					private final java.util.List<Tracker> trackers = new java.util.ArrayList<>();
					public void touch(Fluid fluid, boolean eyesInside, double height) { trackers.add(new Tracker(fluid.builtInRegistryHolder(), eyesInside, height)); }
					public <E extends Entity> boolean isEyeInFluidMatching(E entity, net.neoforged.neoforge.fluids.InFluidPredicate<E> predicate) {
						PASSES++;
						for (Tracker tracker : this.trackers) if (tracker.eyesInside && predicate.test(entity, tracker.fluid, tracker.height)) return true;
						return false;
					}
					public boolean isEyeInFluid(net.minecraft.tags.TagKey<?> tag) {
						PASSES++;
						for (Tracker tracker : this.trackers) if (tracker.eyesInside && tracker.fluid.value().is(tag)) return true;
						return false;
					}
					private record Tracker(Holder<Fluid> fluid, boolean eyesInside, double height) { }
				}""");
		// The check of a predicate is the extension's default, which Entity keeps.
		put(sources, "net.neoforged.neoforge.common.extensions.IEntityExtension", """
				public interface IEntityExtension {
					default <E extends net.minecraft.world.entity.Entity> boolean isEyeInFluidMatching(E entity, net.neoforged.neoforge.fluids.InFluidPredicate<E> predicate) {
						return entity.getFluidInteraction().isEyeInFluidMatching(entity, predicate);
					}
				}""");
		put(sources, "net.minecraft.world.entity.Entity", """
				public class Entity implements net.neoforged.neoforge.common.extensions.IEntityExtension {
					final EntityFluidInteraction fluidInteraction = new EntityFluidInteraction();
					public EntityFluidInteraction getFluidInteraction() { return fluidInteraction; }
					public boolean isEyeInFluid(net.minecraft.tags.TagKey<?> type) { return this.fluidInteraction.isEyeInFluid(type); }
				}""");
		put(sources, "net.minecraft.world.entity.LivingEntity", """
				public class LivingEntity extends Entity {
					public boolean canBreatheUnderwater() { return false; }
					public boolean canBreatheUnderFluid(net.minecraft.world.level.material.Fluid fluid) {
						if (fluid == net.minecraft.world.level.material.Fluids.WATER) return this.canBreatheUnderwater();
						return !fluid.canDrownIn(this);
					}
				}""");
		put(sources, "net.minecraft.world.entity.player.Player", """
				public class Player extends net.minecraft.world.entity.LivingEntity {
					public float getDestroySpeed() {
						float speed = 1.0F;
						if (this.isEyeInFluidMatching(this, (e, fluid, h) -> %sfluid.value().isReducedMiningSpeed(e))) speed *= 0.2F;
						return speed;
					}
				}""".formatted("deep".equals(variant) ? "h > 0.5 && " : ""));
		put(sources, "net.minecraft.client.gui.Hud", """
				public class Hud {
					public String extractAirBubbles(net.minecraft.world.entity.player.Player player) {
						%s
						boolean isUnderWater = player.isEyeInFluidMatching(%s, (e, fluid, h) -> !e.canBreatheUnderFluid(fluid.value()));
						return isUnderWater ? "bubbles" : "none";
					}
				}""".formatted("mixed".equals(variant) ? "net.minecraft.world.entity.player.Player other = new net.minecraft.world.entity.player.Player();" : "",
				"mixed".equals(variant) ? "other" : "player"));
		put(sources, "com.example.Gills", "public class Gills extends net.minecraft.world.entity.player.Player { @Override public boolean canBreatheUnderwater() {"
				+ " return true; } }");
		// An entity that can't breathe in any fluid, water among them.
		put(sources, "com.example.Drowns", "public class Drowns extends net.minecraft.world.entity.player.Player { @Override public boolean canBreatheUnderFluid("
				+ "net.minecraft.world.level.material.Fluid fluid) { return false; } }");
		put(sources, "com.example.OwnEyes", "public class OwnEyes extends net.minecraft.world.entity.player.Player { @Override public boolean isEyeInFluid("
				+ "net.minecraft.tags.TagKey<?> type) { Hook.LOG.add(\"own eyes asked\"); return true; } }");
		// An entity overriding the extension's check of a predicate, which the platform's code asks and vanilla's call doesn't.
		put(sources, "com.example.OwnTypeEyes", "public class OwnTypeEyes extends net.minecraft.world.entity.player.Player { @Override public <E extends"
				+ " net.minecraft.world.entity.Entity> boolean isEyeInFluidMatching(E entity, net.neoforged.neoforge.fluids.InFluidPredicate<E> predicate) {"
				+ " Hook.LOG.add(\"own matching asked\"); return super.isEyeInFluidMatching(entity, predicate); } }");
		put(sources, "com.example.Hook", """
				public class Hook {
					public static final java.util.List<String> LOG = new java.util.ArrayList<>();
					public static boolean eyes(boolean underwater) { LOG.add("eyes hooked " + underwater); return underwater; }
				}""");
		return sources;
	}

	/** Puts what the eyes' names say into the entity's fluid interaction of NeoForge 26.4's form ({@code feet}: water below the eyes). */
	private static void touchFluids(ClassLoader loader, Object interaction, String eyes) throws Exception {
		Class<?> fluid = loader.loadClass("net.minecraft.world.level.material.Fluid"), fluids = loader.loadClass("net.minecraft.world.level.material.Fluids");
		Class<?> mods = loader.loadClass("com.example.ModFluids");
		Method touch = interaction.getClass().getMethod("touch", fluid, boolean.class, double.class);
		for (String name : eyes.split(" ")) {
			switch (name) {
				case "water" -> touch.invoke(interaction, fluids.getField("WATER").get(null), true, 1.0);
				case "shallow" -> touch.invoke(interaction, fluids.getField("WATER").get(null), true, 0.3);
				case "lava" -> touch.invoke(interaction, fluids.getField("LAVA").get(null), true, 1.0);
				case "mud" -> touch.invoke(interaction, mods.getField("MUD").get(null), true, 1.0);
				case "watery" -> touch.invoke(interaction, mods.getField("TAGGED").get(null), true, 1.0);
				case "feet" -> touch.invoke(interaction, fluids.getField("WATER").get(null), false, 0.3);
				default -> {
				}
			}
		}
	}

	private static void put(Map<String, String> sources, String className, String body) {
		int dot = className.lastIndexOf('.');
		sources.put(className.replace('.', '/') + ".java", "package " + className.substring(0, dot) + ";\n" + body);
	}

	private static Map<String, byte[]> restored(Map<String, byte[]> platform, Form form) {
		Map<String, byte[]> restored = new HashMap<>(platform);
		for (String owner : List.of(PLAYER, gui(form))) {
			ClassNode node = node(platform.get(owner));
			VanillaSeams.Restoring done = VanillaSeams.restoreWhole(node);
			assertNull(done.failure());
			assertTrue(!done.restored().isEmpty(), owner);
			restored.put(owner, write(node));
		}
		return restored;
	}

	/**
	 * What is at the entity's eyes: nothing, vanilla's water or lava or both, a mod's fluid type, a mod's fluid of water's type
	 * ({@code watery}; on 26.4 a mod's fluid the tags name water), or with the other; water at a height under the eyes' ({@code shallow}).
	 */
	private static final List<String> EYES = List.of("none", "water", "lava", "water lava", "mud", "water mud", "watery", "watery mud", "feet water", "shallow");
	private static final List<String> ENTITIES = List.of("net.minecraft.world.entity.player.Player", "com.example.Gills", "com.example.OwnEyes",
			"com.example.OwnTypeEyes", "com.example.Drowns");

	@Test
	void theChecksAnswerWhatNeoForgesDidForEveryEntityAndFluid(@TempDir Path dir) throws Exception {
		for (Form form : Form.values()) {
			Map<String, byte[]> platform = TestSources.compileWithLocals(dir.resolve(form.name()), sources(form)), restored = restored(platform, form);
			for (String entity : ENTITIES) {
				for (String eyes : EYES) {
					assertEquals(ask(platform, form, entity, eyes), ask(restored, form, entity, eyes), form + " " + entity + " " + eyes);
				}
			}
			for (String owner : List.of(PLAYER, gui(form))) {
				List<String> seams = VanillaSeams.restoredIn(node(restored.get(owner))).stream().map(r -> r.owner().substring(r.owner().lastIndexOf('/') + 1) + "."
						+ r.name() + " in " + r.in().substring(0, r.in().indexOf('(')) + " " + r.finding()).distinct().toList();
				assertEquals(List.of("Player.isEyeInFluid in " + (owner.equals(PLAYER) ? "getDestroySpeed" : "extractAirBubbles") + " SEAM-9"), seams, form + " " + owner);
				assertTrue(VanillaSeams.findings(owner).contains("SEAM-9"), VanillaSeams.findings(owner));
			}
			// Another entity's eyes asked: NeoForge's check stays, no vanilla call there. A predicate reading the height: NeoForge
			// 26.1.2 to 26.3's stays (the put-back can't ask it without a height); 26.4's goes back, whatever the predicate reads,
			// as the platform's own check asks it, and answers as it does.
			for (String variant : List.of("deep", "mixed")) {
				Map<String, byte[]> other = TestSources.compileWithLocals(dir.resolve(form.name() + variant), sources(form, variant));
				String owner = variant.equals("deep") ? PLAYER : gui(form);
				boolean putBack = form == Form.BY_HOLDER && variant.equals("deep");
				ClassNode node = node(other.get(owner));
				VanillaSeams.restoreWhole(node);
				assertEquals(putBack, !VanillaSeams.restoredIn(node).isEmpty(), form + " " + variant);
				MethodNode place = node.methods.stream().filter(m -> m.name.equals(variant.equals("deep") ? "getDestroySpeed" : "extractAirBubbles")).findFirst()
						.orElseThrow();
				assertEquals(putBack ? 1 : 0, calls(place, "isEyeInFluid"), form + " " + variant);
				if (putBack) {
					Map<String, byte[]> deep = restored(other, form);
					for (String entity : ENTITIES) {
						for (String eyes : EYES) {
							assertEquals(ask(other, form, entity, eyes), ask(deep, form, entity, eyes), form + " " + variant + " " + entity + " " + eyes);
						}
					}
				}
			}
		}
	}

	/**
	 * Artifacts' hook of the mining speed's check and FrozenLib's of the air bubbles' (an {@code @ModifyExpressionValue} of
	 * vanilla's {@code Player.isEyeInFluid}): once put back each runs for an entity whose eyes are in vanilla's water, lava
	 * or nothing, or in water passing NeoForge's predicate with a mod's fluid too, with vanilla's answer, and for no other (a
	 * mod's fluid alone at its eyes, an entity overriding the check, one the platform's predicate answers otherwise for: gills
	 * in water, which can't drown there); the answer is NeoForge's.
	 */
	@Test
	void hooksOfVanillasCallRunWhereItGoesBack(@TempDir Path dir) throws Exception {
		for (Form form : Form.values()) {
			Map<String, byte[]> platform = TestSources.compileWithLocals(dir.resolve(form.name()), sources(form));
			assertEquals(0, calls(node(platform.get(PLAYER)).methods.stream().filter(m -> m.name.equals("getDestroySpeed")).findFirst().orElseThrow(),
					"isEyeInFluid"), "NeoForge's code makes no vanilla call there");
			Map<String, byte[]> hooked = hooked(restored(platform, form), form);
			String player = ENTITIES.get(0);
			if (form == Form.BY_HOLDER) {
				hooksOf264(platform, hooked);
				continue;
			}
			// Water with a mod's fluid too: water passes both predicates, so NeoForge's checks answer yes whatever else is at the
			// eyes, as vanilla's call does: it goes back, with NeoForge's answers.
			for (String eyes : List.of("none", "water", "lava", "water lava", "feet water", "water mud")) {
				List<String> asked = ask(hooked, form, player, eyes);
				assertEquals(2, asked.stream().filter(l -> l.startsWith("eyes hooked")).count(), form + " " + eyes + " " + asked);
				assertEquals(ask(platform, form, player, eyes).subList(0, 2), asked.subList(asked.size() - 2, asked.size()), form + " " + eyes + " " + asked);
			}
			for (String eyes : List.of("mud")) {
				List<String> asked = ask(hooked, form, player, eyes);
				assertTrue(asked.stream().noneMatch(l -> l.startsWith("eyes hooked")), form + " " + eyes + " " + asked);
			}
			// A mod's fluid of water's type: 26.1.2 asks the type (both water), 26.3 the fluid's tags (it isn't tagged water).
			List<String> watery = ask(hooked, form, player, "watery");
			assertEquals(form == Form.BY_TYPE ? 2 : 0, watery.stream().filter(l -> l.startsWith("eyes hooked")).count(), form + " " + watery);
			List<String> own = ask(hooked, form, "com.example.OwnEyes", "none");
			assertTrue(own.stream().noneMatch(l -> l.startsWith("eyes hooked") || l.equals("own eyes asked")), form + " " + own);
			// Gills in water: the mining's check (water-like) goes back, the bubbles' (can it drown?) answers otherwise and stays.
			List<String> gills = ask(hooked, form, "com.example.Gills", "water");
			assertEquals(1, gills.stream().filter(l -> l.startsWith("eyes hooked")).count(), form + " " + gills);
		}
	}

	/**
	 * NeoForge 26.4's: each hook runs for an entity whose eyes are in vanilla's water, lava or nothing, with the platform's
	 * answers; and for no entity with a mod's fluid at its eyes (tagged water or not, with water too or alone: the platform's
	 * check stays), none overriding the tag's check or the extension's check of a predicate, and none that the platform's
	 * predicate answers otherwise for than vanilla's call (gills in water, for the air bubbles; the mining speed's goes back).
	 */
	private static void hooksOf264(Map<String, byte[]> platform, Map<String, byte[]> hooked) throws Exception {
		Form form = Form.BY_HOLDER;
		String player = ENTITIES.get(0);
		for (String eyes : List.of("none", "water", "lava", "water lava", "feet water", "shallow")) {
			List<String> asked = ask(hooked, form, player, eyes);
			assertEquals(2, asked.stream().filter(l -> l.startsWith("eyes hooked")).count(), eyes + " " + asked);
			assertEquals(ask(platform, form, player, eyes).subList(0, 2), asked.subList(asked.size() - 2, asked.size()), eyes + " " + asked);
		}
		// A mod's fluid, of water's tag or not, with water or alone: the platform's check, no vanilla call.
		for (String eyes : List.of("mud", "water mud", "watery", "watery mud", "water watery", "lava mud")) {
			List<String> asked = ask(hooked, form, player, eyes);
			assertTrue(asked.stream().noneMatch(l -> l.startsWith("eyes hooked")), eyes + " " + asked);
			assertEquals(ask(platform, form, player, eyes), asked, eyes);
		}
		// An entity overriding the tag's check or the platform's check of a predicate keeps the platform's code: no hook, and the
		// extension's check is asked as it is, for the mining speed and the bubbles alike.
		for (String entity : List.of("com.example.OwnEyes", "com.example.OwnTypeEyes")) {
			for (String eyes : List.of("none", "water")) {
				List<String> asked = ask(hooked, form, entity, eyes);
				assertTrue(asked.stream().noneMatch(l -> l.startsWith("eyes hooked") || l.equals("own eyes asked")), entity + " " + eyes + " " + asked);
				assertEquals(ask(platform, form, entity, eyes), asked, entity + " " + eyes);
			}
		}
		assertEquals(List.of("own matching asked", "own matching asked"), ask(hooked, form, "com.example.OwnTypeEyes", "none").subList(0, 2));
		// Gills in water: the mining speed's check goes back, the bubbles' (can it breathe there?) answers otherwise and stays.
		List<String> gills = ask(hooked, form, "com.example.Gills", "water");
		assertEquals(1, gills.stream().filter(l -> l.startsWith("eyes hooked")).count(), gills.toString());
		assertEquals(ask(platform, form, "com.example.Gills", "water"), List.of(gills.get(gills.size() - 2), gills.get(gills.size() - 1)));
		// Lava, the air bubbles' predicate answering for an entity that can't breathe there: the mining speed's check goes back too.
		List<String> drowns = ask(hooked, form, "com.example.Drowns", "lava");
		assertEquals(ask(platform, form, "com.example.Drowns", "lava"), List.of(drowns.get(drowns.size() - 2), drowns.get(drowns.size() - 1)));
		assertEquals(1, drowns.stream().filter(l -> l.startsWith("eyes hooked")).count(), drowns.toString());
	}

	/**
	 * What the mining speed's check asks of the fluid interaction, per what is at the entity's eyes: two questions before
	 * vanilla's call, which goes back as the third, with the eyes in no fluid or in water (26.3's passes over its trackers;
	 * 26.1.2's lookups in its map, and one pass over its entries with no water at the eyes), more only with a mod's fluid
	 * or lava alone there; NeoForge's check is one pass.
	 */
	@Test
	void theCheckAsksTheFluidInteractionTwiceBeforeTheCallItPutsBack(@TempDir Path dir) throws Exception {
		// Lookups, passes.
		Map<Form, Map<String, List<Integer>>> expected = Map.of(
				Form.BY_FLUID, Map.of("none", List.of(0, 3), "water", List.of(0, 3), "water mud", List.of(0, 3), "mud", List.of(0, 4), "lava", List.of(0, 5)),
				Form.BY_TYPE, Map.of("none", List.of(2, 1), "water", List.of(3, 0), "water mud", List.of(3, 0), "mud", List.of(1, 3), "lava", List.of(3, 2)),
				// 26.4's: whether a mod's fluid is there (a pass), the platform's answer (a pass), the tag's (a pass), vanilla's call (a pass);
				// with a mod's fluid there the first pass sends the check to the platform's, which is a second.
				Form.BY_HOLDER, Map.of("none", List.of(0, 4), "water", List.of(0, 4), "water mud", List.of(0, 2), "mud", List.of(0, 2), "lava", List.of(0, 4)));
		for (Form form : Form.values()) {
			Map<String, byte[]> platform = TestSources.compileWithLocals(dir.resolve(form.name()), sources(form)), restored = restored(platform, form);
			for (Map.Entry<String, List<Integer>> e : expected.get(form).entrySet()) {
				assertEquals(List.of(0, 1), asked(platform, form, e.getKey()), form + " " + e.getKey() + ": NeoForge's");
				assertEquals(e.getValue(), asked(restored, form, e.getKey()), form + " " + e.getKey());
			}
		}
	}

	/** The fluid interaction's lookups and passes the mining speed's check makes once, with what is at the player's eyes. */
	private static List<Integer> asked(Map<String, byte[]> classes, Form form, String eyes) throws Exception {
		ClassLoader loader = loader(classes);
		Object entity = loader.loadClass(ENTITIES.get(0)).getConstructor().newInstance();
		if (form == Form.BY_HOLDER) {
			Object fluids = loader.loadClass("net.minecraft.world.entity.Entity").getMethod("getFluidInteraction").invoke(entity);
			touchFluids(loader, fluids, eyes);
			fluids.getClass().getField("LOOKUPS").setInt(null, 0);
			fluids.getClass().getField("PASSES").setInt(null, 0);
			entity.getClass().getMethod("getDestroySpeed").invoke(entity);
			return List.of(fluids.getClass().getField("LOOKUPS").getInt(null), fluids.getClass().getField("PASSES").getInt(null));
		}
		Class<?> mod = loader.loadClass("net.neoforged.neoforge.common.NeoForgeMod"), holder = loader.loadClass("net.minecraft.core.Holder");
		Class<?> tags = loader.loadClass("net.minecraft.tags.FluidTags");
		Object interaction = loader.loadClass("net.minecraft.world.entity.Entity").getMethod("getFluidInteraction").invoke(entity);
		Method touch = interaction.getClass().getMethod("touch", loader.loadClass("net.neoforged.neoforge.fluids.FluidType"), loader.loadClass("net.minecraft.tags.TagKey"),
				boolean.class, double.class);
		for (String fluid : eyes.split(" ")) {
			switch (fluid) {
				case "water" -> touch.invoke(interaction, holder.getMethod("value").invoke(mod.getField("WATER_TYPE").get(null)), tags.getField("WATER").get(null), true, 1.0);
				case "lava" -> touch.invoke(interaction, holder.getMethod("value").invoke(mod.getField("LAVA_TYPE").get(null)), tags.getField("LAVA").get(null), true, 1.0);
				case "mud" -> touch.invoke(interaction, mod.getField("MUD").get(null), null, true, 1.0);
				default -> {
				}
			}
		}
		interaction.getClass().getField("LOOKUPS").setInt(null, 0);
		interaction.getClass().getField("PASSES").setInt(null, 0);
		entity.getClass().getMethod("getDestroySpeed").invoke(entity);
		return List.of(interaction.getClass().getField("LOOKUPS").getInt(null), interaction.getClass().getField("PASSES").getInt(null));
	}

	/**
	 * The common path, an entity with no fluid at its eyes: the put-back's own code makes nothing (warmed up, then measured
	 * over many calls), over 26.3's tracker list, each pass through its iterator, which the compiled code makes without
	 * one, as NeoForge's own check does. 26.1.2's tracker map (fastutil's {@code Reference2ObjectArrayMap}) makes an entry
	 * for each tracker its entries' iterator passes, in NeoForge's check as in the put-back's one pass there, which this
	 * fixture's array doesn't model. An allocation test: core's {@code allocationTest} task runs it with {@code -Xbatch}.
	 */
	@Test
	@Tag("allocation")
	void theCheckMakesNothingWhereTheEyesAreInNoFluid(@TempDir Path dir) throws Throwable {
		// The checks measured are one call of a method of their own, warmed up by calls of it, so the call runs that method's
		// own compiled code: C2's, whose escape analysis takes out the tracker list's iterators. Until C2 has compiled it,
		// C1's code and the interpreter make one for each of the check's three passes (96 bytes a check, 9,600,000 for
		// 100,000), which a loaded machine, its compile still queued, left in place through the measuring. -Xbatch makes
		// each compile as its method's calls reach the threshold, so the warm-up's calls leave the method compiled.
		Map<String, String> loop = Map.of("test/Loop.java", """
				package test;
				public final class Loop {
					/** Whether n checks answer as NeoForge's does with no fluid at the eyes. */
					public static boolean check(net.minecraft.world.entity.player.Player player, int n) {
						for (int i = 0; i < n; i++) if (player.getDestroySpeed() != 1.0F) return false;
						return true;
					}

					/** The bytes this thread makes over n checks in one call, after warmUp calls of 1,000; -1 where an answer is wrong. */
					public static long measure(net.minecraft.world.entity.player.Player player, int warmUp, int n) {
						for (int i = 0; i < warmUp; i++) if (!check(player, 1_000)) return -1;
						com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
						long id = Thread.currentThread().threadId();
						long before = threads.getThreadAllocatedBytes(id);
						boolean right = check(player, n);
						long made = threads.getThreadAllocatedBytes(id) - before;
						return right ? made : -1;
					}
				}
				""");
		for (Form form : List.of(Form.BY_FLUID, Form.BY_HOLDER)) {
			Map<String, byte[]> platform = TestSources.compileWithLocals(dir.resolve(form.name()), sources(form), loop), restored = restored(platform, form);
			ClassLoader loader = loader(restored);
			Object player = loader.loadClass(ENTITIES.get(0)).getConstructor().newInstance();
			Object gui = loader.loadClass(gui(form).replace('/', '.')).getConstructor().newInstance();
			Method bubbles = gui.getClass().getMethod("extractAirBubbles", loader.loadClass(PLAYER.replace('/', '.')));
			assertEquals("none", bubbles.invoke(gui, player));
			Method measure = loader.loadClass("test.Loop").getMethod("measure", loader.loadClass(PLAYER.replace('/', '.')), int.class, int.class);
			assertEquals(0L, measure.invoke(null, player, 2_000, 100_000), form + ": bytes made by 100,000 checks put back");
		}
	}

	/**
	 * The entity's answers, the mining speed's and the air bubbles', with what is at its eyes (heights 1, the feet's water
	 * not at the eyes): what the hooks and the entity logged, then the answers.
	 */
	@SuppressWarnings("unchecked")
	private static List<String> ask(Map<String, byte[]> classes, Form form, String entityClass, String eyes) throws Exception {
		ClassLoader loader = loader(classes);
		Object entity = loader.loadClass(entityClass).getConstructor().newInstance();
		Object interaction = loader.loadClass("net.minecraft.world.entity.Entity").getMethod("getFluidInteraction").invoke(entity);
		if (form == Form.BY_HOLDER) {
			touchFluids(loader, interaction, eyes);
		} else {
			Class<?> fluidType = loader.loadClass("net.neoforged.neoforge.fluids.FluidType"), tagKey = loader.loadClass("net.minecraft.tags.TagKey");
			Class<?> mod = loader.loadClass("net.neoforged.neoforge.common.NeoForgeMod"), holder = loader.loadClass("net.minecraft.core.Holder");
			Object water = holder.getMethod("value").invoke(mod.getField("WATER_TYPE").get(null)), lava = holder.getMethod("value").invoke(mod.getField("LAVA_TYPE").get(null));
			Object mud = mod.getField("MUD").get(null);
			Class<?> tags = loader.loadClass("net.minecraft.tags.FluidTags");
			Object waterTag = tags.getField("WATER").get(null), lavaTag = tags.getField("LAVA").get(null);
			Method touch = interaction.getClass().getMethod("touch", fluidType, tagKey, boolean.class, double.class);
			for (String fluid : eyes.split(" ")) {
				switch (fluid) {
					case "water" -> touch.invoke(interaction, water, waterTag, true, 1.0);
					case "shallow" -> touch.invoke(interaction, water, waterTag, true, 0.3);
					case "lava" -> touch.invoke(interaction, lava, lavaTag, true, 1.0);
					case "mud" -> touch.invoke(interaction, mud, null, true, 1.0);
					case "watery" -> touch.invoke(interaction, water, null, true, 1.0);
					case "feet" -> touch.invoke(interaction, water, waterTag, false, 0.3);
					default -> {
					}
				}
			}
		}
		Object speed = entity.getClass().getMethod("getDestroySpeed").invoke(entity);
		Object gui = loader.loadClass(gui(form).replace('/', '.')).getConstructor().newInstance();
		Object bubbles = gui.getClass().getMethod("extractAirBubbles", loader.loadClass(PLAYER.replace('/', '.'))).invoke(gui, entity);
		List<String> log = new ArrayList<>((List<String>) loader.loadClass("com.example.Hook").getField("LOG").get(null));
		log.add("speed " + speed);
		log.add("air " + bubbles);
		return log;
	}

	/**
	 * The classes with the hooks woven in, as Mixin would weave an {@code @ModifyExpressionValue} of vanilla's
	 * {@code Player.isEyeInFluid}: after each such call its answer passes the hook. Each finds its point, or the test fails.
	 */
	private static Map<String, byte[]> hooked(Map<String, byte[]> classes, Form form) {
		Map<String, byte[]> hooked = new HashMap<>(classes);
		for (String owner : List.of(PLAYER, gui(form))) {
			ClassNode node = node(classes.get(owner));
			int found = 0;
			for (MethodNode method : node.methods) {
				if (method.name.startsWith("fabricated$")) continue;
				for (AbstractInsnNode insn : method.instructions.toArray()) {
					if (insn instanceof MethodInsnNode call && call.owner.equals(PLAYER) && call.name.equals("isEyeInFluid")) {
						method.instructions.insert(call, new MethodInsnNode(Opcodes.INVOKESTATIC, "com/example/Hook", "eyes", "(Z)Z", false));
						found++;
					}
				}
			}
			assertEquals(1, found, owner + ": the hook's point");
			ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
				@Override
				protected String getCommonSuperClass(String a, String b) {
					return "java/lang/Object";
				}
			};
			node.accept(writer);
			hooked.put(owner, writer.toByteArray());
		}
		return hooked;
	}

	private static int calls(MethodNode method, String name) {
		int n = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call && call.name.equals(name)) n++;
		}
		return n;
	}

	private static ClassLoader loader(Map<String, byte[]> classes) {
		return new ClassLoader(EyesInWaterTest.class.getClassLoader()) {
			@Override
			protected Class<?> findClass(String name) throws ClassNotFoundException {
				byte[] data = classes.get(name.replace('.', '/'));
				if (data == null) throw new ClassNotFoundException(name);
				return defineClass(name, data, 0, data.length);
			}
		};
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, 0);
		return node;
	}

	private static byte[] write(ClassNode node) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}
}
