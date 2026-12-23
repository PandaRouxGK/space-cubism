package dev.spacecubism;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server to client: air, oxygen reserve, environment and radiation HUD values of the local player. */
public record OxygenPayload(int air, int maxAir, boolean protectedAir, boolean hazardous,
							int tankCharge, int tankMax, int tempC, int pressureMilli,
							boolean pressureProtected, boolean thermalProtected, boolean heatProtected,
							boolean radProtected, int radiationMilli, boolean sheltered, boolean pressurized, boolean radioactive) implements CustomPacketPayload {
	public static final Type<OxygenPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "oxygen"));
	public static final StreamCodec<RegistryFriendlyByteBuf, OxygenPayload> CODEC = StreamCodec.of(
		(buf, p) -> {
			buf.writeVarInt(p.air());
			buf.writeVarInt(p.maxAir());
			buf.writeBoolean(p.protectedAir());
			buf.writeBoolean(p.hazardous());
			buf.writeVarInt(p.tankCharge());
			buf.writeVarInt(p.tankMax());
			buf.writeVarInt(p.tempC());
			buf.writeVarInt(p.pressureMilli());
			buf.writeBoolean(p.pressureProtected());
			buf.writeBoolean(p.thermalProtected());
			buf.writeBoolean(p.heatProtected());
			buf.writeBoolean(p.radProtected());
			buf.writeVarInt(p.radiationMilli());
			buf.writeBoolean(p.sheltered());
			buf.writeBoolean(p.pressurized());
			buf.writeBoolean(p.radioactive());
		},
		buf -> new OxygenPayload(buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(),
			buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(),
			buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean()));

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
