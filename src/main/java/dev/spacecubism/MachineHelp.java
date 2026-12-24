package dev.spacecubism;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * In-game machine and recipe help indexed by machine: each machine lists its recipes with inputs and outputs.
 * Source data: {@code data/space_cubism/machine_help.json}. When EMI is installed the same entries are also
 * offered to EMI (see {@link EmiHelpPlugin}); the command stays as the common index / fallback.
 */
public final class MachineHelp {
	public record Recipe(String id, List<String> inputs, List<String> outputs) {}
	public record Machine(String id, String name, String description, List<Recipe> recipes) {}

	private static final List<Machine> MACHINES = new ArrayList<>();
	private static boolean loaded;

	private MachineHelp() {}

	private static synchronized void ensureLoaded() {
		if (loaded) return;
		loaded = true;
		try (var in = MachineHelp.class.getResourceAsStream("/data/space_cubism/machine_help.json")) {
			if (in == null) {
				SpaceCubism.LOGGER.error("POC HELP_LOAD_FAILED resource missing");
				return;
			}
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			for (var me : root.getAsJsonArray("machines")) {
				JsonObject mo = me.getAsJsonObject();
				List<Recipe> recipes = new ArrayList<>();
				for (var re : mo.getAsJsonArray("recipes")) {
					JsonObject ro = re.getAsJsonObject();
					recipes.add(new Recipe(ro.get("id").getAsString(), strings(ro.getAsJsonArray("inputs")), strings(ro.getAsJsonArray("outputs"))));
				}
				MACHINES.add(new Machine(mo.get("id").getAsString(), mo.get("name").getAsString(),
					mo.get("description").getAsString(), List.copyOf(recipes)));
			}
			SpaceCubism.LOGGER.info("POC HELP_LOADED machines={}", MACHINES.size());
		} catch (Exception e) {
			SpaceCubism.LOGGER.error("POC HELP_LOAD_FAILED", e);
		}
	}

	private static List<String> strings(JsonArray array) {
		List<String> list = new ArrayList<>();
		for (var e : array) list.add(e.getAsString());
		return List.copyOf(list);
	}

	public static List<Machine> machines() {
		ensureLoaded();
		return List.copyOf(MACHINES);
	}

	public static Machine machine(String id) {
		ensureLoaded();
		return MACHINES.stream().filter(m -> m.id().equalsIgnoreCase(id)).findFirst().orElse(null);
	}

	public static String emiPath() {
		return FabricLoader.getInstance().isModLoaded("emi") ? "EMI_PLUGIN" : "COMMAND_ONLY";
	}

	public static int help(CommandSourceStack source, String machineId) {
		ensureLoaded();
		if (machineId == null) {
			StringBuilder sb = new StringBuilder("Machines: ");
			for (Machine m : MACHINES) sb.append(m.id()).append(" (").append(m.recipes().size()).append(" recipes) ");
			sb.append("| help path=").append(emiPath());
			SpaceCubism.LOGGER.info("POC HELP_LIST path={} machines={}", emiPath(), MACHINES.size());
			source.sendSuccess(() -> Component.literal(sb.toString()), false);
			return 1;
		}
		Machine m = machine(machineId);
		if (m == null) {
			source.sendFailure(Component.literal("Unknown machine " + machineId));
			return 0;
		}
		StringBuilder sb = new StringBuilder(m.id() + " — " + m.name() + ": " + m.description() + " | ");
		for (Recipe r : m.recipes()) {
			String line = String.format("%s: %s -> %s", r.id(), String.join(" + ", r.inputs()), String.join(" + ", r.outputs()));
			sb.append(line).append(" | ");
			SpaceCubism.LOGGER.info("POC HELP machine={} recipe={} inputs=[{}] outputs=[{}]", m.id(), r.id(),
				String.join("; ", r.inputs()), String.join("; ", r.outputs()));
		}
		sb.append("path=").append(emiPath());
		source.sendSuccess(() -> Component.literal(sb.toString()), false);
		if (source.getEntity() instanceof ServerPlayer player) {
			// EMI is client-only: the server sends the request and the client opens it only when EMI is loaded.
			ServerPlayNetworking.send(player, new OpenHelpPayload(m.id()));
		}
		return 1;
	}
}
