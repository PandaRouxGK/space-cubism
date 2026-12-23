package dev.spacecubism;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Simple oxygen HUD: an action bar with a text bar, drawn from the server-synchronized air value. */
public final class OxygenManagerClient {
	private static int lastAir = -1;
	private static boolean lastProtected;
	private static boolean lastHazardous;

	private OxygenManagerClient() {}

	public static void onPayload(Minecraft client, OxygenPayload payload) {
		lastAir = payload.air();
		lastProtected = payload.protectedAir();
		lastHazardous = payload.hazardous();
		int percent = payload.maxAir() <= 0 ? 0 : (payload.air() * 100) / payload.maxAir();
		int filled = payload.maxAir() <= 0 ? 0 : (payload.air() * 10) / payload.maxAir();
		String bar = "Oxygène [" + "█".repeat(filled) + "░".repeat(10 - filled) + "] " + percent + "%";
		if (!payload.hazardous()) {
			bar += " (air respirable)";
		} else if (payload.protectedAir()) {
			bar += " (casque + réserve)";
		} else {
			bar += " (DANGER : casque et réserve requis)";
		}
		if (client.player != null) {
			client.player.sendOverlayMessage(Component.literal(bar));
		}
		SpaceCubism.LOGGER.info("POC OXYGEN_HUD player={} air={} max={} protected={} hazardous={} text={}",
			client.player == null ? "?" : client.player.getGameProfile().name(), payload.air(), payload.maxAir(),
			payload.protectedAir(), payload.hazardous(), bar);
	}
}
