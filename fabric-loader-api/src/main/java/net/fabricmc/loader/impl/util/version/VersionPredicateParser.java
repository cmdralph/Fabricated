package net.fabricmc.loader.impl.util.version;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/**
 * Fabric Loader's internal version predicate parser, which Fabric API's fabric-mod-protocol-api-v1 reads mods' version
 * requirements with (LOADER-7): the same predicates as {@link VersionPredicate#parse(String)}'s.
 */
public final class VersionPredicateParser {
	private VersionPredicateParser() { }

	/** Matches every version. */
	public static VersionPredicate any() {
		return io.github.cmdralph.fabricated.fabricloader.version.VersionPredicateParser.AnyVersionPredicate.INSTANCE;
	}

	/** The same as {@link #any()}, by its earlier name. */
	public static VersionPredicate getAny() {
		return any();
	}

	public static VersionPredicate parse(String predicate) throws VersionParsingException {
		return VersionPredicate.parse(predicate);
	}

	public static Set<VersionPredicate> parse(Collection<String> predicates) throws VersionParsingException {
		return new LinkedHashSet<>(VersionPredicate.parse(predicates));
	}
}
