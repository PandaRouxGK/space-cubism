package dev.spacecubism;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Daily, weekly, monthly, quarterly and yearly quests. Definitions are loaded from
 * {@code data/space_cubism/quests.json}; progress is stored per player and per period key in
 * {@code space_cubism_quests/<uuid>.nbt}. When the period key changes (new day/week/month/quarter/year), the quest
 * counter resets. Completed quests are logged in {@code space_cubism_quests/completed.log}.
 */
public final class QuestManager {
	public enum Period {
		DAILY(1), WEEKLY(7), MONTHLY(30), QUARTERLY(90), YEARLY(360);
		public final int days;
		Period(int days) { this.days = days; }
		public long key(long day) { return day / this.days; }
	}

	public record Quest(String id, Period period, String objective, int target, String description, String reward) {}

	/** Sequential story quest: objective types reach_dimension, mine_block, craft_item, return_to_base. */
	public record ChainQuest(String id, String title, String text, String objective, String dimension, String item,
		String block, int target, String rewardText, int rewardXp, String rewardItem, int rewardCount) {}

	public static final class Progress {
		long periodKey;
		int progress;
		boolean completed;
		boolean claimed;
		long completedDay;
	}

	private static final List<Quest> QUESTS = new ArrayList<>();
	private static final List<ChainQuest> CHAIN = new ArrayList<>();
	private static boolean loaded;
	private static int chainTicks;
	private static final Map<java.util.UUID, Map<String, Progress>> PLAYERS = new LinkedHashMap<>();

	private QuestManager() {}

	private static synchronized void ensureLoaded() {
		if (loaded) {
			return;
		}
		loaded = true;
		try (var in = QuestManager.class.getResourceAsStream("/data/space_cubism/quests.json")) {
			if (in == null) {
				SpaceCubism.LOGGER.error("POC QUEST_LOAD_FAILED resource missing");
				return;
			}
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonArray array = root.getAsJsonArray("quests");
			for (var element : array) {
				JsonObject o = element.getAsJsonObject();
				QUESTS.add(new Quest(o.get("id").getAsString(), Period.valueOf(o.get("period").getAsString()),
					o.get("objective").getAsString(), o.get("target").getAsInt(),
					o.get("description").getAsString(), o.get("reward").getAsString()));
			}
			try (var chainIn = QuestManager.class.getResourceAsStream("/data/space_cubism/quest_chain.json")) {
				if (chainIn == null) {
					SpaceCubism.LOGGER.error("POC QUEST_CHAIN_LOAD_FAILED resource missing");
				} else {
					JsonObject chainRoot = JsonParser.parseReader(new InputStreamReader(chainIn, StandardCharsets.UTF_8)).getAsJsonObject();
					for (var element : chainRoot.getAsJsonArray("quests")) {
						JsonObject o = element.getAsJsonObject();
						CHAIN.add(new ChainQuest(o.get("id").getAsString(), optional(o, "title", o.get("id").getAsString()),
							optional(o, "text", ""), o.get("objective").getAsString(), optional(o, "dimension", ""),
							optional(o, "item", ""), optional(o, "block", "*"), o.get("target").getAsInt(),
							optional(o, "reward", ""), o.has("reward_xp") ? o.get("reward_xp").getAsInt() : 0,
							optional(o, "reward_item", ""), o.has("reward_count") ? o.get("reward_count").getAsInt() : 0));
					}
					SpaceCubism.LOGGER.info("POC QUEST_LOADED quests={} chain={}", QUESTS.size(), CHAIN.size());
				}
			} catch (Exception e) {
				SpaceCubism.LOGGER.error("POC QUEST_CHAIN_LOAD_FAILED", e);
			}
		} catch (Exception e) {
			SpaceCubism.LOGGER.error("POC QUEST_LOAD_FAILED", e);
		}
	}

	private static String optional(JsonObject object, String key, String fallback) {
		return object.has(key) ? object.get(key).getAsString() : fallback;
	}

	public static List<Quest> quests() {
		ensureLoaded();
		return List.copyOf(QUESTS);
	}

	public static List<ChainQuest> chainQuests() {
		ensureLoaded();
		return List.copyOf(CHAIN);
	}

	public static Quest quest(String id) {
		ensureLoaded();
		return QUESTS.stream().filter(q -> q.id().equals(id)).findFirst().orElse(null);
	}

