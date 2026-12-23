package dev.spacecubism;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Environment slice of J4: temperature (cold and heat), pressure (crushing and low) and radiation.
 * Each hazard is independent, has a readable threshold and its own protection item:
 * cold -> thermal_insulation, heat -> heat_shield, pressure -> reinforced_suit, radiation -> rad_shield.
 */
public final class EnvironmentManager {
	public static final int PRESSURE_LIMIT_MILLI = 1050;
	public static final int LOW_PRESSURE_LIMIT_MILLI = 50;
	public static final int COLD_LIMIT_C = -40;
	public static final int HEAT_LIMIT_C = 100;
	public static final float COLD_DAMAGE = 2.0F;
	public static final float HEAT_DAMAGE = 4.0F;
	public static final float PRESSURE_DAMAGE = 6.0F;
	public static final float LOW_PRESSURE_DAMAGE = 1.0F;
	public static final int RAD_LIMIT_MILLI = 100;
	public static final int RAD_PER_SECOND = 5;
	public static final float RAD_DAMAGE = 2.0F;

	private record Ambient(int tempC, int pressureMilli, boolean cold, boolean crushing, boolean hot, boolean lowPressure, boolean radioactive) {}

	private static final Map<UUID, Integer> EXPOSURE = new HashMap<>();
	private static final Map<UUID, Integer> RADIATION = new HashMap<>();
	private static final Map<UUID, ResourceKey<Level>> LAST_DIM = new HashMap<>();
	private static int tickCounter;

	private EnvironmentManager() {}

	public static Ambient ambient(ResourceKey<Level> dim) {
		if (dim.equals(SpaceCubism.LUNA)) return new Ambient(-130, 0, true, false, false, false, true);
		if (dim.equals(SpaceCubism.MARS)) return new Ambient(-60, 20, true, false, false, true, true);
		if (dim.equals(SpaceCubism.VENUS)) return new Ambient(460, 1290, false, true, true, false, false);
		if (dim.equals(SpaceCubism.SPACE)) return new Ambient(-270, 0, true, false, false, false, false);
		return new Ambient(15, 1000, false, false, false, false, false);
	}

	public static int tempC(ServerLevel level) {
		return ambient(level.dimension()).tempC();
	}

	public static int pressureMilli(ServerLevel level) {
		return ambient(level.dimension()).pressureMilli();
	}

	private static boolean has(ServerPlayer player, EquipmentSlot slot, String name) {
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
		return has(player, EquipmentSlot.LEGS, "thermal_insulation");
	}

	public static boolean hasHeatProtection(ServerPlayer player) {
		return has(player, EquipmentSlot.HEAD, "heat_shield");
	}

	public static boolean hasPressureProtection(ServerPlayer player) {
		return has(player, EquipmentSlot.CHEST, "reinforced_suit");
	}

	public static boolean hasRadiationProtection(ServerPlayer player) {
		return has(player, EquipmentSlot.CHEST, "rad_shield");
	}

	public static boolean lowPressureHazard(ServerPlayer player) {
		Ambient amb = ambient(player.level().dimension());
		return amb.lowPressure() && !hasPressureProtection(player);
	}

