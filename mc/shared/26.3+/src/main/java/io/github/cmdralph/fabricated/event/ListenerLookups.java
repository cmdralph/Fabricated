package io.github.cmdralph.fabricated.event;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lookups Fabric API's events define their invokers with (EVENT-1). From its release 0.168 {@code EventFactory.create}
 * generates an event's invoker as a hidden class in the package of the listener interface, which takes a lookup with full
 * privilege access there. On Fabric every mod is in one module, and the lookup upstream makes has it; here each mod and
 * each Fabric API module is a module of its own, and a lookup made into another module never has full access, so the
 * events of every mod but Fabricated's own modules would fail to be created. Such a lookup may define an ordinary class
 * in the package, though, and that class's own lookup has full access: one is defined in each package that needs it.
 */
public final class ListenerLookups {
	private static final String HELPER = "FabricatedListenerLookup";
	private static final String METHOD = "lookup";
	private static final Map<Place, MethodHandles.Lookup> HELPERS = new ConcurrentHashMap<>();

	private ListenerLookups() {
	}

	/** A package of a module: each class loader has its own modules, the unnamed one included. */
	private record Place(Module module, String packageName) {
	}

	/**
	 * A lookup in the listener interface with full privilege access.
	 *
	 * @throws IllegalAccessException if the interface's module doesn't open its package to Fabricated's
	 */
	public static MethodHandles.Lookup in(Class<?> type) throws IllegalAccessException {
		MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
		if (lookup.hasFullPrivilegeAccess()) return lookup;
		return MethodHandles.privateLookupIn(type, HELPERS.computeIfAbsent(new Place(type.getModule(), type.getPackageName()), place -> define(lookup, place.packageName())));
	}

	/** Defines the package's helper class, whose one method returns {@code MethodHandles.lookup()}, and calls it. */
	private static MethodHandles.Lookup define(MethodHandles.Lookup lookup, String packageName) {
		MethodTypeDesc returnsLookup = MethodTypeDesc.of(ConstantDescs.CD_MethodHandles_Lookup);
		byte[] bytes = ClassFile.of().build(ClassDesc.of(packageName, HELPER), type -> type
				.withFlags(ClassFile.ACC_FINAL | ClassFile.ACC_SYNTHETIC)
				.withMethodBody(METHOD, returnsLookup, ClassFile.ACC_STATIC, code -> code
						.invokestatic(ConstantDescs.CD_MethodHandles, "lookup", returnsLookup)
						.areturn()));
		try {
			Class<?> helper = lookup.defineClass(bytes);
			return (MethodHandles.Lookup) lookup.findStatic(helper, METHOD, MethodType.methodType(MethodHandles.Lookup.class)).invokeExact();
		} catch (Throwable t) {
			throw new IllegalStateException("Could not define the event lookup of package " + packageName, t);
		}
	}
}
