package io.github.cmdralph.fabricated.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class AnnouncedChannelsTest {
	private static final String NEGOTIATED = "mod:negotiated";
	private static final Set<String> CHANNELS = Set.of(NEGOTIATED);

	private final AnnouncedChannels<String> announced = new AnnouncedChannels<>(true);

	@Test
	void namesOverTheLimitAreNeitherSentToNorKept() {
		String longest = "mod:" + "a".repeat(124);
		String longer = longest + "a";
		this.announced.change(true, List.of(longest, longer), CHANNELS);
		assertEquals(Set.of(NEGOTIATED, longest), this.announced.over(CHANNELS));

		for (int packet = 0; packet < 100; packet++) {
			this.announced.change(packet % 2 == 0, names(packet, 10, "a".repeat(1000)), CHANNELS);
		}
		assertEquals(1, this.announced.kept());
	}

	@Test
	void aWithdrawalOfANameNeverAnnouncedIsNotKept() {
		for (int packet = 0; packet < 100; packet++) this.announced.change(false, names(packet, 1000, ""), CHANNELS);
		assertEquals(0, this.announced.kept());
		assertSame(CHANNELS, this.announced.over(CHANNELS));
	}

	@Test
	void namesAnnouncedAndWithdrawnAreNotKept() {
		for (int packet = 0; packet < 100; packet++) {
			List<String> names = names(packet, 1000, "");
			this.announced.change(true, names, CHANNELS);
			this.announced.change(false, names, CHANNELS);
		}
		assertEquals(0, this.announced.kept());
	}

	@Test
	void announcedNamesStopAtTheLimit() {
		for (int packet = 0; packet < 100; packet++) this.announced.change(true, names(packet, 1000, ""), CHANNELS);
		assertEquals(8192, this.announced.kept());

		this.announced.change(false, List.of(NEGOTIATED), CHANNELS);
		assertFalse(this.announced.over(CHANNELS).contains(NEGOTIATED));
		this.announced.change(true, List.of(NEGOTIATED), CHANNELS);
		assertTrue(this.announced.over(CHANNELS).contains(NEGOTIATED), "A negotiated channel comes back past the limit");
	}

	@Test
	void aWithdrawnChannelCanBeAnnouncedAgain() {
		this.announced.change(true, List.of("mod:late"), CHANNELS);
		this.announced.change(false, List.of(NEGOTIATED, "mod:late"), CHANNELS);
		assertEquals(Set.of(), this.announced.over(CHANNELS));
		this.announced.change(true, List.of(NEGOTIATED, "mod:late"), CHANNELS);
		assertEquals(Set.of(NEGOTIATED, "mod:late"), this.announced.over(CHANNELS));
		this.announced.change(false, List.of(NEGOTIATED), CHANNELS);
		assertEquals(Set.of("mod:late"), this.announced.over(CHANNELS));
	}

	@Test
	void eventsStartWithTheAnnouncementWhereAskedTo() {
		AnnouncedChannels<String> play = new AnnouncedChannels<>(false);
		assertFalse(play.change(true, List.of("mod:early"), CHANNELS));
		assertEquals(Set.of(NEGOTIATED, "mod:early"), play.announce(CHANNELS));
		assertTrue(play.change(false, List.of("mod:early"), CHANNELS));
		assertTrue(this.announced.change(true, List.of("mod:early"), CHANNELS));
	}

	private static List<String> names(int packet, int count, String suffix) {
		return IntStream.range(0, count).mapToObj(i -> "mod:" + packet + "/" + i + suffix).toList();
	}
}