	private static Path questDir(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("space_cubism_quests");
	}

	private static long currentDay(MinecraftServer server) {
		return server.overworld().getOverworldClockTime() / 24000L;
	}

	private static Map<String, Progress> load(MinecraftServer server, java.util.UUID uuid) {
		Map<String, Progress> map = PLAYERS.get(uuid);
		if (map != null) {
			return map;
		}
		map = new LinkedHashMap<>();
		Path file = questDir(server).resolve(uuid + ".nbt");
		if (Files.isRegularFile(file)) {
			try (var in = Files.newInputStream(file)) {
				CompoundTag root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
				ListTag list = root.getListOrEmpty("quests");
				for (Tag tag : list) {
					if (tag instanceof CompoundTag entry) {
						Progress p = new Progress();
						p.periodKey = entry.getLongOr("period_key", 0L);
						p.progress = entry.getIntOr("progress", 0);
						p.completed = entry.getBooleanOr("completed", false);
						p.claimed = entry.getBooleanOr("claimed", false);
						p.completedDay = entry.getLongOr("completed_day", 0L);
						map.put(entry.getStringOr("id", ""), p);
					}
				}
			} catch (Exception e) {
				SpaceCubism.LOGGER.error("POC QUEST_READ_FAILED uuid={}", uuid, e);
			}
		}
		PLAYERS.put(uuid, map);
		return map;
	}

	private static void save(MinecraftServer server, java.util.UUID uuid, Map<String, Progress> map) {
		try {
			Path dir = questDir(server);
			Files.createDirectories(dir);
			CompoundTag root = new CompoundTag();
			ListTag list = new ListTag();
			for (var e : map.entrySet()) {
				CompoundTag entry = new CompoundTag();
				entry.putString("id", e.getKey());
				entry.putLong("period_key", e.getValue().periodKey);
				entry.putInt("progress", e.getValue().progress);
				entry.putBoolean("completed", e.getValue().completed);
				entry.putBoolean("claimed", e.getValue().claimed);
				entry.putLong("completed_day", e.getValue().completedDay);
				list.add(entry);
			}
			root.put("quests", list);
			Path file = dir.resolve(uuid + ".nbt");
			try (OutputStream out = Files.newOutputStream(file)) {
				NbtIo.writeCompressed(root, out);
			}
		} catch (Exception e) {
			SpaceCubism.LOGGER.error("POC QUEST_SAVE_FAILED uuid={}", uuid, e);
		}
	}

