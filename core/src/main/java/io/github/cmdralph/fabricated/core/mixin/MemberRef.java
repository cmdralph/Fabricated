package io.github.cmdralph.fabricated.core.mixin;

/**
 * A parsed Mixin member selector such as {@code tick}, {@code tick()V}, {@code Lnet/minecraft/A;tick()V}
 * or {@code Lnet/minecraft/A;level:Lnet/minecraft/Level;}.
 *
 * @param owner internal owner name, or {@code null}
 * @param name  member name, or {@code null} for a bare owner reference
 * @param desc  method descriptor (starting with {@code (}), field descriptor, or {@code null}
 * @param fuzzy whether the selector uses wildcards, quantifiers or regular expressions that this
 *              parser does not evaluate; fuzzy selectors are never reported as missing. One that names a
 *              member and limits its matches ({@code tick*}, {@code level{,1}:I}) has that name and descriptor,
 *              all an accessor or a shadow reads of it, and no owner
 */
public record MemberRef(String owner, String name, String desc, boolean fuzzy) {

	public static MemberRef parse(String selector) {
		// As Mixin: whitespace anywhere is ignored ("Owner.name (Desc)" is written in some mods).
		String s = Refmap.stripped(selector);
		if (s.isEmpty()) return new MemberRef(null, null, null, true);
		if (s.startsWith("/") || s.startsWith("@")) return new MemberRef(null, null, null, true);
		if (limitStart(s) >= 0) return limited(s);
		String owner = null;
		int paren = s.indexOf('(');
		int semicolon = s.indexOf(';');
		int firstColon = s.indexOf(':');
		// An owner (Lpkg/Owner;) ends before any descriptor: LOGGER:Lorg/slf4j/Logger; is a field named LOGGER.
		if (s.startsWith("L") && semicolon > 0 && (paren < 0 || semicolon < paren) && (firstColon < 0 || semicolon < firstColon)) {
			owner = s.substring(1, semicolon);
			s = s.substring(semicolon + 1);
		} else {
			int dot = s.lastIndexOf('.', paren < 0 ? s.length() : paren);
			if (dot > 0 && (firstColon < 0 || dot < firstColon)) {
				owner = s.substring(0, dot).replace('.', '/');
				s = s.substring(dot + 1);
			}
		}
		if (s.isEmpty()) return new MemberRef(owner, null, null, false);
		paren = s.indexOf('(');
		int colon = s.indexOf(':');
		if (paren >= 0) {
			return new MemberRef(owner, s.substring(0, paren), s.substring(paren), false);
		}
		if (colon >= 0) {
			return new MemberRef(owner, s.substring(0, colon), s.substring(colon + 1), false);
		}
		return new MemberRef(owner, s, null, false);
	}

	/**
	 * A selector with a pattern in it. Mixin takes a limit on the matches ({@code *}, {@code +}, {@code {n,m}}) off the
	 * end of the name, and an accessor finds its field by the name left: Essential 1.5.3's refmap limits each of its
	 * fields so ({@code field_33816{,1}:Ljava/util/List;}, PRE-38). Any other pattern names no member.
	 */
	private static MemberRef limited(String s) {
		int start = limitStart(s);
		int end = s.charAt(start) == '{' ? s.indexOf('}', start) + 1 : start + 1;
		String rest = s.substring(end);
		boolean limit = end > 0 && (rest.isEmpty() || rest.startsWith("(") || rest.startsWith(":")) && limitStart(rest) < 0;
		MemberRef member = limit ? parse(s.substring(0, start) + rest) : null;
		if (member == null || member.name == null || member.name.isEmpty()) return new MemberRef(null, null, null, true);
		return new MemberRef(null, member.name, member.desc, true);
	}

	/** Where the first character a limit starts with is, or -1. */
	private static int limitStart(String s) {
		for (int i = 0; i < s.length(); i++) {
			if ("*+{".indexOf(s.charAt(i)) >= 0) return i;
		}
		return -1;
	}

	/** This selector's name, or {@code fallback} when it has none. */
	public String nameOr(String fallback) {
		return name != null ? name : fallback;
	}

	/** This selector's descriptor if it is a method descriptor, otherwise {@code fallback}. */
	public String methodDescOr(String fallback) {
		return desc != null && desc.startsWith("(") ? desc : fallback;
	}

	/** This selector's descriptor if it is a field descriptor, otherwise {@code fallback}. */
	public String fieldDescOr(String fallback) {
		return desc != null && !desc.startsWith("(") ? desc : fallback;
	}

	/** Matches a method declaration; a descriptor without return type matches any return type. */
	public boolean matchesMethod(String methodName, String methodDesc) {
		if (name == null || !name.equals(methodName)) return false;
		if (desc == null) return true;
		return desc.endsWith(")") ? methodDesc.startsWith(desc) : methodDesc.equals(desc);
	}
}
