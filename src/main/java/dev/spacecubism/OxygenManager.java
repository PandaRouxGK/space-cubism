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
 * and an oxygen tank in the inventory, the player loses air, then takes damage with a clear message. With both
 * items the player refills and survives. Air is saved on disk and sent to the client for the HUD.
 */
public final class OxygenManager {
	public static final int MAX_AIR = 200;
	public static final int DRAIN_PER_SECOND = 20;
	public static final float DAMAGE = 4.0F;
	private static final int LOG_TICKS = 20;

	private static final Map<UUID, Integer> AIR = new HashMap<>();
	private static int tickCounter;
	private static int saveTicks;

	private OxygenManager() {}

	public static ItemStack helmetStack() {
		Item item = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "space_suit_helmet"));
		return new ItemStack(item);
	}

	public static ItemStack tankStack() {
		Item item = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "oxygen_tank"));
		return new ItemStack(item);
	}

	public static boolean hazardous(ServerLevel level) {
		ResourceKey<Level> dim = level.dimension();
		return dim.equals(SpaceCubism.LUNA) || dim.equals(SpaceCubism.MARS) || dim.equals(SpaceCubism.VENUS) || dim.equals(SpaceCubism.SPACE);
	}

	public static boolean hasHelmet(ServerPlayer player) {
		ItemStack head = player.getItemBySlot(EquipmentSlot.HEAD);
		return !head.isEmpty() && BuiltInRegistries.ITEM.getKey(head.getItem()).equals(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "space_suit_helmet"));
	}

	public static boolean hasTank(ServerPlayer player) {
		Item tank = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "oxygen_tank"));
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!stack.isEmpty() && stack.getItem() == tank) {
				return true;
			}
		}
		return false;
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
			boolean hazardous = hazardous(level);
			boolean protectedAir = hasHelmet(player) && hasTank(player);
			int air = air(player);
			if (!hazardous || protectedAir) {
				air = MAX_AIR;
			} else if (logicNow) {
				air = Math.max(0, air - DRAIN_PER_SECOND);
			}
			setAir(player, air);
			if (hazardous && !protectedAir && air <= 0 && hurtNow && player.isAlive()) {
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
				String state = !hazardous ? "SAFE_AIR" : protectedAir ? "PROTECTED" : air <= 0 ? "EMPTY" : "DRAIN";
				SpaceCubism.LOGGER.info("POC OXYGEN player={} dim={} air={} max={} protected={} hazardous={} helmet={} tank={} hp={} state={}",
					player.getGameProfile().name(), level.dimension().identifier(), air, MAX_AIR, protectedAir, hazardous,
					hasHelmet(player), hasTank(player), player.getHealth(), state);
			}
			if (syncNow) {
				ServerPlayNetworking.send(player, new OxygenPayload(air, MAX_AIR, protectedAir, hazardous));
			}
		}
		saveTicks++;
		if (saveTicks >= 200) {
			saveTicks = 0;
			save(server);
		}
	}

	public static int status(ServerPlayer player, int refill) {
		if (refill > 0) {
			setAir(player, refill);
		}
		ServerLevel level = player.level();
		int air = air(player);
		SpaceCubism.LOGGER.info("POC OXYGEN_STATUS player={} dim={} air={} max={} protected={} hazardous={} helmet={} tank={}",
			player.getGameProfile().name(), level.dimension().identifier(), air, MAX_AIR, hasHelmet(player) && hasTank(player),
			hazardous(level), hasHelmet(player), hasTank(player));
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
}
