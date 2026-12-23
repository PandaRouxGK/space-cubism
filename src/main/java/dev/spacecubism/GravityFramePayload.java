package dev.spacecubism;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server to client: smoothed "up" direction of a player, so every client sees the same progressive gravity turn. */
public record GravityFramePayload(int entityId, float x, float y, float z) implements CustomPacketPayload {
	public static final Type<GravityFramePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "gravity_frame"));
	public static final StreamCodec<RegistryFriendlyByteBuf, GravityFramePayload> CODEC = StreamCodec.composite(
		ByteBufCodecs.VAR_INT, GravityFramePayload::entityId,
		ByteBufCodecs.FLOAT, GravityFramePayload::x,
		ByteBufCodecs.FLOAT, GravityFramePayload::y,
		ByteBufCodecs.FLOAT, GravityFramePayload::z,
		GravityFramePayload::new);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
