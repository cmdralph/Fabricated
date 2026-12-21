package net.fabricmc.fabric.impl.networking;

import java.util.Objects;
import java.util.function.IntSupplier;

import io.netty.buffer.ByteBufUtil;
import org.jspecify.annotations.Nullable;

import net.minecraft.network.CompressionDecoder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * The largest size a mod gave {@code PayloadTypeRegistry.registerLarge} for a payload type, enforced as a payload is
 * decoded (NET-17). NeoForge's packet splitter joins what it is sent up to its own limit
 * ({@code splitPacketMaxSizeLimitMb}), which is far above what a mod allowed, so the check is on the joined bytes, before
 * the mod's codec reads or allocates from them. They are counted as the decoder hands them over (the bytes the packet
 * has, after its payload id), whatever the packet's own header says, and after decompression.
 *
 * <p>The rule is upstream's ({@code PayloadTypeRegistryImpl.padAndSetMaxPacketSize}, {@code FabricPacketMerger}). The size
 * plus some room for the packet's header limits the whole packet, so a payload may be a little larger than the size the
 * mod gave. A size within what a payload may be without being sent in parts (vanilla's limit for a packet in that
 * direction) isn't kept, and upstream then takes no parts for the type: here, where the parts are joined already, the
 * payload may be as large as one packet. A size given as a supplier is asked when the first payload is decoded that is
 * large enough to be sent in parts, not at registration, and kept once it has answered; while the supplier answers a
 * negative size or throws, such payloads are refused.
 *
 * <p>Upstream also refuses to send a payload over its size. That isn't done here: NeoForge sends it, and the other side
 * refuses it.
 */
final class PayloadSizeLimit {
	/** Vanilla's limit for a payload of a type it doesn't know, in a packet to the server ({@code ServerboundCustomPayloadPacket}). */
	private static final int SERVERBOUND_NORMAL_SIZE = 32767;
	/** The same for a packet to the client ({@code ClientboundCustomPayloadPacket}). */
	private static final int CLIENTBOUND_NORMAL_SIZE = 1048576;
	/** The supplier hasn't answered yet. */
	private static final int UNRESOLVED = -1;

	private final Identifier id;
	private final @Nullable IntSupplier supplier;
	/** The packet size up to which upstream sends a payload whole, which no limit is below. */
	private final int normalSize;
	/** The bytes of a packet before its payload: its type's id (one byte), and the identifier with its length. */
	private final int headerSize;
	/** The most bytes a whole packet may have, or {@link #UNRESOLVED}. */
	private volatile int packetSize;

	private PayloadSizeLimit(Identifier id, PacketFlow flow, @Nullable IntSupplier supplier) {
		int idSize = ByteBufUtil.utf8Bytes(id.toString());
		this.id = id;
		this.supplier = supplier;
		this.normalSize = flow == PacketFlow.SERVERBOUND ? SERVERBOUND_NORMAL_SIZE : CLIENTBOUND_NORMAL_SIZE;
		this.headerSize = 1 + VarInt.getByteSize(idSize) + idSize;
		this.packetSize = UNRESOLVED;
	}

	/** The limit for {@code maxSize}; refuses a negative size, as upstream's {@code registerLarge} does. */
	static PayloadSizeLimit of(Identifier id, int maxSize, PacketFlow flow) {
		if (maxSize < 0) {
			throw new IllegalArgumentException("Provided maxPacketSize needs to be positive!");
		}
		PayloadSizeLimit limit = new PayloadSizeLimit(id, flow, null);
		limit.packetSize = limit.largestPacket(maxSize);
		return limit;
	}

	/** The limit for the size {@code supplier} gives once asked. */
	static PayloadSizeLimit of(Identifier id, IntSupplier supplier, PacketFlow flow) {
		return new PayloadSizeLimit(id, flow, Objects.requireNonNull(supplier, "maxPacketSizeSupplier"));
	}

	/**
	 * Upstream's limit for {@code maxSize}: the size, with room for the identifier at its longest in UTF-8, its length, and
	 * two more sizes of at most five bytes. Where that is within a normal packet, what a single packet may be.
	 */
	private int largestPacket(int maxSize) {
		int longestId = ByteBufUtil.utf8MaxBytes(this.id.toString());
		long packet = Math.min((long) maxSize + VarInt.getByteSize(longestId) + longestId + 5 * 2, Integer.MAX_VALUE);
		return packet > this.normalSize ? (int) packet : CompressionDecoder.MAXIMUM_UNCOMPRESSED_LENGTH;
	}

	/** Refuses a payload of {@code size} bytes if it is over the limit, or if a supplier gives none. */
	private void check(int size) {
		long packet = (long) size + this.headerSize;
		if (packet <= this.normalSize) return;
		int max = this.packetSize;
		if (max == UNRESOLVED) {
			int answer;
			try {
				answer = this.supplier.getAsInt();
			} catch (RuntimeException e) {
				throw new PayloadRefusedException("Received '" + this.id + "' payload, but its maxPacketSize supplier failed", e);
			}
			if (answer < 0) {
				throw new PayloadRefusedException("Received '" + this.id + "' payload, but its maxPacketSize supplier gave " + answer + ": must be positive!", null);
			}
			this.packetSize = max = this.largestPacket(answer);
		}
		if (packet > max) {
			throw new PayloadRefusedException("Received '" + this.id + "' packet is larger than max allowed size! Got " + packet + " bytes, expected at most " + max + " bytes!", null);
		}
	}

	/** {@code codec}, which refuses a payload over the limit before it reads any of it. */
	<B extends FriendlyByteBuf, T extends CustomPacketPayload> StreamCodec<B, T> decodingWithin(StreamCodec<B, T> codec) {
		return new StreamCodec<>() {
			@Override
			public T decode(B buf) {
				PayloadSizeLimit.this.check(buf.readableBytes());
				return codec.decode(buf);
			}

			@Override
			public void encode(B buf, T value) {
				codec.encode(buf, value);
			}
		};
	}
}
