package io.github.cmdralph.fabricated.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.EventFactory.Behavior;
import net.fabricmc.fabric.impl.base.event.EventFactoryImpl;

/**
 * Events whose invokers Fabric API generates ({@code EventFactory.create}, from its release 0.168 for Minecraft 26.3 and
 * 26.4), as hidden classes in the package of the mod's own listener interface (EVENT-1): each is fired with no
 * listener, with one, with several, and once the invoker that calls each from its own call site has replaced the first
 * one.
 */
final class EventTestCompat {
	private EventTestCompat() {
	}

	/** Not public: the invoker is in this package. */
	@FunctionalInterface
	interface Note {
		void note(List<String> calls);
	}

	@FunctionalInterface
	interface Allow {
		boolean allow(int value);
	}

	@FunctionalInterface
	interface Modify {
		String modify(String text, int times);
	}

	static void check() {
		List<String> failed = new ArrayList<>();
		try {
			Event<Note> note = EventFactory.create(Note.class);
			Event<Allow> allow = EventFactory.create(Allow.class, Behavior.STOP_ON_FALSE);
			Event<Modify> modify = EventFactory.create(Modify.class, Behavior.CHAIN);
			fires(note, allow, modify, "without listeners", List.of(), true, "", failed);

			note.register(calls -> calls.add("a"));
			allow.register(value -> value > 0);
			modify.register((text, times) -> text + "a".repeat(times));
			fires(note, allow, modify, "with one listener", List.of("a"), true, "aa", failed);

			note.register(calls -> calls.add("b"));
			note.register(calls -> calls.add("c"));
			allow.register(value -> value > 1);
			allow.register(value -> value > 2);
			modify.register((text, times) -> text + "b".repeat(times));
			modify.register((text, times) -> text + "c".repeat(times));
			fires(note, allow, modify, "with three listeners", List.of("a", "b", "c"), false, "aabbcc", failed);

			EventFactoryImpl.awaitInvokerGeneration();
			fires(note, allow, modify, "once unrolled", List.of("a", "b", "c"), false, "aabbcc", failed);
		} catch (RuntimeException | LinkageError e) {
			TestMod.LOGGER.error("FABRICATED-TEST generated event invokers", e);
			failed.add(e.toString());
		}
		TestMod.report("generated event invokers", failed, "fabric-api-base", Map.of());
	}

	private static void fires(Event<Note> note, Event<Allow> allow, Event<Modify> modify, String when, List<String> calls, boolean allowed, String text, List<String> failed) {
		List<String> called = new ArrayList<>();
		note.invoker().note(called);
		if (!called.equals(calls)) failed.add(when + ": called " + called);
		if (allow.invoker().allow(2) != allowed) failed.add(when + ": allowed " + !allowed);
		String modified = modify.invoker().modify("", 2);
		if (!modified.equals(text)) failed.add(when + ": modified to " + modified);
	}
}
