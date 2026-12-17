package io.github.cmdralph.fabricated.core.translate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricated.core.accesswidener.AccessTransformerConverter;
import io.github.cmdralph.fabricated.core.archive.ArchiveException;
import io.github.cmdralph.fabricated.core.bytecode.Annotations;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricated.core.mixin.RestoredFields;

/**
 * CORPUS-64: a Fabric mod's read of a game field the platform keeps private becomes a call of the getter the platform
 * reads it through, as the game's own reads are ({@link PlatformDescriptor#privateFields}: NeoForge's coremods replace
 * {@code Biome.climateSettings}' reads with {@code getModifiedClimateSettings()}, the climate after biome modifiers).
 * A mod's access widener can't widen such a field, as the platform's loader then refuses the class
 * ({@link AccessTransformerConverter}), so the mod's read threw {@code IllegalAccessError} where it ran: Fabric
 * Seasons' biome temperature hook read {@code Biome.climateSettings} and crashed the 1.21.1 client in its world.
 *
 * <p>Only where the game's class has the getter, returning the field's type, as the platform's rule is. Left as they
 * are: a write of the field (the getter has no setter; it fails where it runs, as before), and the code of the mod's
 * mixins into the field's class, which reads the field from inside that class once applied (and where a mixin may be
 * the getter itself).
 *
 * <p>CORPUS-107: a read of a field the platform gave another type, by vanilla's type, likewise calls the getter
 * Fabricated's in-game mod adds for it, which returns what vanilla's field holds as vanilla's type
 * ({@link TranslationEnvironment#bridgedFields}), as the mod's accessors of the field do (CORPUS-37). Forge 47 keeps
 * holders in a brewing mix's {@code from} and {@code to}, and REI's default client plugin, reading {@code from} itself,
 * failed with {@code NoSuchFieldError}, so none of its later displays registered. Only where the game's class has no
 * field of that name and the mod's type, and has the getter returning that type. A write of such a field calls the
 * setter the in-game mod adds beside the getter, where it adds one (CORPUS-125): Forge 43 keeps a biome source's
 * possible biomes as a supplier of its own, and FrozenLib, in Wilder Wild, replaces vanilla's set as the server is made,
 * which threw {@code NoSuchFieldError} and stopped it.
 */
final class PrivateFieldReads {
	/**
	 * A field read through its getter: the field's owner, name and type as the mod reads it, the getter's name, whether
	 * the getter is Fabricated's bridge of a field the platform retyped, and the bridge's setter, which a write of the
	 * field calls, or null where there is none.
	 */
	record Read(String owner, String name, String desc, String getter, boolean bridge, String setter) {
		Key key() {
			return new Key(owner, new Member(name, desc));
		}
	}

	/** A field's name and descriptor, apart: joined at each use of a field, long ones took long (SEC-12). */
	private record Member(String name, String desc) {
	}

	/** A field as an instruction names it. */
	private record Key(String owner, Member member) {
	}

	private final ClassIndex game;
	private final Map<Key, Read> reads;
	/** The names and descriptors of the fields of {@link #reads}: a use of any other is the mod's to keep. */
	private final Set<Member> members = new HashSet<>();

	private PrivateFieldReads(ClassIndex game, Map<Key, Read> reads) {
		this.game = game;
		this.reads = reads;
		for (Key key : reads.keySet()) members.add(key.member());
	}

