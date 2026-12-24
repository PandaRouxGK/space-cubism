package dev.spacecubism;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Air and oxygen slice of J4. Luna, Mars, Venus and space have no breathable air: without the space suit helmet
 * and a non-empty oxygen reserve, the player loses air, then takes damage with a clear message. With both items
 * the player refills and survives, and the reserve drains. The oxygen generator block refills the reserve with
 * one ice. Air is saved on disk and sent to the client with the reserve level for the HUD.
 */
public final class OxygenManager {
	public static final int MAX_AIR = 200;
	public static final int DRAIN_PER_SECOND = 20;
	/** Reserve capacity: 1500 units, 5 per second -> 5 minutes (300 s) of protection in survival. */
	public static final int TANK_MAX = 1500;
	public static final int TANK_DRAIN_PER_SECOND = 5;
	public static final float DAMAGE = 4.0F;
	private static final int LOG_TICKS = 20;

	private static final Map<UUID, Integer> AIR = new HashMap<>();
	private static int tickCounter;
	private static int saveTicks;

	private OxygenManager() {}

	private static Item item(String name) {
		return BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, name));
	}

	private static boolean held(ItemStack stack, String name) {
		return stack != null && !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, name));
	}

	public static ItemStack helmetStack() {
		return new ItemStack(item("space_suit_helmet"));
	}

	public static ItemStack tankStack() {
		return new ItemStack(item("oxygen_tank"));
	}

	public static boolean hazardous(ServerLevel level) {
		ResourceKey<Level> dim = level.dimension();
		return dim.equals(SpaceCubism.LUNA) || dim.equals(SpaceCubism.MARS) || dim.equals(SpaceCubism.VENUS) || dim.equals(SpaceCubism.SPACE);
	}

	public static boolean hasHelmet(ServerPlayer player) {
		return held(player.getItemBySlot(EquipmentSlot.HEAD), "space_suit_helmet");
	}

	/** Best reserve in the inventory (lowest damage), or null when there is no reserve item. */
	public static ItemStack bestTank(ServerPlayer player) {
		Item tank = item("oxygen_tank");
		ItemStack best = null;
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!stack.isEmpty() && stack.getItem() == tank) {
				if (best == null || stack.getDamageValue() < best.getDamageValue()) {
					best = stack;
				}
			}
		}
		return best;
	}

	public static int tankCharge(ServerPlayer player) {
		ItemStack tank = bestTank(player);
		if (tank == null) return 0;
		return Math.max(0, tank.getMaxDamage() - tank.getDamageValue());
	}

	public static int tankMax(ServerPlayer player) {
		ItemStack tank = bestTank(player);
		return tank == null ? TANK_MAX : tank.getMaxDamage();
	}

	public static boolean hasTank(ServerPlayer player) {
		return tankCharge(player) > 0;
	}

	/** Refills the first reserve in the inventory with one ice (oxygen generator interaction). */
	public static boolean refillAtGenerator(ServerPlayer player) {
		ItemStack tank = bestTank(player);
		if (tank == null) {
			player.sendSystemMessage(Component.literal("Aucune réserve d'oxygène dans l'inventaire."));
			return false;
		}
		if (tank.getDamageValue() == 0) {
			player.sendSystemMessage(Component.literal("La réserve d'oxygène est déjà pleine."));
			return false;
		}
		Item ice = net.minecraft.world.item.Items.ICE;
		Item canister = item("oxygen_canister");
		String source = null;
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!stack.isEmpty() && stack.getItem() == ice) {
				stack.shrink(1);
				source = "ice";
				break;
			}
		}
		if (source == null) {
			for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
				ItemStack stack = player.getInventory().getItem(i);
				if (!stack.isEmpty() && stack.getItem() == canister) {
					stack.shrink(1);
					source = "canister";
					break;
				}
			}
		}
		if (source == null) {
			player.sendSystemMessage(Component.literal("Il faut 1 Glace ou 1 Cartouche d'oxygène pour remplir la réserve."));
			return false;
		}
		tank.setDamageValue(0);
		player.sendSystemMessage(Component.literal("Réserve d'oxygène remplie (1 " + (source.equals("ice") ? "Glace" : "Cartouche d'oxygène") + " consommée)."));
		SpaceCubism.LOGGER.info("POC OXYGEN_REFILL player={} charge={} max={} ice_consumed={} source={}", player.getGameProfile().name(),
			tankCharge(player), tankMax(player), source.equals("ice"), source);
		return true;
	}

	public static int air(ServerPlayer player) {
		return AIR.computeIfAbsent(player.getUUID(), k -> MAX_AIR);
	}

	public static void setAir(ServerPlayer player, int value) {
		AIR.put(player.getUUID(), Math.max(0, Math.min(MAX_AIR, value)));
	}

	public static void tick(MinecraftServer server) {
		tickCounter++;
		boolean syncNow = tickCounter % 10 == 0;
		boolean logicNow = tickCounter % 20 == 0;
		boolean hurtNow = tickCounter % 40 == 0;
		boolean logNow = tickCounter % LOG_TICKS == 0;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			ServerLevel level = player.level();
			boolean pressurized = EnvironmentManager.isPressurized(player);
			boolean hazardous = hazardous(level) && !pressurized;
			ItemStack tank = bestTank(player);
			int tankCap = tank == null ? TANK_MAX : tank.getMaxDamage();
			boolean protectedAir = hasHelmet(player) && hasTank(player);
			int air = air(player);
			if (!hazardous || protectedAir) {
				air = MAX_AIR;
			} else if (logicNow) {
				int drain = DRAIN_PER_SECOND * (EnvironmentManager.lowPressureHazard(player) ? 2 : 1);
				air = Math.max(0, air - drain);
			}
			setAir(player, air);
			if (hazardous && protectedAir && logicNow && tank != null && !player.isCreative()) {
				int nextDamage = Math.min(tank.getMaxDamage(), tank.getDamageValue() + TANK_DRAIN_PER_SECOND);
				tank.setDamageValue(nextDamage);
				int charge = Math.max(0, tank.getMaxDamage() - nextDamage);
				if (charge == 0) {
					player.sendSystemMessage(Component.literal("Réserve d'oxygène vide ! Rechargez-la au générateur d'oxygène."));
					SpaceCubism.LOGGER.info("POC OXYGEN_TANK_EMPTY player={} charge=0 max={}", player.getGameProfile().name(), tank.getMaxDamage());
				}
			}
			if (hazardous && !protectedAir && air <= 0 && hurtNow && player.isAlive() && !player.isCreative()) {
				boolean hurt = player.hurtServer(level, level.damageSources().drown(), DAMAGE);
				player.sendSystemMessage(Component.literal("Oxygène épuisé ! Mettez un casque spatial et une réserve d'oxygène."));
				SpaceCubism.LOGGER.info("POC OXYGEN_HURT player={} dim={} air={} damage={} hurt={} hp={}",
					player.getGameProfile().name(), level.dimension().identifier(), air, DAMAGE, hurt, player.getHealth());
			} else if (hazardous && !protectedAir && air == 0 && logNow) {
				player.sendSystemMessage(Component.literal("Oxygène épuisé ! Mettez un casque spatial et une réserve d'oxygène."));
			} else if (hazardous && !protectedAir && air <= 60 && logNow) {
				player.sendOverlayMessage(Component.literal("Oxygène faible : " + (air * 100 / MAX_AIR) + "% — casque et réserve d'oxygène requis"));
			}
			if (logNow) {
				int charge = tankCharge(player);
				String state = !hazardous ? "SAFE_AIR" : protectedAir ? "PROTECTED" : air <= 0 ? "EMPTY" : "DRAIN";
				SpaceCubism.LOGGER.info("POC OXYGEN player={} dim={} air={} max={} protected={} hazardous={} helmet={} tank={} charge={}/{} hp={} state={}",
					player.getGameProfile().name(), level.dimension().identifier(), air, MAX_AIR, protectedAir, hazardous,
					hasHelmet(player), hasTank(player), charge, tankCap, player.getHealth(), state);
			}
			if (syncNow) {
				EnvironmentManager.send(player, air, protectedAir, hazardous);
			}
		}
		saveTicks++;
		if (saveTicks >= 200) {
			saveTicks = 0;
			save(server);
		}
	}

	public static void send(ServerPlayer player) {
		ServerLevel level = player.level();
		EnvironmentManager.send(player, air(player), hasHelmet(player) && hasTank(player), hazardous(level));
	}

	public static int status(ServerPlayer player, int refill) {
		if (refill > 0) {
			setAir(player, refill);
		}
		ServerLevel level = player.level();
		int air = air(player);
		SpaceCubism.LOGGER.info("POC OXYGEN_STATUS player={} dim={} air={} max={} protected={} hazardous={} helmet={} tank={} charge={}/{} creative={}",
			player.getGameProfile().name(), level.dimension().identifier(), air, MAX_AIR, hasHelmet(player) && hasTank(player),
			hazardous(level), hasHelmet(player), hasTank(player), tankCharge(player), tankMax(player), player.isCreative());
		return air;
	}

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("space_cubism_oxygen.nbt");
	}

	public static void load(MinecraftServer server) {
		AIR.clear();
		try {
			Path path = file(server);
			if (!Files.exists(path)) return;
			CompoundTag root;
			try (InputStream in = Files.newInputStream(path)) {
				root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
			}
			CompoundTag players = root.getCompoundOrEmpty("players");
			for (String key : players.keySet()) {
				try {
					AIR.put(UUID.fromString(key), players.getIntOr(key, MAX_AIR));
				} catch (Exception ignored) {
				}
			}
		} catch (Exception e) {
			SpaceCubism.LOGGER.error("POC OXYGEN_LOAD_FAILED", e);
		}
	}

	public static void save(MinecraftServer server) {
		try {
			CompoundTag root = new CompoundTag();
			CompoundTag players = new CompoundTag();
			for (var entry : AIR.entrySet()) {
				players.putInt(entry.getKey().toString(), entry.getValue());
			}
			root.put("players", players);
			Path path = file(server);
			Files.createDirectories(path.getParent());
			try (OutputStream out = Files.newOutputStream(path)) {
				NbtIo.writeCompressed(root, out);
			}
		} catch (Exception e) {
			SpaceCubism.LOGGER.error("POC OXYGEN_SAVE_FAILED", e);
		}
	}

	public static void saveQuit(ServerPlayer player) {
		save(player.level().getServer());
	}

	// Kept for callers that only need the display helper.
	static boolean isSuitPiece(ItemStack stack, String name) {
		return held(stack, name);
	}
}
