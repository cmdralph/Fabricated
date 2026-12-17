package io.github.cmdralph.fabricated.core.translate;

import java.util.HashSet;
import java.util.Set;

/**
 * The packages of the module a platform makes of a jar, from the paths of its files: each folder with a file in it whose
 * name is a package's, as NeoForge's FML 10 and later take them ({@code JarModuleInfo.scanModulePackages}). FML makes the
 * name of every file's folder anew; a jar lists a folder's files together, so this makes it once for each run of them,
 * which for the game's jar, the largest read, is most of what the listing allocates beyond the paths.
 */
public final class ModulePackages {
	private final Set<String> packages = new HashSet<>();
	/** The folder of the last path, without its trailing '/'. */
	private String folder = "";

	/** @param path a file of the jar, '/'-separated */
	public void add(String path) {
		int slash = path.lastIndexOf('/');
		if (slash < 1 || slash == folder.length() && path.startsWith(folder)) return;
		folder = path.substring(0, slash);
		String name = folder.replace('/', '.');
		if (PackageGuard.isBinaryName(name)) packages.add(name);
	}

	/** The packages of the paths added, '.'-separated. */
	public Set<String> get() {
		return Set.copyOf(packages);
	}
}
