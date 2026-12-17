package io.github.cmdralph.fabricated.mixinmeta;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.ITargetClassContext;

import io.github.cmdralph.fabricated.core.bytecode.LinkageChecker;
import io.github.cmdralph.fabricated.core.mixin.AbsentClasses;

/**
 * Tells Mixin and the platform's class writer of the classes Fabric mods' mixins name that aren't in the game, as both
 * stop on them (CORPUS-132, {@link AbsentClasses}): a mixin using an optional mod's class only where that mod is
 * installed, which applies on Fabric. Before Mixin applies a class's mixins, each class it finds nowhere that a Fabric
 * mod's mixin among them names, or one of its nested classes, or the target where it is a Fabric mod's class, gets
 * {@link AbsentClasses#placeholder} in Mixin's cache of class metadata, where Mixin finds it as it merges the mixin, and
 * an entry in the class writer's, as a class extending {@code Object}. So does one a Fabric mod's class they name extends
 * or implements, which the writer looks up with it. The class itself stays absent.
 *
 * <p>A class that is there, in any mod, is never replaced: Mixin is asked for it first. A class Fabric has and this
 * platform lacks is left alone ({@link AbsentClasses#onFabric}). No other mod's mixins are read, but both caches are the
 * whole game's: one naming a class a Fabric mod's named before it applies too. The caches are private: one that can't be
 * reached is left as it is, and the log says so. Every platform registers this: every version's class writer looks such
 * classes up, and so does the Mixin of every Forge version and of NeoForge 21.1 and 21.11; the metadata changes nothing
 * for NeoForge's from 26.1 on.
 */
public final class AbsentClassMetadata implements IExtension {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated");
	private static final String OBJECT = "java/lang/Object";

	private final Predicate<String> fabricMods;
	private final boolean clientSide;
	private final String classWriter;
	/** The classes looked for already; Mixin calls the extension in its transformer's lock. */
	private final Set<String> known = new HashSet<>();
	private boolean opened;
	/** {@code TargetClassContext.mixins}, the mixins Mixin is about to apply to the class; null where it can't be read, and nothing is done. */
	private Field applying;
	/** {@code ClassInfo.fromClassNode}, which puts the metadata in Mixin's cache. */
	private Method fromClassNode;
	/** The class writer's caches, by class: its superclass, all it extends and implements, and whether it is an interface; or null. */
	private Map<String, String> parents;
	private Map<String, Set<String>> hierarchies;
	private Map<String, Boolean> interfaces;

	/**
	 * @param fabricMods  whether a class (internal name) is a loaded Fabric mod's
	 * @param clientSide  whether the game is a client, not a dedicated server
	 * @param classWriter the class of the platform's class writer, ModLauncher's or FML's {@code TransformerClassWriter}
	 */
	public AbsentClassMetadata(Predicate<String> fabricMods, boolean clientSide, String classWriter) {
		this.fabricMods = fabricMods;
		this.clientSide = clientSide;
		this.classWriter = classWriter;
	}

	@Override
	public boolean checkActive(MixinEnvironment environment) {
		return true;
	}

