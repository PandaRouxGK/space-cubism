package dev.spacecubism;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server to client: open the EMI help category of a machine (when EMI is installed). */
public record OpenHelpPayload(String machine) implements CustomPacketPayload {
	public static final Type<OpenHelpPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "open_help"));
	public static final StreamCodec<RegistryFriendlyByteBuf, OpenHelpPayload> CODEC = StreamCodec.composite(
		ByteBufCodecs.STRING_UTF8, OpenHelpPayload::machine,
		OpenHelpPayload::new);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