	/**
	 * The private fields the game's classes have with their getters, and the retyped fields with their bridges.
	 *
	 * @param privateFields {@code owner field} in runtime names to the getter's name ({@link PlatformDescriptor#privateFields})
	 * @param bridgedFields {@code owner field} in runtime names to the bridge's name ({@link TranslationEnvironment#bridgedFields})
	 */
	static PrivateFieldReads of(ClassIndex game, Map<String, String> privateFields, Map<String, String> bridgedFields) {
		Map<Key, Read> reads = new HashMap<>();
		if (game != null) {
			privateFields.forEach((field, getter) -> {
				int space = field.indexOf(' ');
				String owner = field.substring(0, space);
				String name = field.substring(space + 1);
				ClassIndex.ClassInfo info = game.get(owner);
				if (info == null) return;
				for (String member : info.fields().keySet()) {
					if (!member.startsWith(name + ":")) continue;
					String desc = member.substring(name.length() + 1);
					if (info.methodAccess(getter + "()" + desc) != null) {
						Read read = new Read(owner, name, desc, getter, false, null);
						reads.put(read.key(), read);
					}
				}
			});
			bridgedFields.forEach((field, bridge) -> {
				int space = field.indexOf(' ');
				String owner = field.substring(0, space);
				String name = field.substring(space + 1);
				ClassIndex.ClassInfo info = game.get(owner);
				if (info == null) return;
				String prefix = bridge + "()";
				String setter = RestoredFields.bridgeSetter(bridge);
				info.methods().forEach((method, access) -> {
					if (!method.startsWith(prefix) || !instancePublic(access)) return;
					String desc = method.substring(prefix.length());
					// The platform's field keeps the mod's type here: nothing to bridge.
					if (info.fieldAccess(name + ":" + desc) != null) return;
					Integer set = info.methodAccess(setter + "(" + desc + ")V");
					Read read = new Read(owner, name, desc, bridge, true, set != null && instancePublic(set) ? setter : null);
					reads.put(read.key(), read);
				});
			});
		}
		return new PrivateFieldReads(game, Map.copyOf(reads));
	}

	private static boolean instancePublic(int access) {
		return (access & Opcodes.ACC_STATIC) == 0 && (access & Opcodes.ACC_PUBLIC) != 0;
	}

	boolean isEmpty() {
		return reads.isEmpty();
	}

	/**
	 * Rewrites the reads in the mod's classes, and the writes of a bridged field with a setter, putting each class it
	 * changes in {@code target}.
	 *
	 * @param target  where the mod's classes as translated are, and the changed ones go
	 * @param entries the mod's file names
	 * @param read    the mod's files as they are, for one {@code target} doesn't have
	 * @return the report's notes
	 */
	List<String> apply(Map<String, byte[]> target, Iterable<String> entries, ModTranslator.FileView read) throws ArchiveException {
		if (reads.isEmpty()) return List.of();
		List<String> names = new ArrayList<>();
		entries.forEach(names::add);
		List<byte[]> fieldNames = reads.values().stream().map(r -> r.name().getBytes(StandardCharsets.UTF_8)).toList();
		Comparator<Read> byField = Comparator.comparing(Read::owner).thenComparing(Read::name).thenComparing(Read::desc);
		Map<Read, Set<String>> readers = new TreeMap<>(byField);
		Map<Read, Set<String>> writers = new TreeMap<>(byField);
		Set<String> classFiles = new HashSet<>(names);
		Map<String, Optional<Outline>> outlines = new HashMap<>();
		Function<String, Outline> ownClasses = internal -> outlines.computeIfAbsent(internal, n -> Optional.ofNullable(
				classFiles.contains(n + ".class") ? outline(target.containsKey(n + ".class") ? target.get(n + ".class") : readQuietly(read, n + ".class")) : null))
				.orElse(null);
		for (String name : names) {
			if (!name.endsWith(".class") || name.startsWith("META-INF/")) continue;
			byte[] data = target.containsKey(name) ? target.get(name) : read.read(name);
			// Only a class naming a field's name can read it.
			if (data == null || fieldNames.stream().noneMatch(field -> Annotations.mentions(data, field))) continue;
			ClassNode node = new ClassNode();
			try {
				new ClassReader(data).accept(node, 0);
			} catch (RuntimeException e) {
				continue;
			}
			if (rewrite(node, readers, writers, ownClasses)) {
				// The getter's or setter's call takes the read's or write's place on the stack, so the frames and maximums stand.
				ClassWriter writer = new ClassWriter(0);
				node.accept(writer);
				target.put(name, writer.toByteArray());
			}
		}
		List<String> notes = new ArrayList<>();
		readers.forEach((r, classes) -> {
			notes.add(classes.size() + " class(es) read " + r.owner().replace('/', '.') + "." + r.name() + (r.bridge()
					? ", which the platform gave another type; they read it as vanilla's type through Fabricated's " + r.getter() + "(): "
					: ", which the platform keeps private; they read it through its " + r.getter() + "(), as the game's own code does: ")
					+ String.join(", ", classes));
		});
		writers.forEach((r, classes) -> {
			notes.add(classes.size() + " class(es) write " + r.owner().replace('/', '.') + "." + r.name() + ", which the platform gave another type;"
					+ " they write it as vanilla's type through Fabricated's " + r.setter() + "(): " + String.join(", ", classes));
		});
		return notes;
	}

