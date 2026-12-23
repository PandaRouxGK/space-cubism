package dev.spacecubism;

import net.fabricmc.loader.api.FabricLoader;

/** Loads the EMI classes only when EMI is installed, so the mod still runs without EMI. */
final class EmiHelpBridge {
	private EmiHelpBridge() {}

	static boolean display(String machine) {
		if (!FabricLoader.getInstance().isModLoaded("emi")) return false;
		return EmiHelpPlugin.display(machine);
	}
}
