package io.github.cmdralph.fabricated.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;

import io.github.cmdralph.fabricated.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricated.core.bytecode.ClassIndex;

class PlatformRenamesTest {
	private static final String TYPE = "net/neoforged/fml/config/ModConfig$Type";
	private static final ClassIndex NO_GAME = new ClassIndex(ClassBytesSource.EMPTY);

	private static byte[] enumWith(String... constants) {
		ClassWriter cw = new ClassWriter(0);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ENUM, TYPE, null, "java/lang/Enum", null);
		for (String c : constants) cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_ENUM, c, "L" + TYPE + ";", null, null).visitEnd();
		cw.visitEnd();
		return cw.toByteArray();
	}

	/** A mod class reading {@code ModConfig.Type.SERVER}. */
	private static byte[] user() {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/Config", null, "java/lang/Object", null);
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_STATIC, "type", "()Ljava/lang/Object;", null, null);
		mv.visitCode();
		mv.visitFieldInsn(Opcodes.GETSTATIC, TYPE, "SERVER", "L" + TYPE + ";");
		mv.visitInsn(Opcodes.ARETURN);
		mv.visitMaxs(0, 0);
		mv.visitEnd();
		cw.visitEnd();
		return cw.toByteArray();
	}

	@Test
	void renamesTheConfigTypesFml12Renamed() {
		PlatformRenames renames = PlatformRenames.of(Map.of(TYPE, enumWith("LOCAL", "CLIENT", "SYNCED", "STARTUP"))::get, NO_GAME, true);
		ClassNode node = new ClassNode();
		new ClassReader(renames.apply(user(), new HashSet<>())).accept(node, 0);
		FieldInsnNode read = (FieldInsnNode) node.methods.getFirst().instructions.getFirst();
		assertEquals("SYNCED", read.name);
	}

	@Test
	void leavesModsAloneWhereTheOldNamesExist() {
		PlatformRenames renames = PlatformRenames.of(Map.of(TYPE, enumWith("COMMON", "CLIENT", "SERVER", "STARTUP"))::get, NO_GAME, true);
		assertNull(renames.apply(user(), new HashSet<>()));
	}

	private static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
	private static final String CONFIG_SCREEN = "net/neoforged/neoforge/client/gui/ConfigurationScreen";
	private static final String CONTAINER = "net/neoforged/fml/ModContainer";
	private static final String FILTER = "net/neoforged/neoforge/client/gui/ConfigurationScreen$ConfigurationSectionScreen$Filter";
	private static final String FABRIC_CONTAINER = "net/fabricmc/loader/api/ModContainer";
	private static final String PORT = "fuzs/forgeconfigapiport/fabric/";
	private static final String PORT_SCREEN = PORT + "neoforge/client/gui/ConfigurationScreen";
	private static final String PORT_FILTER = PORT_SCREEN + "$ConfigurationSectionScreen$Filter";
	private static final String BRIDGE = "io/github/cmdralph/fabricated/neoforge/config/ForgeConfigApiPortBridge";
	private static final String SCREENS = "io/github/cmdralph/fabricated/neoforge/config/ForgeConfigApiPortScreens";

	/** Stand-ins: NeoForge's constructors take (container, parent[, filter]) and store them; the container holds an id. */
	private static Map<String, byte[]> platform() {
		ClassWriter screen = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		screen.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SCREEN, null, "java/lang/Object", null);
		constructor(screen, "java/lang/Object", "()V");
		ClassWriter filter = new ClassWriter(0);
		filter.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, FILTER, null, "java/lang/Object", null);
		ClassWriter container = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		container.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, CONTAINER, null, "java/lang/Object", null);
		container.visitField(Opcodes.ACC_PUBLIC, "id", "Ljava/lang/String;", null, null).visitEnd();
		MethodVisitor init = container.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
		init.visitCode();
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitVarInsn(Opcodes.ALOAD, 1);
		init.visitFieldInsn(Opcodes.PUTFIELD, CONTAINER, "id", "Ljava/lang/String;");
		init.visitInsn(Opcodes.RETURN);
		init.visitMaxs(0, 0);
		init.visitEnd();
		ClassWriter bridge = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		bridge.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "io/github/cmdralph/fabricated/neoforge/config/ForgeConfigApiPortBridge", null, "java/lang/Object", null);
		MethodVisitor of = bridge.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "modContainer", "(Ljava/lang/String;)L" + CONTAINER + ";", null, null);
		of.visitCode();
		of.visitTypeInsn(Opcodes.NEW, CONTAINER);
		of.visitInsn(Opcodes.DUP);
		of.visitVarInsn(Opcodes.ALOAD, 0);
		of.visitMethodInsn(Opcodes.INVOKESPECIAL, CONTAINER, "<init>", "(Ljava/lang/String;)V", false);
		of.visitInsn(Opcodes.ARETURN);
		of.visitMaxs(0, 0);
		of.visitEnd();
		ClassWriter config = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		config.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, CONFIG_SCREEN, null, SCREEN, null);
		config.visitField(Opcodes.ACC_PUBLIC, "container", "L" + CONTAINER + ";", null, null).visitEnd();
		config.visitField(Opcodes.ACC_PUBLIC, "parent", "L" + SCREEN + ";", null, null).visitEnd();
		config.visitField(Opcodes.ACC_PUBLIC, "filter", "Ljava/lang/Object;", null, null).visitEnd();
		for (boolean withFilter : new boolean[] {false, true}) {
			MethodVisitor c = config.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(L" + CONTAINER + ";L" + SCREEN + ";" + (withFilter ? "L" + FILTER + ";" : "") + ")V", null, null);
			c.visitCode();
			c.visitVarInsn(Opcodes.ALOAD, 0);
			c.visitMethodInsn(Opcodes.INVOKESPECIAL, SCREEN, "<init>", "()V", false);
			c.visitVarInsn(Opcodes.ALOAD, 0);
			c.visitVarInsn(Opcodes.ALOAD, 1);
			c.visitFieldInsn(Opcodes.PUTFIELD, CONFIG_SCREEN, "container", "L" + CONTAINER + ";");
			c.visitVarInsn(Opcodes.ALOAD, 0);
			c.visitVarInsn(Opcodes.ALOAD, 2);
			c.visitFieldInsn(Opcodes.PUTFIELD, CONFIG_SCREEN, "parent", "L" + SCREEN + ";");
			if (withFilter) {
				c.visitVarInsn(Opcodes.ALOAD, 0);
				c.visitVarInsn(Opcodes.ALOAD, 3);
				c.visitFieldInsn(Opcodes.PUTFIELD, CONFIG_SCREEN, "filter", "Ljava/lang/Object;");
			}
			c.visitInsn(Opcodes.RETURN);
			c.visitMaxs(0, 0);
			c.visitEnd();
		}
		// Version 6's: the Fabric mod's Fabric container, which holds the id the same way.
		ClassWriter fabric = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		fabric.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, FABRIC_CONTAINER, null, "java/lang/Object", null);
		fabric.visitField(Opcodes.ACC_PUBLIC, "id", "Ljava/lang/String;", null, null).visitEnd();
		MethodVisitor fabricInit = fabric.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
		fabricInit.visitCode();
		fabricInit.visitVarInsn(Opcodes.ALOAD, 0);
		fabricInit.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
		fabricInit.visitVarInsn(Opcodes.ALOAD, 0);
		fabricInit.visitVarInsn(Opcodes.ALOAD, 1);
		fabricInit.visitFieldInsn(Opcodes.PUTFIELD, FABRIC_CONTAINER, "id", "Ljava/lang/String;");
		fabricInit.visitInsn(Opcodes.RETURN);
		fabricInit.visitMaxs(0, 0);
		fabricInit.visitEnd();
		MethodVisitor ofFabric = bridge.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "modContainer", "(L" + FABRIC_CONTAINER + ";)L" + CONTAINER + ";", null, null);
		ofFabric.visitCode();
		ofFabric.visitTypeInsn(Opcodes.NEW, CONTAINER);
		ofFabric.visitInsn(Opcodes.DUP);
		ofFabric.visitVarInsn(Opcodes.ALOAD, 0);
		ofFabric.visitFieldInsn(Opcodes.GETFIELD, FABRIC_CONTAINER, "id", "Ljava/lang/String;");
		ofFabric.visitMethodInsn(Opcodes.INVOKESPECIAL, CONTAINER, "<init>", "(Ljava/lang/String;)V", false);
		ofFabric.visitInsn(Opcodes.ARETURN);
		ofFabric.visitMaxs(0, 0);
		ofFabric.visitEnd();
		ClassWriter screens = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		screens.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SCREENS, null, "java/lang/Object", null);
		MethodVisitor factory6 = screens.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "configurationScreen",
				"(L" + FABRIC_CONTAINER + ";L" + SCREEN + ";)L" + CONFIG_SCREEN + ";", null, null);
		factory6.visitCode();
		factory6.visitTypeInsn(Opcodes.NEW, CONFIG_SCREEN);
		factory6.visitInsn(Opcodes.DUP);
		factory6.visitVarInsn(Opcodes.ALOAD, 0);
		factory6.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "modContainer", "(L" + FABRIC_CONTAINER + ";)L" + CONTAINER + ";", false);
		factory6.visitVarInsn(Opcodes.ALOAD, 1);
		factory6.visitMethodInsn(Opcodes.INVOKESPECIAL, CONFIG_SCREEN, "<init>", "(L" + CONTAINER + ";L" + SCREEN + ";)V", false);
		factory6.visitInsn(Opcodes.ARETURN);
		factory6.visitMaxs(0, 0);
		factory6.visitEnd();
		MethodVisitor factory = screens.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "configurationScreen",
				"(Ljava/lang/String;L" + SCREEN + ";)L" + CONFIG_SCREEN + ";", null, null);
		factory.visitCode();
		factory.visitTypeInsn(Opcodes.NEW, CONFIG_SCREEN);
		factory.visitInsn(Opcodes.DUP);
		factory.visitVarInsn(Opcodes.ALOAD, 0);
		factory.visitMethodInsn(Opcodes.INVOKESTATIC, "io/github/cmdralph/fabricated/neoforge/config/ForgeConfigApiPortBridge", "modContainer",
				"(Ljava/lang/String;)L" + CONTAINER + ";", false);
		factory.visitVarInsn(Opcodes.ALOAD, 1);
		factory.visitMethodInsn(Opcodes.INVOKESPECIAL, CONFIG_SCREEN, "<init>", "(L" + CONTAINER + ";L" + SCREEN + ";)V", false);
		factory.visitInsn(Opcodes.ARETURN);
		factory.visitMaxs(0, 0);
		factory.visitEnd();
		return Map.of(SCREEN, screen.toByteArray(), FILTER, filter.toByteArray(), CONTAINER, container.toByteArray(),
				BRIDGE, bridge.toByteArray(), CONFIG_SCREEN, config.toByteArray(), SCREENS, screens.toByteArray(), FABRIC_CONTAINER, fabric.toByteArray());
	}

	private static void constructor(ClassWriter cw, String superName, String desc) {
		MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", desc, null, null);
		init.visitCode();
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
		init.visitInsn(Opcodes.RETURN);
		init.visitMaxs(0, 0);
		init.visitEnd();
	}

	/** A mod class opening Forge Config API Port's screen: {@code new ConfigurationScreen("mod_id", parent[, filter])}. */
	private static byte[] screenUser() {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/Screens", null, "java/lang/Object", null);
		for (boolean withFilter : new boolean[] {false, true}) {
			MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, withFilter ? "filtered" : "plain",
					"(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", null, null);
			mv.visitCode();
			mv.visitTypeInsn(Opcodes.NEW, CONFIG_SCREEN);
			mv.visitInsn(Opcodes.DUP);
			mv.visitLdcInsn("mod_id");
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitTypeInsn(Opcodes.CHECKCAST, SCREEN);
			if (withFilter) {
				mv.visitVarInsn(Opcodes.ALOAD, 1);
				mv.visitTypeInsn(Opcodes.CHECKCAST, FILTER);
			}
			mv.visitMethodInsn(Opcodes.INVOKESPECIAL, CONFIG_SCREEN, "<init>",
					"(Ljava/lang/String;L" + SCREEN + ";" + (withFilter ? "L" + FILTER + ";" : "") + ")V", false);
			mv.visitInsn(Opcodes.ARETURN);
			mv.visitMaxs(0, 0);
			mv.visitEnd();
		}
		// ConfigurationScreen::new as the port's (modId, parent) factory, applied
		MethodVisitor ref = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "referenced",
				"(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", null, null);
		ref.visitCode();
		ref.visitInvokeDynamicInsn("apply", "()Ljava/util/function/BiFunction;", new org.objectweb.asm.Handle(Opcodes.H_INVOKESTATIC,
				"java/lang/invoke/LambdaMetafactory", "metafactory",
				"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false),
				org.objectweb.asm.Type.getType("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
				new org.objectweb.asm.Handle(Opcodes.H_NEWINVOKESPECIAL, CONFIG_SCREEN, "<init>", "(Ljava/lang/String;L" + SCREEN + ";)V", false),
				org.objectweb.asm.Type.getType("(Ljava/lang/String;L" + SCREEN + ";)L" + SCREEN + ";"));
		ref.visitLdcInsn("mod_id");
		ref.visitVarInsn(Opcodes.ALOAD, 0);
		ref.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/BiFunction", "apply",
				"(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", true);
		ref.visitInsn(Opcodes.ARETURN);
		ref.visitMaxs(0, 0);
		ref.visitEnd();
		cw.visitEnd();
		return cw.toByteArray();
	}

	/** On Forge the port's own jar loads, with its own screen taking the id, and Fabricated's factories aren't there (REPL-1). */
	@Test
	void forgeConfigApiPortScreensAreLeftAloneWhereThePlatformDoesNotProvideThePort() {
		assertNull(PlatformRenames.of(Map.<String, byte[]>of()::get, NO_GAME, false).apply(screenUser(), new HashSet<>()));
	}

	@Test
	void forgeConfigApiPortScreensGetTheModsContainer() throws Exception {
		byte[] adapted = PlatformRenames.of(Map.<String, byte[]>of()::get, NO_GAME, true).apply(screenUser(), new HashSet<>());
		Map<String, byte[]> classes = new java.util.HashMap<>(platform());
		classes.put("com/example/Screens", adapted);
		ClassLoader loader = new ClassLoader(null) {
			@Override
			protected Class<?> findClass(String name) throws ClassNotFoundException {
				byte[] data = classes.get(name.replace('.', '/'));
				if (data == null) throw new ClassNotFoundException(name);
				return defineClass(name, data, 0, data.length);
			}
		};
		Class<?> screens = loader.loadClass("com.example.Screens");
		Object parent = loader.loadClass(SCREEN.replace('/', '.')).getConstructor().newInstance();
		Object filter = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {loader.loadClass(FILTER.replace('/', '.'))}, (p, m, a) -> null);
		for (String method : new String[] {"plain", "filtered", "referenced"}) {
			Object screen = screens.getMethod(method, Object.class, Object.class).invoke(null, parent, filter);
			Object container = screen.getClass().getField("container").get(screen);
			assertEquals("mod_id", container.getClass().getField("id").get(container));
			assertSame(parent, screen.getClass().getField("parent").get(screen));
			if (method.equals("filtered")) assertSame(filter, screen.getClass().getField("filter").get(screen));
		}
	}

	/**
	 * A mod class opening version 6 of the port's screen: {@code new ConfigurationScreen(container, parent[, filter])}, the
	 * same as a factory reference to the constructor, all with the Fabric mod's Fabric container.
	 */
	private static byte[] screenUser6() {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/Screens6", null, "java/lang/Object", null);
		for (boolean withFilter : new boolean[] {false, true}) {
			MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, withFilter ? "filtered" : "plain",
					"(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", null, null);
			mv.visitCode();
			mv.visitTypeInsn(Opcodes.NEW, PORT_SCREEN);
			mv.visitInsn(Opcodes.DUP);
			mv.visitVarInsn(Opcodes.ALOAD, 0);
			mv.visitTypeInsn(Opcodes.CHECKCAST, FABRIC_CONTAINER);
			mv.visitVarInsn(Opcodes.ALOAD, 1);
			mv.visitTypeInsn(Opcodes.CHECKCAST, SCREEN);
			if (withFilter) {
				mv.visitVarInsn(Opcodes.ALOAD, 2);
				mv.visitTypeInsn(Opcodes.CHECKCAST, PORT_FILTER);
			}
			mv.visitMethodInsn(Opcodes.INVOKESPECIAL, PORT_SCREEN, "<init>",
					"(L" + FABRIC_CONTAINER + ";L" + SCREEN + ";" + (withFilter ? "L" + PORT_FILTER + ";" : "") + ")V", false);
			mv.visitInsn(Opcodes.ARETURN);
			mv.visitMaxs(0, 0);
			mv.visitEnd();
		}
		// ConfigurationScreen::new as the port's (container, parent) factory, applied
		MethodVisitor ref = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "referenced",
				"(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", null, null);
		ref.visitCode();
		ref.visitInvokeDynamicInsn("apply", "()Ljava/util/function/BiFunction;", new org.objectweb.asm.Handle(Opcodes.H_INVOKESTATIC,
				"java/lang/invoke/LambdaMetafactory", "metafactory",
				"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false),
				org.objectweb.asm.Type.getType("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
				new org.objectweb.asm.Handle(Opcodes.H_NEWINVOKESPECIAL, PORT_SCREEN, "<init>", "(L" + FABRIC_CONTAINER + ";L" + SCREEN + ";)V", false),
				org.objectweb.asm.Type.getType("(L" + FABRIC_CONTAINER + ";L" + SCREEN + ";)L" + SCREEN + ";"));
		ref.visitVarInsn(Opcodes.ALOAD, 0);
		ref.visitVarInsn(Opcodes.ALOAD, 1);
		ref.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/BiFunction", "apply",
				"(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", true);
		ref.visitInsn(Opcodes.ARETURN);
		ref.visitMaxs(0, 0);
		ref.visitEnd();
		cw.visitEnd();
		return cw.toByteArray();
	}

	/**
	 * Version 6 of the port's screen takes the Fabric container (Minecraft 26.4's): its references are NeoForge's screen,
	 * made with the NeoForge container Fabricated finds for the Fabric one, by the constructor and a reference to it.
	 */
	@Test
	void forgeConfigApiPortScreensOfVersion6GetTheModsNeoForgeContainer() throws Exception {
		Map<String, byte[]> classes = new java.util.HashMap<>(platform());
		byte[] adapted = PlatformRenames.of(classes::get, NO_GAME, true).apply(screenUser6(), new HashSet<>());
		assertNotNull(adapted);
		classes.put("com/example/Screens6", adapted);
		ClassLoader loader = new ClassLoader(null) {
			@Override
			protected Class<?> findClass(String name) throws ClassNotFoundException {
				byte[] data = classes.get(name.replace('.', '/'));
				if (data == null) throw new ClassNotFoundException(name);
				return defineClass(name, data, 0, data.length);
			}
		};
		Class<?> screens = loader.loadClass("com.example.Screens6");
		Object fabric = loader.loadClass(FABRIC_CONTAINER.replace('/', '.')).getConstructor(String.class).newInstance("mod_id");
		Object parent = loader.loadClass(SCREEN.replace('/', '.')).getConstructor().newInstance();
		Object filter = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {loader.loadClass(FILTER.replace('/', '.'))}, (p, m, a) -> null);
		for (String method : new String[] {"plain", "filtered", "referenced"}) {
			Object screen = screens.getMethod(method, Object.class, Object.class, Object.class).invoke(null, fabric, parent, filter);
			assertEquals(CONFIG_SCREEN.replace('/', '.'), screen.getClass().getName());
			Object container = screen.getClass().getField("container").get(screen);
			assertEquals(CONTAINER.replace('/', '.'), container.getClass().getName());
			assertEquals("mod_id", container.getClass().getField("id").get(container));
			assertSame(parent, screen.getClass().getField("parent").get(screen));
			if (method.equals("filtered")) assertSame(filter, screen.getClass().getField("filter").get(screen));
		}
	}

	/** NeoForge's screen is in the game's classes, FML's config classes the platform's libraries': either is found. */
	@Test
	void versionSixScreensAreNeoForgesWhereTheGameHasIt() {
		ClassNode node = new ClassNode();
		new ClassReader(PlatformRenames.of(Map.<String, byte[]>of()::get, new ClassIndex(platform()::get), true).apply(screenUser6(), new HashSet<>())).accept(node, 0);
		assertTrue(node.methods.stream().flatMap(m -> java.util.stream.StreamSupport.stream(m.instructions.spliterator(), false))
				.anyMatch(i -> i instanceof org.objectweb.asm.tree.MethodInsnNode call && call.owner.equals(CONFIG_SCREEN)));
	}

	/** Without the platform's screen (Forge's), version 6's constructor is left as it is, naming the port's own class. */
	@Test
	void forgeConfigApiPortScreensOfVersion6AreLeftAloneWhereThePlatformHasNone() {
		assertNull(PlatformRenames.of(Map.<String, byte[]>of()::get, NO_GAME, true).apply(screenUser6(), new HashSet<>()));
		assertNull(PlatformRenames.of(platform()::get, NO_GAME, false).apply(screenUser6(), new HashSet<>()));
	}

	private static final String CONFIG = "net/neoforged/fml/config/";
	private static final String PORT_CONFIG = PORT + "fml/config/";

	/** A mod class using version 6's config types: {@code ModConfig.Type.LOCAL}, a config's type and {@code ModConfigs}, and the tracker. */
	private static byte[] configUser() {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/Configs", null, "java/lang/Object", null);
		MethodVisitor mv = cw.visitMethod(Opcodes.ACC_STATIC, "use", "(L" + PORT_CONFIG + "ModConfig;)Ljava/lang/Object;", null, null);
		mv.visitCode();
		mv.visitFieldInsn(Opcodes.GETSTATIC, PORT_CONFIG + "ModConfig$Type", "LOCAL", "L" + PORT_CONFIG + "ModConfig$Type;");
		mv.visitInsn(Opcodes.POP);
		mv.visitVarInsn(Opcodes.ALOAD, 0);
		mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PORT_CONFIG + "ModConfig", "getType", "()L" + PORT_CONFIG + "ModConfig$Type;", false);
		mv.visitMethodInsn(Opcodes.INVOKESTATIC, PORT_CONFIG + "ModConfigs", "getConfigSet", "(L" + PORT_CONFIG + "ModConfig$Type;)Ljava/util/Set;", false);
		mv.visitInsn(Opcodes.POP);
		mv.visitFieldInsn(Opcodes.GETSTATIC, PORT_CONFIG + "ConfigTracker", "INSTANCE", "L" + PORT_CONFIG + "ConfigTracker;");
		mv.visitInsn(Opcodes.ARETURN);
		mv.visitMaxs(0, 0);
		mv.visitEnd();
		cw.visitEnd();
		return cw.toByteArray();
	}

	private static byte[] empty(String name) {
		ClassWriter cw = new ClassWriter(0);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
		return cw.toByteArray();
	}

	/**
	 * Version 6's copies of FML's config classes are the platform's where it has them; the port's internal tracker, which
	 * NeoForge's has no members of, and a class the platform lacks stay as they are.
	 */
	@Test
	void versionSixConfigClassesAreTheOnesNeoForgeHas() {
		Map<String, byte[]> classes = Map.of(CONFIG + "ModConfig", empty(CONFIG + "ModConfig"), CONFIG + "ModConfig$Type", empty(CONFIG + "ModConfig$Type"),
				CONFIG + "ConfigTracker", empty(CONFIG + "ConfigTracker"));
		ClassNode node = new ClassNode();
		new ClassReader(PlatformRenames.of(classes::get, NO_GAME, true).apply(configUser(), new HashSet<>())).accept(node, 0);
		var instructions = node.methods.getFirst().instructions;
		assertEquals(CONFIG + "ModConfig$Type", ((FieldInsnNode) instructions.getFirst()).owner);
		assertEquals("L" + CONFIG + "ModConfig$Type;", ((FieldInsnNode) instructions.getFirst()).desc);
		assertEquals("(L" + CONFIG + "ModConfig;)Ljava/lang/Object;", node.methods.getFirst().desc);
		var calls = java.util.stream.StreamSupport.stream(instructions.spliterator(), false)
				.filter(i -> i instanceof org.objectweb.asm.tree.MethodInsnNode).map(i -> (org.objectweb.asm.tree.MethodInsnNode) i).toList();
		assertEquals(CONFIG + "ModConfig", calls.get(0).owner);
		assertEquals("(L" + CONFIG + "ModConfig$Type;)Ljava/util/Set;", calls.get(1).desc);
		assertEquals(PORT_CONFIG + "ModConfigs", calls.get(1).owner, "the platform has no ModConfigs here");
		var tracker = (FieldInsnNode) java.util.stream.StreamSupport.stream(instructions.spliterator(), false)
				.filter(i -> i instanceof FieldInsnNode f && f.name.equals("INSTANCE")).findFirst().orElseThrow();
		assertEquals(PORT_CONFIG + "ConfigTracker", tracker.owner);
	}

	/** Where the platform doesn't provide the port (Forge's own jar loads), its copies stay the mod's. */
	@Test
	void versionSixConfigClassesAreLeftAloneWhereThePlatformDoesNotProvideThePort() {
		Map<String, byte[]> classes = Map.of(CONFIG + "ModConfig", empty(CONFIG + "ModConfig"), CONFIG + "ModConfig$Type", empty(CONFIG + "ModConfig$Type"));
		assertNull(PlatformRenames.of(classes::get, NO_GAME, false).apply(configUser(), new HashSet<>()));
		assertNull(PlatformRenames.of(Map.<String, byte[]>of()::get, NO_GAME, true).apply(configUser(), new HashSet<>()));
	}

	private static final String TAB = "net/minecraft/world/item/CreativeModeTab";
	private static final String BUILDER = TAB + "$Builder";
	private static final String ROW = TAB + "$Row";
	private static final String TAB_TYPE = TAB + "$Type";
	private static final String COMPONENT = "net/minecraft/network/chat/Component";
	private static final String ITEMS = TAB + "$DisplayItemsGenerator";
	private static final String VANILLA = "(L" + ROW + ";IL" + TAB_TYPE + ";L" + COMPONENT + ";Ljava/util/function/Supplier;L" + ITEMS + ";)";
	private static final String[][] BUILDER_FIELDS = {{"row", "L" + ROW + ";"}, {"column", "I"}, {"type", "L" + TAB_TYPE + ";"},
			{"name", "L" + COMPONENT + ";"}, {"icon", "Ljava/util/function/Supplier;"}, {"items", "L" + ITEMS + ";"}};

	/**
	 * Stand-ins: NeoForge's creative tab (its protected constructor keeps the builder, and vanilla's constructor only
	 * when {@code vanilla}), the builder holding vanilla's arguments, and Fabricated's factory filling it.
	 */
	private static Map<String, byte[]> game(boolean vanilla) {
		Map<String, byte[]> classes = new java.util.HashMap<>();
		for (String name : new String[] {ROW, TAB_TYPE}) {
			ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
			cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
			constructor(cw, "java/lang/Object", "()V");
			classes.put(name, cw.toByteArray());
		}
		for (String name : new String[] {COMPONENT, ITEMS}) {
			ClassWriter cw = new ClassWriter(0);
			cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null);
			classes.put(name, cw.toByteArray());
		}
		ClassWriter builder = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		builder.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, BUILDER, null, "java/lang/Object", null);
		for (String[] field : BUILDER_FIELDS) builder.visitField(Opcodes.ACC_PUBLIC, field[0], field[1], null, null).visitEnd();
		constructor(builder, "java/lang/Object", "()V");
		classes.put(BUILDER, builder.toByteArray());
		ClassWriter tab = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		tab.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, TAB, null, "java/lang/Object", null);
		tab.visitField(Opcodes.ACC_PUBLIC, "builder", "L" + BUILDER + ";", null, null).visitEnd();
		MethodVisitor init = tab.visitMethod(Opcodes.ACC_PROTECTED, "<init>", "(L" + BUILDER + ";)V", null, null);
		init.visitCode();
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitVarInsn(Opcodes.ALOAD, 1);
		init.visitFieldInsn(Opcodes.PUTFIELD, TAB, "builder", "L" + BUILDER + ";");
		init.visitInsn(Opcodes.RETURN);
		init.visitMaxs(0, 0);
		init.visitEnd();
		if (vanilla) constructor(tab, "java/lang/Object", VANILLA + "V");
		classes.put(TAB, tab.toByteArray());
		ClassWriter factory = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		factory.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "io/github/cmdralph/fabricated/neoforge/item/VanillaCreativeTabs", null, "java/lang/Object", null);
		MethodVisitor make = factory.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "builder", VANILLA + "L" + BUILDER + ";", null, null);
		make.visitCode();
		make.visitTypeInsn(Opcodes.NEW, BUILDER);
		make.visitInsn(Opcodes.DUP);
		make.visitMethodInsn(Opcodes.INVOKESPECIAL, BUILDER, "<init>", "()V", false);
		for (int i = 0; i < BUILDER_FIELDS.length; i++) {
			make.visitInsn(Opcodes.DUP);
			make.visitVarInsn(i == 1 ? Opcodes.ILOAD : Opcodes.ALOAD, i);
			make.visitFieldInsn(Opcodes.PUTFIELD, BUILDER, BUILDER_FIELDS[i][0], BUILDER_FIELDS[i][1]);
		}
		make.visitInsn(Opcodes.ARETURN);
		make.visitMaxs(0, 0);
		make.visitEnd();
		classes.put("io/github/cmdralph/fabricated/neoforge/item/VanillaCreativeTabs", factory.toByteArray());
		return classes;
	}

	/** A mod's tab (Polymer's for a server's item groups): {@code super(row, 3, type, name, icon, items)}. */
	private static byte[] tabSubclass() {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/Tab", null, TAB, null);
		MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(L" + ROW + ";L" + TAB_TYPE + ";L" + COMPONENT
				+ ";Ljava/util/function/Supplier;L" + ITEMS + ";)V", null, null);
		init.visitCode();
		init.visitVarInsn(Opcodes.ALOAD, 0);
		init.visitVarInsn(Opcodes.ALOAD, 1);
		init.visitInsn(Opcodes.ICONST_3);
		for (int i = 2; i <= 5; i++) init.visitVarInsn(Opcodes.ALOAD, i);
		init.visitMethodInsn(Opcodes.INVOKESPECIAL, TAB, "<init>", VANILLA + "V", false);
		init.visitInsn(Opcodes.RETURN);
		init.visitMaxs(0, 0);
		init.visitEnd();
		cw.visitEnd();
		return cw.toByteArray();
	}

	@Test
	void aCreativeTabSubclassCallingVanillasConstructorGetsNeoForgesWithABuilder() throws Exception {
		Map<String, byte[]> classes = game(false);
		byte[] adapted = PlatformRenames.of(ClassBytesSource.EMPTY, new ClassIndex(classes::get), true).apply(tabSubclass(), new HashSet<>());
		assertNotNull(adapted);
		classes.put("com/example/Tab", adapted);
		ClassLoader loader = new ClassLoader(null) {
			@Override
			protected Class<?> findClass(String name) throws ClassNotFoundException {
				byte[] data = classes.get(name.replace('.', '/'));
				if (data == null) throw new ClassNotFoundException(name);
				return defineClass(name, data, 0, data.length);
			}
		};
		Class<?> row = loader.loadClass(ROW.replace('/', '.'));
		Class<?> type = loader.loadClass(TAB_TYPE.replace('/', '.'));
		Class<?> component = loader.loadClass(COMPONENT.replace('/', '.'));
		Class<?> items = loader.loadClass(ITEMS.replace('/', '.'));
		Object[] args = {row.getConstructor().newInstance(), type.getConstructor().newInstance(),
				java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {component}, (p, m, a) -> null),
				(java.util.function.Supplier<Object>) () -> "icon",
				java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {items}, (p, m, a) -> null)};
		Object tab = loader.loadClass("com.example.Tab").getConstructor(row, type, component, java.util.function.Supplier.class, items).newInstance(args);
		Object builder = tab.getClass().getField("builder").get(tab);
		assertSame(args[0], builder.getClass().getField("row").get(builder));
		assertEquals(3, builder.getClass().getField("column").get(builder));
		for (int i = 1; i < args.length; i++) assertSame(args[i], builder.getClass().getField(BUILDER_FIELDS[i + 1][0]).get(builder));
	}

	@Test
	void leavesCreativeTabsAloneWhereVanillasConstructorExists() {
		assertNull(PlatformRenames.of(ClassBytesSource.EMPTY, new ClassIndex(game(true)::get), true).apply(tabSubclass(), new HashSet<>()));
	}

	private static final String POOL = "net/minecraft/world/level/storage/loot/LootPool";
	/** Vanilla's parameters, shortened: entries (an array on 1.20.1, a list later) and rolls. */
	private static final String VANILLA_POOL = "(Ljava/util/List;Ljava/lang/Object;)";

	/**
	 * A stand-in of the platform's loot pool: vanilla's constructor where {@code vanilla}, and with {@code name} (a type,
	 * or null for none) one taking a name after vanilla's arguments, keeping the entries and the name.
	 */
	private static byte[] pool(boolean vanilla, String name) {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, POOL, null, "java/lang/Object", null);
		cw.visitField(Opcodes.ACC_PUBLIC, "entries", "Ljava/util/List;", null, null).visitEnd();
		cw.visitField(Opcodes.ACC_PUBLIC, "name", "Ljava/lang/Object;", null, null).visitEnd();
		if (vanilla) constructor(cw, "java/lang/Object", VANILLA_POOL + "V");
		if (name != null) {
			MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", VANILLA_POOL.replace(")", name + ")") + "V", null, null);
			init.visitCode();
			init.visitVarInsn(Opcodes.ALOAD, 0);
			init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
			init.visitVarInsn(Opcodes.ALOAD, 0);
			init.visitVarInsn(Opcodes.ALOAD, 1);
			init.visitFieldInsn(Opcodes.PUTFIELD, POOL, "entries", "Ljava/util/List;");
			init.visitVarInsn(Opcodes.ALOAD, 0);
			init.visitVarInsn(Opcodes.ALOAD, 3);
			init.visitFieldInsn(Opcodes.PUTFIELD, POOL, "name", "Ljava/lang/Object;");
			init.visitInsn(Opcodes.RETURN);
			init.visitMaxs(0, 0);
			init.visitEnd();
		}
		cw.visitEnd();
		return cw.toByteArray();
	}

	/** A mod's class making a pool with vanilla's constructor, as BCLib's loot pool mixin does: {@code make(entries, rolls)}. */
	private static byte[] poolMaker() {
		ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/Pools", null, "java/lang/Object", null);
		MethodVisitor make = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make", "(Ljava/util/List;Ljava/lang/Object;)Ljava/lang/Object;", null, null);
		make.visitCode();
		make.visitTypeInsn(Opcodes.NEW, POOL);
		make.visitInsn(Opcodes.DUP);
		make.visitVarInsn(Opcodes.ALOAD, 0);
		make.visitVarInsn(Opcodes.ALOAD, 1);
		make.visitMethodInsn(Opcodes.INVOKESPECIAL, POOL, "<init>", VANILLA_POOL + "V", false);
		make.visitInsn(Opcodes.ARETURN);
		make.visitMaxs(0, 0);
		make.visitEnd();
		cw.visitEnd();
		return cw.toByteArray();
	}

	/**
	 * Forge 47's loot pool takes vanilla's arguments and a {@code String} name, NeoForge's an {@code Optional<String>}, and
	 * neither keeps vanilla's constructor: a mod's call of it (BCLib's) calls the platform's with no name, null on Forge 47
	 * and an empty {@code Optional} on NeoForge, as their builders pass (LOOT-3).
	 */
	@Test
	void aCallOfVanillasLootPoolConstructorPassesNoNameWhereThePlatformTakesOne() throws Exception {
		for (String name : List.of("Ljava/lang/String;", "Ljava/util/Optional;")) {
			Map<String, byte[]> classes = new java.util.HashMap<>(Map.of(POOL, pool(false, name)));
			Set<String> constructors = new HashSet<>();
			byte[] adapted = PlatformRenames.of(ClassBytesSource.EMPTY, new ClassIndex(classes::get), false).apply(poolMaker(), constructors);
			assertNotNull(adapted, name);
			assertEquals(Set.of("net.minecraft.world.level.storage.loot.LootPool"), constructors);
			classes.put("com/example/Pools", adapted);
			ClassLoader loader = new ClassLoader(null) {
				@Override
				protected Class<?> findClass(String className) throws ClassNotFoundException {
					byte[] data = classes.get(className.replace('.', '/'));
					if (data == null) throw new ClassNotFoundException(className);
					return defineClass(className, data, 0, data.length);
				}
			};
			List<Object> entries = List.of("entry");
			Object made = loader.loadClass("com.example.Pools").getMethod("make", List.class, Object.class).invoke(null, entries, "rolls");
			assertSame(entries, made.getClass().getField("entries").get(made));
			assertEquals(name.contains("Optional") ? Optional.empty() : null, made.getClass().getField("name").get(made));
		}
	}

	/** Forge 52 and 61 to 66 keep vanilla's constructor beside their own: the mod's call is left as it is. */
	@Test
	void leavesLootPoolsAloneWhereVanillasConstructorExists() {
		Set<String> constructors = new HashSet<>();
		assertNull(PlatformRenames.of(ClassBytesSource.EMPTY, new ClassIndex(Map.of(POOL, pool(true, "Ljava/util/Optional;"))::get), false)
				.apply(poolMaker(), constructors));
		assertTrue(constructors.isEmpty());
		assertNull(PlatformRenames.of(ClassBytesSource.EMPTY, new ClassIndex(Map.of(POOL, pool(false, null))::get), false)
				.apply(poolMaker(), constructors), "nor where the platform has no constructor taking a name: the linkage check reports the call");
	}
}
