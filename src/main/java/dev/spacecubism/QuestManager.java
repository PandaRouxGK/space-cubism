package dev.spacecubism;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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

	public static final class Progress {
		long periodKey;
		int progress;
		boolean completed;
		long completedDay;
	}

	private static final List<Quest> QUESTS = new ArrayList<>();
	private static boolean loaded;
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
			SpaceCubism.LOGGER.info("POC QUEST_LOADED quests={}", QUESTS.size());
		} catch (Exception e) {
			SpaceCubism.LOGGER.error("POC QUEST_LOAD_FAILED", e);
		}
	}

	public static List<Quest> quests() {
		ensureLoaded();
		return List.copyOf(QUESTS);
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
}