	private static void appendCompletedLog(MinecraftServer server, ServerPlayer player, Quest quest, long day, long periodKey) {
		try {
			Path dir = questDir(server);
			Files.createDirectories(dir);
			Path log = dir.resolve("completed.log");
			String line = String.format(Locale.ROOT, "%s player=%s quest=%s period=%s period_key=%d day=%d reward=%s%n",
				Instant.now(), player.getGameProfile().name(), quest.id(), quest.period(), periodKey, day, quest.reward());
			Files.writeString(log, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (Exception e) {
			SpaceCubism.LOGGER.error("POC QUEST_LOG_FAILED", e);
		}
	}

	/** Must be called on the server thread. */
	private static Progress progressFor(ServerPlayer player, Quest quest, Map<String, Progress> map) {
		long day = currentDay(player.level().getServer());
		long key = quest.period().key(day);
		Progress p = map.get(quest.id());
		if (p == null) {
			p = new Progress();
			p.periodKey = key;
			map.put(quest.id(), p);
		} else if (p.periodKey != key) {
			SpaceCubism.LOGGER.info("POC QUEST_RESET player={} quest={} period={} old_key={} new_key={} old_progress={}",
				player.getGameProfile().name(), quest.id(), quest.period(), p.periodKey, key, p.progress);
			p.periodKey = key;
			p.progress = 0;
			p.completed = false;
			p.completedDay = 0;
		}
		return p;
	}

	public static void onObjective(ServerPlayer player, String objective) {
		ensureLoaded();
		boolean dirty = false;
		Map<String, Progress> map = load(player.level().getServer(), player.getUUID());
		for (Quest quest : QUESTS) {
			if (!quest.objective().equals(objective)) {
				continue;
			}
			Progress p = progressFor(player, quest, map);
			if (p.completed) {
				continue;
			}
			p.progress++;
			dirty = true;
			SpaceCubism.LOGGER.info("POC QUEST_PROGRESS player={} quest={} period={} progress={}/{}",
				player.getGameProfile().name(), quest.id(), quest.period(), p.progress, quest.target());
			completeIfDone(player, quest, p);
		}
		if (dirty) {
			save(player.level().getServer(), player.getUUID(), map);
		}
	}

	private static void completeIfDone(ServerPlayer player, Quest quest, Progress p) {
		if (!p.completed && p.progress >= quest.target()) {
			p.completed = true;
			p.completedDay = currentDay(player.level().getServer());
			SpaceCubism.LOGGER.info("POC QUEST_COMPLETE player={} quest={} period={} day={} reward={}",
				player.getGameProfile().name(), quest.id(), quest.period(), p.completedDay, quest.reward());
			appendCompletedLog(player.level().getServer(), player, quest, p.completedDay, p.periodKey);
			player.sendSystemMessage(Component.literal("Quest complete: " + quest.id() + " (" + quest.reward() + ")"));
		}
	}

	public static int credit(CommandSourceStack source, String questId, int amount) {
		ensureLoaded();
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception e) {
			source.sendFailure(Component.literal("A player is needed"));
			return 0;
		}
		if (CHAIN.stream().anyMatch(c -> c.id().equals(questId))) {
			Map<String, Progress> chainMap = load(player.level().getServer(), player.getUUID());
			ChainQuest active = currentChain(chainMap);
			if (active == null || !active.id().equals(questId)) {
				source.sendFailure(Component.literal("Quest not active: " + questId + " (current=" + (active == null ? "none" : active.id()) + ")"));
				return 0;
			}
			Progress cp = chainProgress(chainMap, active);
			updateChain(player, chainMap, active, cp.progress + amount);
			save(player.level().getServer(), player.getUUID(), chainMap);
			SpaceCubism.LOGGER.info("POC QUEST_CHAIN_CREDIT player={} quest={} progress={}/{} completed={}",
				player.getGameProfile().name(), active.id(), Math.min(cp.progress, active.target()), active.target(), cp.completed);
			Progress finalCp = cp;
			source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "%s [CHAIN %s] progress=%d/%d completed=%s",
				active.id(), active.objective(), Math.min(finalCp.progress, active.target()), active.target(), finalCp.completed)), false);
			return 1;
		}
		Quest quest = quest(questId);
		if (quest == null) {
			source.sendFailure(Component.literal("Unknown quest " + questId));
			return 0;
		}
		Map<String, Progress> map = load(player.level().getServer(), player.getUUID());
		Progress p = progressFor(player, quest, map);
		if (!p.completed) {
			p.progress += amount;
			SpaceCubism.LOGGER.info("POC QUEST_PROGRESS player={} quest={} period={} progress={}/{} source=command",
				player.getGameProfile().name(), quest.id(), quest.period(), p.progress, quest.target());
			completeIfDone(player, quest, p);
		}
		save(player.level().getServer(), player.getUUID(), map);
		Progress finalP = p;
		source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "%s [%s] progress=%d/%d completed=%s",
			quest.id(), quest.period(), Math.min(finalP.progress, quest.target()), quest.target(), finalP.completed)), false);
		return 1;
	}

	public static int list(CommandSourceStack source, String periodFilter) {
		ensureLoaded();
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception e) {
			source.sendFailure(Component.literal("A player is needed"));
			return 0;
		}
		Map<String, Progress> map = load(player.level().getServer(), player.getUUID());
		StringBuilder sb = new StringBuilder();
		for (Quest quest : QUESTS) {
			if (periodFilter != null && !quest.period().name().equalsIgnoreCase(periodFilter)) {
				continue;
			}
			Progress p = progressFor(player, quest, map);
			sb.append(String.format(Locale.ROOT, "%s[%s] %d/%d%s | ", quest.id(), quest.period(),
				Math.min(p.progress, quest.target()), quest.target(), p.completed ? " DONE" : ""));
		}
		save(player.level().getServer(), player.getUUID(), map);
		String text = sb.length() == 0 ? "(no quest)" : sb.toString();
		SpaceCubism.LOGGER.info("POC QUEST_LIST player={} filter={} text={}", player.getGameProfile().name(), periodFilter, text);
		source.sendSuccess(() -> Component.literal(text), false);
		return 1;
	}

	public static int completed(CommandSourceStack source) {
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception e) {
			source.sendFailure(Component.literal("A player is needed"));
			return 0;
		}
		Map<String, Progress> map = load(player.level().getServer(), player.getUUID());
		StringBuilder sb = new StringBuilder();
		for (Quest quest : QUESTS) {
			Progress p = map.get(quest.id());
			if (p != null && p.completed) {
				sb.append(quest.id()).append("[day ").append(p.completedDay).append("] ");
			}
		}
		String text = sb.length() == 0 ? "(no completed quest)" : sb.toString();
		SpaceCubism.LOGGER.info("POC QUEST_COMPLETED_LIST player={} text={}", player.getGameProfile().name(), text);
		source.sendSuccess(() -> Component.literal(text), false);
		return 1;
	}

	// ---- Sequential story chain (J5-4) ----

	private static Item itemById(String id) {
		if (id == null || id.isEmpty()) return null;
		String[] parts = id.split(":", 2);
		Identifier ident = parts.length == 2 ? Identifier.fromNamespaceAndPath(parts[0], parts[1])
			: Identifier.fromNamespaceAndPath("minecraft", id);
		return BuiltInRegistries.ITEM.getValue(ident);
	}

	private static int countItem(ServerPlayer player, String id) {
		Item wanted = itemById(id);
		if (wanted == null) return 0;
		int count = 0;
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!stack.isEmpty() && stack.getItem() == wanted) count += stack.getCount();
		}
		return count;
	}

	private static ChainQuest currentChain(Map<String, Progress> map) {
		for (ChainQuest q : CHAIN) {
			Progress p = map.get(q.id());
			if (p == null || !p.claimed) return q;
		}
		return null;
	}

	private static Progress chainProgress(Map<String, Progress> map, ChainQuest q) {
		Progress p = map.get(q.id());
		if (p == null) {
			p = new Progress();
			map.put(q.id(), p);
		}
		return p;
	}

	private static boolean updateChain(ServerPlayer player, Map<String, Progress> map, ChainQuest q, int value) {
		Progress p = chainProgress(map, q);
		if (p.completed) return false;
		int next = Math.min(q.target(), Math.max(p.progress, value));
		if (next == p.progress) return false;
		p.progress = next;
		SpaceCubism.LOGGER.info("POC QUEST_CHAIN_PROGRESS player={} quest={} objective={} progress={}/{}",
			player.getGameProfile().name(), q.id(), q.objective(), p.progress, q.target());
		if (p.progress >= q.target()) {
			p.completed = true;
			SpaceCubism.LOGGER.info("POC QUEST_CHAIN_READY player={} quest={} title=\"{}\" reward=\"{}\"",
				player.getGameProfile().name(), q.id(), q.title(), q.rewardText());
			player.sendSystemMessage(Component.literal("Quête prête : " + q.title() + " — /spacecubism quest claim"));
		}
		return true;
	}

	/** Real gameplay event: a player breaks a block. */
	public static void onBlockBreak(Level level, Player player, BlockState state) {
		if (!(player instanceof ServerPlayer sp)) return;
		ensureLoaded();
		Map<String, Progress> map = load(level.getServer(), sp.getUUID());
		ChainQuest q = currentChain(map);
		if (q == null || !q.objective().equals("mine_block")) return;
		String dim = level.dimension().identifier().toString();
		if (!q.dimension().isEmpty() && !q.dimension().equals(dim)) return;
		if (q.block() != null && !q.block().isEmpty() && !"*".equals(q.block())) {
			String broken = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
			if (!q.block().equals(broken)) return;
		}
		if (updateChain(sp, map, q, chainProgress(map, q).progress + 1)) {
			save(level.getServer(), sp.getUUID(), map);
		}
	}

	/** Server tick: checks reach, return to base and crafted item objectives. */
	public static void tickChain(MinecraftServer server) {
		ensureLoaded();
		chainTicks++;
		if (chainTicks % 10 != 0) return;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			Map<String, Progress> map = load(server, player.getUUID());
			ChainQuest q = currentChain(map);
			if (q == null) continue;
			Progress p = chainProgress(map, q);
			if (p.completed) continue;
			boolean dirty = false;
			String dim = player.level().dimension().identifier().toString();
			switch (q.objective()) {
				case "reach_dimension" -> {
					if (q.dimension().equals(dim)) dirty = updateChain(player, map, q, q.target());
				}
				case "return_to_base" -> {
					if (q.dimension().equals(dim)) {
						// Base area: within 512 blocks of the overworld origin (where /spacecubism tp overworld lands).
						double dx = player.getX() - 0.5;
						double dz = player.getZ() - 0.5;
						if (dx * dx + dz * dz <= 512.0 * 512.0) dirty = updateChain(player, map, q, q.target());
					}
				}
				case "craft_item" -> {
					int have = countItem(player, q.item());
					if (have > 0) dirty = updateChain(player, map, q, have);
				}
				default -> { }
			}
			if (dirty) save(server, player.getUUID(), map);
		}
	}

	public static int claim(CommandSourceStack source) {
		ensureLoaded();
		if (!(source.getEntity() instanceof ServerPlayer player)) {
			source.sendFailure(Component.literal("A player is needed"));
			return 0;
		}
		MinecraftServer server = player.level().getServer();
		Map<String, Progress> map = load(server, player.getUUID());
		ChainQuest q = currentChain(map);
		if (q == null) {
			source.sendFailure(Component.literal("Toutes les quêtes sont terminées."));
			return 0;
		}
		Progress p = chainProgress(map, q);
		if (!p.completed) {
			source.sendFailure(Component.literal("Quête active : " + q.title() + " — " + q.text() + " (" + p.progress + "/" + q.target() + ")"));
			return 0;
		}
		if (q.rewardXp() > 0) player.giveExperiencePoints(q.rewardXp());
		if (!q.rewardItem().isEmpty() && q.rewardCount() > 0) {
			Item item = itemById(q.rewardItem());
			if (item != null) {
				ItemStack stack = new ItemStack(item, q.rewardCount());
				if (!player.getInventory().add(stack)) {
					net.minecraft.world.entity.item.ItemEntity dropped = new net.minecraft.world.entity.item.ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), stack);
					player.level().addFreshEntity(dropped);
				}
			}
		}
		p.claimed = true;
		p.completedDay = currentDay(server);
		ChainQuest next = currentChain(map);
		SpaceCubism.LOGGER.info("POC QUEST_CHAIN_CLAIMED player={} quest={} reward=\"{}\" next={}",
			player.getGameProfile().name(), q.id(), q.rewardText(), next == null ? "none" : next.id());
		player.sendSystemMessage(Component.literal("Quête rendue : " + q.title() + " (" + q.rewardText() + ")"));
		save(server, player.getUUID(), map);
		if (next == null) {
			SpaceCubism.LOGGER.info("POC QUEST_CHAIN_DONE player={}", player.getGameProfile().name());
			player.sendSystemMessage(Component.literal("Chaîne de quêtes terminée."));
		} else {
			player.sendSystemMessage(Component.literal("Nouvelle quête : " + next.title() + " — " + next.text()));
		}
		source.sendSuccess(() -> Component.literal("claimed " + q.id() + " -> " + (next == null ? "DONE" : next.id())), false);
		return 1;
	}

	public static int chainList(CommandSourceStack source) {
		ensureLoaded();
		if (!(source.getEntity() instanceof ServerPlayer player)) {
			source.sendFailure(Component.literal("A player is needed"));
			return 0;
		}
		Map<String, Progress> map = load(player.level().getServer(), player.getUUID());
		ChainQuest current = currentChain(map);
		StringBuilder sb = new StringBuilder();
		for (ChainQuest q : CHAIN) {
			Progress p = map.get(q.id());
			String status = p != null && p.claimed ? "CLAIMED" : p != null && p.completed ? "READY" : q == current ? "ACTIVE" : "LOCKED";
			int prog = p == null ? 0 : Math.min(p.progress, q.target());
			sb.append(q.id()).append('[').append(status).append(' ').append(prog).append('/').append(q.target()).append("] ");
		}
		String text = sb.toString().trim();
		SpaceCubism.LOGGER.info("POC QUEST_CHAIN_LIST player={} current={} text={}", player.getGameProfile().name(),
			current == null ? "none" : current.id(), text);
		source.sendSuccess(() -> Component.literal(text), false);
		return 1;
	}
}