	public static int radiation(ServerPlayer player) {
		return RADIATION.computeIfAbsent(player.getUUID(), k -> 0);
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
			boolean heatProt = hasHeatProtection(player);
			boolean pressure = hasPressureProtection(player);
			boolean radProt = hasRadiationProtection(player);
			boolean coldHazard = amb.cold() && !thermal;
			boolean heatHazard = amb.hot() && !heatProt;
			boolean pressureHazard = amb.crushing() && !pressure;
			boolean lowPressureHazard = amb.lowPressure() && !pressure;
			boolean radHazard = amb.radioactive() && !radProt;
			int exposure = EXPOSURE.computeIfAbsent(player.getUUID(), k -> 0);
			if (coldHazard || heatHazard || pressureHazard || lowPressureHazard) exposure++; else exposure = 0;
			EXPOSURE.put(player.getUUID(), exposure);
			int rad = radiation(player);
			ResourceKey<Level> dimKey = level.dimension();
			if (!dimKey.equals(LAST_DIM.put(player.getUUID(), dimKey))) {
				rad = 0;
				RADIATION.put(player.getUUID(), 0);
			}
			if (logicNow) {
				if (radHazard) rad = Math.min(RAD_LIMIT_MILLI, rad + RAD_PER_SECOND);
				RADIATION.put(player.getUUID(), rad);
			}
			if (coldHazard && coldHurtNow && exposure >= 60 && player.isAlive()) {
				boolean hurt = player.hurtServer(level, level.damageSources().freeze(), COLD_DAMAGE);
				player.sendSystemMessage(Component.literal("Froid extrême (" + amb.tempC() + " °C) : portez l'isolation thermique."));
				SpaceCubism.LOGGER.info("POC ENV_COLD_HURT player={} dim={} temp_c={} damage={} hurt={} hp={} thermal={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.tempC(), COLD_DAMAGE, hurt, player.getHealth(), thermal);
			} else if (coldHazard && exposure == 20) {
				player.sendSystemMessage(Component.literal("Froid extrême (" + amb.tempC() + " °C) : portez l'isolation thermique."));
			}
			if (heatHazard && exposure == 60 && player.isAlive()) {
				player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 80, 1));
				player.sendSystemMessage(Component.literal("Chaleur extrême (" + amb.tempC() + " °C) : la fatigue vous gagne. Portez un bouclier thermique."));
				SpaceCubism.LOGGER.info("POC ENV_HEAT_FATIGUE player={} dim={} temp_c={} exposure={} hp={} heat_protected={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.tempC(), exposure, player.getHealth(), heatProt);
			}
			if (heatHazard && exposure >= 120 && exposure % 40 == 0 && player.isAlive()) {
				boolean hurt = player.hurtServer(level, level.damageSources().onFire(), HEAT_DAMAGE);
				player.sendSystemMessage(Component.literal("Chaleur mortelle (" + amb.tempC() + " °C) : portez un bouclier thermique."));
				SpaceCubism.LOGGER.info("POC ENV_HEAT_HURT player={} dim={} temp_c={} damage={} hurt={} hp={} heat_protected={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.tempC(), HEAT_DAMAGE, hurt, player.getHealth(), heatProt);
			} else if (heatHazard && exposure == 20) {
				player.sendSystemMessage(Component.literal("Chaleur extrême (" + amb.tempC() + " °C) : portez un bouclier thermique."));
			}
			if (pressureHazard && pressureHurtNow && player.isAlive()) {
				boolean hurt = player.hurtServer(level, level.damageSources().generic(), PRESSURE_DAMAGE);
				player.sendSystemMessage(Component.literal("Pression mortelle (" + amb.pressureMilli() / 1000.0 + " atm) : portez la combinaison renforcée."));
				SpaceCubism.LOGGER.info("POC ENV_PRESSURE_HURT player={} dim={} pressure_milli={} damage={} hurt={} hp={} reinforced={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.pressureMilli(), PRESSURE_DAMAGE, hurt, player.getHealth(), pressure);
			} else if (pressureHazard && exposure == 20) {
				player.sendSystemMessage(Component.literal("Pression mortelle (" + amb.pressureMilli() / 1000.0 + " atm) : portez la combinaison renforcée."));
			}
			if (lowPressureHazard && exposure >= 80 && exposure % 40 == 0 && player.isAlive()) {
				boolean hurt = player.hurtServer(level, level.damageSources().generic(), LOW_PRESSURE_DAMAGE);
				player.sendSystemMessage(Component.literal("Basse pression (" + amb.pressureMilli() / 1000.0 + " atm) : portez la combinaison renforcée."));
				SpaceCubism.LOGGER.info("POC ENV_LOWPRESSURE_HURT player={} dim={} pressure_milli={} damage={} hurt={} hp={} reinforced={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.pressureMilli(), LOW_PRESSURE_DAMAGE, hurt, player.getHealth(), pressure);
			} else if (lowPressureHazard && exposure == 20) {
				player.sendSystemMessage(Component.literal("Basse pression (" + amb.pressureMilli() / 1000.0 + " atm) : portez la combinaison renforcée."));
			}
			if (radHazard && rad >= RAD_LIMIT_MILLI && player.isAlive() && tickCounter % 40 == 0) {
				boolean hurt = player.hurtServer(level, level.damageSources().generic(), RAD_DAMAGE);
				player.sendSystemMessage(Component.literal("Radiation critique (" + rad + " mSv) : portez un bouclier anti-radiations."));
				SpaceCubism.LOGGER.info("POC ENV_RAD_HURT player={} dim={} dose_milli={} damage={} hurt={} hp={} rad_protected={}",
					player.getGameProfile().name(), level.dimension().identifier(), rad, RAD_DAMAGE, hurt, player.getHealth(), radProt);
			} else if (radHazard && rad >= RAD_LIMIT_MILLI && logicNow) {
				player.sendSystemMessage(Component.literal("Radiation critique (" + rad + " mSv) : portez un bouclier anti-radiations."));
			}
			if (logNow) {
				SpaceCubism.LOGGER.info("POC ENV player={} dim={} temp_c={} pressure_milli={} thermal_protected={} heat_protected={} pressure_protected={} cold_hazard={} heat_hazard={} pressure_hazard={} low_pressure_hazard={} exposure={} hp={}",
					player.getGameProfile().name(), level.dimension().identifier(), amb.tempC(), amb.pressureMilli(), thermal, heatProt, pressure,
					coldHazard, heatHazard, pressureHazard, lowPressureHazard, exposure, player.getHealth());
				SpaceCubism.LOGGER.info("POC ENV_RAD player={} dim={} dose_milli={} limit_milli={} radioactive={} rad_protected={} hazard={}",
					player.getGameProfile().name(), level.dimension().identifier(), rad, RAD_LIMIT_MILLI, amb.radioactive(), radProt, radHazard);
			}
		}
	}

	/** Sends the HUD payload with current environment values (called from OxygenManager every 10 ticks). */
	static void send(ServerPlayer player, int air, boolean protectedAir, boolean hazardous) {
		ServerLevel level = player.level();
		Ambient amb = ambient(level.dimension());
		ServerPlayNetworking.send(player, new OxygenPayload(air, OxygenManager.MAX_AIR, protectedAir, hazardous,
			OxygenManager.tankCharge(player), OxygenManager.tankMax(player), amb.tempC(), amb.pressureMilli(),
			hasPressureProtection(player), hasThermalProtection(player), hasHeatProtection(player),
			hasRadiationProtection(player), radiation(player)));
	}
}