	@Override
	public void preApply(ITargetClassContext context) {
		if (!opened) open(context);
		if (applying == null) return;
		try {
			for (Object mixin : (Iterable<?>) applying.get(context)) {
				if (!(mixin instanceof IMixinInfo info) || !fabricMods.test(info.getClassName().replace('.', '/'))) continue;
				ClassNode node = info.getClassNode(ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
				Set<String> named = AbsentClasses.namedBy(node);
				addNestedClasses(node, named, new HashSet<>());
				addAbsent("Mixin", info.getClassName(), named);
			}
			ClassNode target = context.getClassNode();
			if (fabricMods.test(target.name)) addAbsent("Class", target.name.replace('/', '.'), AbsentClasses.namedBy(target));
		} catch (ReflectiveOperationException | RuntimeException e) {
			applying = null;
			LOGGER.warn("Fabricated stops telling Mixin of the classes Fabric mods' mixins name that aren't installed: the game stops where a mixin uses"
					+ " one (CORPUS-132)", e);
		}
	}

	/** Opens the private caches, the first time. */
	private void open(ITargetClassContext context) {
		opened = true;
		try {
			fromClassNode = ClassInfo.class.getDeclaredMethod("fromClassNode", ClassNode.class);
			fromClassNode.setAccessible(true);
			Field mixins = context.getClass().getDeclaredField("mixins");
			mixins.setAccessible(true);
			applying = mixins;
		} catch (ReflectiveOperationException | RuntimeException e) {
			LOGGER.warn("Fabricated can't tell this Mixin of the classes Fabric mods' mixins name that aren't installed ({}): the game stops where a mixin"
					+ " uses one (CORPUS-132)", e.toString());
			return;
		}
		try {
			Class<?> writer = Class.forName(classWriter, true, AbsentClassMetadata.class.getClassLoader());
			parents = cache(writer, "CLASS_PARENTS");
			interfaces = cache(writer, "IS_INTERFACE");
			hierarchies = cache(writer, "CLASS_HIERARCHIES");
		} catch (ReflectiveOperationException | RuntimeException e) {
			LOGGER.warn("Fabricated can't tell the platform's class writer of the classes Fabric mods' mixins name that aren't installed ({}): the game stops"
					+ " where a mixin keeps an object of one where another path keeps something else (CORPUS-132)", e.toString());
		}
	}

	@SuppressWarnings("unchecked")
	private static <V> Map<String, V> cache(Class<?> writer, String name) throws ReflectiveOperationException {
		Field field = writer.getDeclaredField(name);
		field.setAccessible(true);
		return (Map<String, V>) field.get(null);
	}

	/** Adds what the nested classes of a mixin name, which Mixin copies beside the target and the writer writes as it does the target. */
	private static void addNestedClasses(ClassNode node, Set<String> named, Set<String> read) {
		for (InnerClassNode inner : node.innerClasses) {
			if (!inner.name.startsWith(node.name + "$") || !read.add(inner.name)) continue;
			ClassReader file = file(inner.name);
			if (file == null) continue;
			ClassNode nested = new ClassNode();
			file.accept(nested, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			named.addAll(AbsentClasses.namedBy(nested));
			addNestedClasses(nested, named, read);
		}
	}

	private void addAbsent(String kind, String by, Set<String> named) throws ReflectiveOperationException {
		Set<String> found = new TreeSet<>();
		Deque<String> left = new ArrayDeque<>(named);
		while (!left.isEmpty()) {
			String name = left.remove();
			if (!known.add(name) || AbsentClasses.onFabric(name, clientSide)) continue;
			if (there(name)) {
				ClassReader file = fabricMods.test(name) ? file(name) : null;
				if (file == null) continue;
				if (file.getSuperName() != null) left.add(file.getSuperName());
				left.addAll(List.of(file.getInterfaces()));
				continue;
			}
			fromClassNode.invoke(null, AbsentClasses.placeholder(name));
			if (hierarchies != null) {
				parents.put(name, OBJECT);
				interfaces.put(name, false);
				// Without the class itself: it must be no class's common superclass, or the JVM would look it up to verify the frame.
				hierarchies.put(name, Set.of(OBJECT));
			}
			found.add(name.replace('/', '.'));
		}
		if (!found.isEmpty()) {
			LOGGER.info("{} {} uses {}, not in this game: Fabricated keeps Mixin and the class writer from stopping on it, so the mixins apply as on Fabric,"
					+ " where that code only runs with the mod that has it (CORPUS-132)", kind, by, String.join(", ", found));
		}
	}

	/**
	 * Whether the game has the class: by its file first, so that Mixin reads no class here it wouldn't have read. A client's
	 * class may have its file on a dedicated server, where the platform refuses to load it: Mixin is asked for that one.
	 */
	private boolean there(String name) {
		if (ClassInfo.fromCache(name) != null) return true;
		boolean mayBeRefused = !clientSide && LinkageChecker.isClientName(name);
		return !mayBeRefused && AbsentClassMetadata.class.getClassLoader().getResource(name + ".class") != null || ClassInfo.forName(name) != null;
	}

	/** The class as its mod's jar has it, or null where that can't be read. */
	private static ClassReader file(String name) {
		try (InputStream in = AbsentClassMetadata.class.getClassLoader().getResourceAsStream(name + ".class")) {
			return in == null ? null : new ClassReader(in);
		} catch (IOException | RuntimeException e) {
			LOGGER.debug("Could not read {}", name, e);
			return null;
		}
	}

	@Override
	public void postApply(ITargetClassContext context) {
	}

	@Override
	public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
	}
}
