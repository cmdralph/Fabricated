package io.github.cmdralph.fabricated.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ModulePackagesTest {
	private static Set<String> of(String... paths) {
		ModulePackages packages = new ModulePackages();
		List.of(paths).forEach(packages::add);
		return packages.get();
	}

	/** A folder is a package whatever its files are, and not for a file further down alone. */
	@Test
	void eachFolderWithAFileIsAPackage() {
		assertEquals(Set.of("a.b", "a.b.c", "assets.mod"), of("a/b/One.class", "a/b/Two.class", "a/b/c/d.txt", "assets/mod/icon.png"));
	}

	@Test
	void aFileAtTheRootHasNone() {
		assertEquals(Set.of(), of("One.class", "/Two.class", "fabric.mod.json"));
	}

	/** FML's rule: every part a Java identifier and no keyword. */
	@Test
	void aFolderNotNamedAsAPackageIsNone() {
		assertEquals(Set.of("ok"), of("META-INF/MANIFEST.MF", "META-INF/versions/21/a/One.class", "a/int/One.class", "a//One.class", "1a/One.class", "ok/One.class"));
	}

	/** Folders whose names begin alike, or of one length, in any order and coming back, are told apart. */
	@Test
	void foldersAreToldApart() {
		assertEquals(Set.of("a", "ab", "a.b", "a.c", "a.bc"),
				of("a/One.class", "ab/One.class", "a/b/One.class", "a/c/One.class", "a/b/Two.class", "a/bc/One.class", "a/b/Three.class", "a/Two.class"));
	}
}
