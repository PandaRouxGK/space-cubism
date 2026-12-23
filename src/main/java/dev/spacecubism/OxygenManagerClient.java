package dev.spacecubism;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Simple HUD: action bar with air, real oxygen reserve level, temperature and pressure. */
public final class OxygenManagerClient {
	private OxygenManagerClient() {}

	private static String bar(int value, int max) {
		if (max <= 0) return "░░░░░░░░░░";
		int filled = Math.max(0, Math.min(10, (value * 10) / max));
		return "█".repeat(filled) + "░".repeat(10 - filled);
	}

	public static void onPayload(Minecraft client, OxygenPayload p) {
		int airPct = p.maxAir() <= 0 ? 0 : (p.air() * 100) / p.maxAir();
		int tankPct = p.tankMax() <= 0 ? 0 : (p.tankCharge() * 100) / p.tankMax();
		String bar = "Oxygène [" + bar(p.air(), p.maxAir()) + "] " + airPct + "%"
			+ " | Réserve [" + bar(p.tankCharge(), p.tankMax()) + "] " + tankPct + "%";
		if (!p.hazardous()) {
			bar += " (air respirable)";
		} else if (p.protectedAir()) {
			bar += " (casque + réserve)";
		} else {
			bar += " (DANGER : casque et réserve requis)";
		}
		bar += String.format(java.util.Locale.ROOT, " | T %d°C | P %.2f atm", p.tempC(), p.pressureMilli() / 1000.0);
		if (p.tempC() <= EnvironmentManager.COLD_LIMIT_C && !p.thermalProtected()) {
			bar += " (froid : isolation requise)";
		} else if (p.tempC() <= EnvironmentManager.COLD_LIMIT_C) {
			bar += " (isolé)";
		}
		if (p.pressureMilli() > EnvironmentManager.PRESSURE_LIMIT_MILLI && !p.pressureProtected()) {
			bar += " (pression : combinaison renforcée requise)";
		} else if (p.pressureMilli() > EnvironmentManager.PRESSURE_LIMIT_MILLI) {
			bar += " (combinaison renforcée)";
		}
		if (client.player != null) {
			client.player.sendOverlayMessage(Component.literal(bar));
		}
		SpaceCubism.LOGGER.info("POC OXYGEN_HUD player={} air={} max={} protected={} hazardous={} tank_charge={} tank_max={} text={}",
			client.player == null ? "?" : client.player.getGameProfile().name(), p.air(), p.maxAir(),
			p.protectedAir(), p.hazardous(), p.tankCharge(), p.tankMax(), bar);
		SpaceCubism.LOGGER.info("POC ENV_HUD player={} temp_c={} pressure_milli={} thermal_protected={} pressure_protected={}",
			client.player == null ? "?" : client.player.getGameProfile().name(), p.tempC(), p.pressureMilli(),
			p.thermalProtected(), p.pressureProtected());
	}
}
