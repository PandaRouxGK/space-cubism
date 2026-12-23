package dev.spacecubism;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Temperature and pressure slice of J4. Each planet has a readable ambient temperature (degrees C) and pressure
 * (milli-atm). Luna and Mars are cold: without thermal insulation (leggings slot) the player takes cold damage.
 * Venus has crushing pressure (1290 milli-atm = 1.29 atm): without the reinforced suit (chestplate slot) the
 * player dies fast. Messages give the measured value and the required item.
 */
public final class EnvironmentManager {
	public static final int PRESSURE_LIMIT_MILLI = 1050;
	public static final int COLD_LIMIT_C = -40;
	public static final float COLD_DAMAGE = 2.0F;
	public static final float PRESSURE_DAMAGE = 6.0F;

	private record Ambient(int tempC, int pressureMilli, boolean cold, boolean crushing) {}

	private static final Map<UUID, Integer> EXPOSURE = new HashMap<>();
	private static int tickCounter;

	private EnvironmentManager() {}

	public static Ambient ambient(ResourceKey<Level> dim) {
		if (dim.equals(SpaceCubism.LUNA)) return new Ambient(-130, 0, true, false);
		if (dim.equals(SpaceCubism.MARS)) return new Ambient(-60, 20, true, false);
		if (dim.equals(SpaceCubism.VENUS)) return new Ambient(460, 1290, false, true);
		if (dim.equals(SpaceCubism.SPACE)) return new Ambient(-270, 0, true, false);
		return new Ambient(15, 1000, false, false);
	}

	public static int tempC(ServerLevel level) {
		return ambient(level.dimension()).tempC();
	}

	public static int pressureMilli(ServerLevel level) {
		return ambient(level.dimension()).pressureMilli();
	}

	private static boolean held(ServerPlayer player, EquipmentSlot slot, String name) {
		Identifier id = Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, name);
		ItemStack worn = player.getItemBySlot(slot);
		if (!worn.isEmpty() && BuiltInRegistries.ITEM.getKey(worn.getItem()).equals(id)) {
			return true;
		}
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id)) {
				return true;
			}
		}
		return false;
	}

	public static boolean hasThermalProtection(ServerPlayer player) {
		return held(player, EquipmentSlot.LEGS, "thermal_insulation");
	}

	public static boolean hasPressureProtection(ServerPlayer player) {
		return held(player, EquipmentSlot.CHEST, "reinforced_suit");
	}

	public static void tick(MinecraftServer server) {
		tickCounter++;
		boolean logicNow = tickCounter % 20 == 0;
		boolean coldHurtNow = tickCounter % 40 == 0;
		boolean pressureHurtNow = tickCounter % 20 == 0;
		boolean logNow = tickCounter % 20 == 0;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			ServerLevel level = player.level();
			Ambient amb = ambient(level.dimension());
			boolean thermal = hasThermalProtection(player);
			boolean pressure = hasPressureProtection(player);
			boolean coldHazard = amb.cold() && !thermal;
			boolean pressureHazard = amb.crushing() && !pressure;
			int exposure = EXPOSURE.computeIfAbsent(player.getUUID(), k -> 0);
			if (coldHazard || pressureHazard) exposure++; else exposure = 0;
			EXPOSURE.put(player.getUUID(), exposure);
			if (level.getServer() == null) continue;
			if (coldHazard && coldHurtNow && exposure >= 3 && player.isAlive()) {
				boolean hurt = player.hurtServer(level, level.damageSources().freeze(), COLD_DAMAGE);
				player.sendSystemMessage(Component.literal("Froid extrême (" + amb.tempC() + " °C) : portez l'isolation thermique."));
				SpaceCubism.LOGGER.info("POC ENV_COLD_HURT player={} dim={} temp_c={} damage={} hurt={} hp={} thermal={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.tempC(), COLD_DAMAGE, hurt, player.getHealth(), thermal);
			} else if (coldHazard && logicNow && exposure == 1) {
				player.sendSystemMessage(Component.literal("Froid extrême (" + amb.tempC() + " °C) : portez l'isolation thermique."));
			}
			if (pressureHazard && pressureHurtNow && player.isAlive()) {
				boolean hurt = player.hurtServer(level, level.damageSources().generic(), PRESSURE_DAMAGE);
				player.sendSystemMessage(Component.literal("Pression mortelle (" + amb.pressureMilli() / 1000.0 + " atm) : portez la combinaison renforcée."));
				SpaceCubism.LOGGER.info("POC ENV_PRESSURE_HURT player={} dim={} pressure_milli={} damage={} hurt={} hp={} reinforced={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.pressureMilli(), PRESSURE_DAMAGE, hurt, player.getHealth(), pressure);
			} else if (pressureHazard && logicNow && exposure == 1) {
				player.sendSystemMessage(Component.literal("Pression mortelle (" + amb.pressureMilli() / 1000.0 + " atm) : portez la combinaison renforcée."));
			}
			if (logNow) {
				SpaceCubism.LOGGER.info("POC ENV player={} dim={} temp_c={} pressure_milli={} thermal_protected={} pressure_protected={} cold_hazard={} pressure_hazard={} exposure={} hp={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.tempC(), amb.pressureMilli(), thermal, pressure,
					coldHazard, pressureHazard, exposure, player.getHealth());
			}
		}
	}

	/** Sends the HUD payload with current environment values (delegated to OxygenManager for tank/air state). */
	static void send(ServerPlayer player, int air, boolean protectedAir, boolean hazardous) {
		ServerLevel level = player.level();
		Ambient amb = ambient(level.dimension());
		ServerPlayNetworking.send(player, new OxygenPayload(air, OxygenManager.MAX_AIR, protectedAir, hazardous,
			OxygenManager.tankCharge(player), OxygenManager.tankMax(player), amb.tempC(), amb.pressureMilli(),
			hasPressureProtection(player), hasThermalProtection(player)));
	}
}