	/** A class of the mod's jar as {@link #resolve} reads it: its superclass, and its own fields of the {@link #members}. */
	private record Outline(String superName, Set<Member> fields) {
	}

	private Outline outline(ClassNode node) {
		Set<Member> fields = new HashSet<>();
		for (FieldNode f : node.fields) {
			Member member = new Member(f.name, f.desc);
			if (members.contains(member)) fields.add(member);
		}
		return new Outline(node.superName, fields);
	}

	private Outline outline(byte[] data) {
		if (data == null) return null;
		try {
			ClassNode node = new ClassNode();
			new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return outline(node);
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static byte[] readQuietly(ModTranslator.FileView read, String name) {
		try {
			return read.read(name);
		} catch (ArchiveException e) {
			return null;
		}
	}

	/**
	 * The private field an instruction naming {@code field} reads, found as the JVM finds it: in the class it names, or a superclass that
	 * doesn't declare the field itself (a read through a subclass of {@code Structure}, or one of the mod's own, from
	 * that class or another of the mod's jar, names the subclass: {@code ownClasses}, the jar's classes by internal
	 * name). Null when it reads none.
	 */
	private Read resolve(Key field, Function<String, Outline> ownClasses) {
		Member member = field.member();
		String gameMember = member.name() + ":" + member.desc();
		String owner = field.owner();
		for (int depth = 0; owner != null && depth < 64; depth++) {
			Read r = reads.get(new Key(owner, member));
			if (r != null) return r;
			ClassIndex.ClassInfo info = game.get(owner);
			if (info == null) {
				// A class of the mod's own, this one or another of its jar's, whose superclass may be the game's.
				Outline own = ownClasses.apply(owner);
				if (own == null || own.fields().contains(member)) return null;
				owner = own.superName();
				continue;
			}
			if (info.fields().containsKey(gameMember)) return null;
			owner = info.superName();
		}
		return null;
	}

	/** Rewrites {@code node}'s reads and bridged writes, adding it to {@code readers} or {@code writers} by field; whether it changed. */
	private boolean rewrite(ClassNode node, Map<Read, Set<String>> readers, Map<Read, Set<String>> writers, Function<String, Outline> ownClasses) {
		List<String> mixinTargets = ModTranslator.mixinTargets(node);
		Function<Read, Set<String>> classes = k -> new TreeSet<>();
		Outline self = outline(node);
		Map<Key, Optional<Read>> resolved = new HashMap<>();
		Function<String, Outline> outlines = name -> name.equals(node.name) ? self : ownClasses.apply(name);
		boolean changed = false;
		for (MethodNode method : node.methods) {
			for (AbstractInsnNode insn : method.instructions.toArray()) {
				boolean write = insn.getOpcode() == Opcodes.PUTFIELD;
				if (insn.getOpcode() != Opcodes.GETFIELD && !write) continue;
				FieldInsnNode field = (FieldInsnNode) insn;
				Member member = new Member(field.name, field.desc);
				if (!members.contains(member)) continue;
				Read r = resolved.computeIfAbsent(new Key(field.owner, member), k -> Optional.ofNullable(resolve(k, outlines))).orElse(null);
				if (r == null || mixinTargets.contains(r.owner()) || write && r.setter() == null) continue;
				method.instructions.set(insn, write ? new MethodInsnNode(Opcodes.INVOKEVIRTUAL, r.owner(), r.setter(), "(" + r.desc() + ")V", false)
						: new MethodInsnNode(Opcodes.INVOKEVIRTUAL, r.owner(), r.getter(), "()" + r.desc(), false));
				(write ? writers : readers).computeIfAbsent(r, classes).add(node.name.replace('/', '.'));
				changed = true;
			}
		}
		return changed;
	}
}
