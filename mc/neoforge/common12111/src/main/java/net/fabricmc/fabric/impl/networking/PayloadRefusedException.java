package net.fabricmc.fabric.impl.networking;

import io.netty.handler.codec.DecoderException;
import org.jspecify.annotations.Nullable;

/**
 * A payload over the largest size its mod allows, or of a type whose size can't be told ({@link PayloadSizeLimit}). Its
 * sender is disconnected, by vanilla's decoder or, for a payload NeoForge joins from parts, by
 * {@code GenericPacketSplitterLimitMixin}.
 */
public final class PayloadRefusedException extends DecoderException {
	PayloadRefusedException(String message, @Nullable Throwable cause) {
		super(message, cause);
	}

	/** The refusal {@code failure} is or was caused by: the game's codecs wrap what a payload's codec throws. */
	public static @Nullable PayloadRefusedException in(@Nullable Throwable failure) {
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof PayloadRefusedException refused) return refused;
		}
		return null;
	}
}
