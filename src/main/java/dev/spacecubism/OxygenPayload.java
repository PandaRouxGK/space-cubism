package dev.spacecubism;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server to client: air of the local player for the oxygen HUD. */
public record OxygenPayload(int air, int maxAir, boolean protectedAir, boolean hazardous) implements CustomPacketPayload {
	public static final Type<OxygenPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "oxygen"));
	public static final StreamCodec<RegistryFriendlyByteBuf, OxygenPayload> CODEC = StreamCodec.composite(
		ByteBufCodecs.VAR_INT, OxygenPayload::air,
		ByteBufCodecs.VAR_INT, OxygenPayload::maxAir,
		ByteBufCodecs.BOOL, OxygenPayload::protectedAir,
		ByteBufCodecs.BOOL, OxygenPayload::hazardous,
		OxygenPayload::new);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
