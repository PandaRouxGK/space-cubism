package dev.spacecubism;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Chooses how a ship changes dimension. When Immersive Portals Revamped ({@code immersive_portals}) is present,
 * the planned path is a real portal between the planet face and the planet's orbital position in space, keeping
 * the ship velocity; when IPR is absent, the real Sable transfer ({@link ShipTransfer}) is the fallback.
 * The IPR portal link itself is the next J3 step; this hook records which path is selected so tests and logs
 * can tell them apart.
 */
public final class PlanetGate {
	public enum Path { IPR_PORTAL, SHIP_TRANSFER_FALLBACK }

	private PlanetGate() {}

	public static Path preferredPath() {
		return FabricLoader.getInstance().isModLoaded("immersive_portals") ? Path.IPR_PORTAL : Path.SHIP_TRANSFER_FALLBACK;
	}
}
