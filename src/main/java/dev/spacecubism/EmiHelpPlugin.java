package dev.spacecubism;

import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.BasicEmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.WidgetHolder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;

import dev.emi.emi.api.EmiApi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * EMI integration: exposes the same machine help entries as EMI recipe categories, one category per machine,
 * so players browse inputs/outputs in EMI instead of a separate interface. The {@code /spacecubism help}
 * command stays available as the common index and as the fallback without EMI.
 */
public final class EmiHelpPlugin implements EmiPlugin {
	private static final Map<String, EmiRecipeCategory> CATEGORIES = new HashMap<>();

	@Override
	public void register(EmiRegistry registry) {
		SpaceCubism.LOGGER.info("POC HELP_EMI registered=true machines={}", MachineHelp.machines().size());
		for (MachineHelp.Machine machine : MachineHelp.machines()) {
			ItemLike icon = iconFor(machine.id());
			EmiRecipeCategory category = new EmiRecipeCategory(
				Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "help/" + machine.id()),
				EmiStack.of(icon));
			CATEGORIES.put(machine.id(), category);
			registry.addCategory(category);
			registry.addWorkstation(category, EmiStack.of(icon));
			for (MachineHelp.Recipe recipe : machine.recipes()) {
				registry.addRecipe(new HelpRecipe(category, machine, recipe));
			}
		}
	}

	public static boolean display(String machine) {
		EmiRecipeCategory category = CATEGORIES.get(machine == null ? "" : machine.toLowerCase(Locale.ROOT));
		if (category == null) return false;
		EmiApi.displayRecipeCategory(category);
		SpaceCubism.LOGGER.info("POC HELP_EMI_OPEN machine={} category={}", machine, category.getId());
		return true;
	}

	private static ItemLike iconFor(String machine) {
		return switch (machine.toLowerCase(Locale.ROOT)) {
			case "thruster" -> SpaceCubismBlocks.THRUSTER;
			case "fuel_refinery" -> Items.BLAST_FURNACE;
			case "oxygen_generator" -> Items.GLASS;
			case "survival_gear" -> SpaceCubismBlocks.OXYGEN_TANK;
			default -> Items.IRON_BLOCK;
		};
	}

	private static Item itemFor(String text) {
		String t = text.toLowerCase(Locale.ROOT);
		if (t.contains("red sand")) return Items.RED_SAND;
		if (t.contains("sand")) return Items.SAND;
		if (t.contains("ice")) return Items.ICE;
		if (t.contains("coal")) return Items.COAL;
		if (t.contains("blaze")) return Items.BLAZE_POWDER;
		if (t.contains("copper")) return Items.COPPER_INGOT;
		if (t.contains("iron nugget")) return Items.IRON_NUGGET;
		if (t.contains("iron ingot")) return Items.IRON_INGOT;
		if (t.contains("iron block")) return Items.IRON_BLOCK;
		if (t.contains("thruster")) return SpaceCubismBlocks.THRUSTER.asItem();
		if (t.contains("canister") && !t.contains("oxygen tank")) return SpaceCubismBlocks.OXYGEN_CANISTER;
		if (t.contains("oxygen tank")) return SpaceCubismBlocks.OXYGEN_TANK;
		if (t.contains("helmet")) return SpaceCubismBlocks.SPACE_SUIT_HELMET;
		if (t.contains("reinforced")) return SpaceCubismBlocks.REINFORCED_SUIT;
		if (t.contains("thermal")) return SpaceCubismBlocks.THERMAL_INSULATION;
		if (t.contains("heat shield")) return SpaceCubismBlocks.HEAT_SHIELD;
		if (t.contains("radiation shield")) return SpaceCubismBlocks.RAD_SHIELD;
		if (t.contains("anti-radiation")) return SpaceCubismBlocks.ANTIRAD_SHOT;
		if (t.contains("oxygen generator")) return SpaceCubismBlocks.OXYGEN_GENERATOR_ITEM;
		if (t.contains("airlock door")) return SpaceCubismBlocks.AIRLOCK_DOOR_ITEM;
		if (t.contains("airlock controller")) return SpaceCubismBlocks.AIRLOCK_CONTROLLER_ITEM;
		if (t.contains("oxygen")) return Items.GLASS_BOTTLE;
		if (t.contains("fuel")) return Items.LAVA_BUCKET;
		if (t.contains("hydrogen")) return Items.WATER_BUCKET;
		if (t.contains("silicon")) return Items.QUARTZ;
		return Items.IRON_BLOCK;
	}

	private static final class HelpRecipe extends BasicEmiRecipe {
		private final MachineHelp.Machine machine;
		private final MachineHelp.Recipe recipe;
		private final List<EmiIngredient> in;
		private final List<EmiStack> out;

		HelpRecipe(EmiRecipeCategory category, MachineHelp.Machine machine, MachineHelp.Recipe recipe) {
			super(category, Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "help/" + machine.id() + "/" + recipe.id()), 140, 42);
			this.machine = machine;
			this.recipe = recipe;
			this.in = new ArrayList<>();
			for (String s : recipe.inputs()) this.in.add(EmiStack.of(itemFor(s)));
			this.out = new ArrayList<>();
			for (String s : recipe.outputs()) this.out.add(EmiStack.of(itemFor(s)));
		}

		@Override
		public List<EmiIngredient> getInputs() {
			return this.in;
		}

		@Override
		public List<EmiStack> getOutputs() {
			return this.out;
		}

		@Override
		public void addWidgets(WidgetHolder widgets) {
			widgets.addText(Component.literal(this.machine.name() + " — " + this.machine.description()), 0, 0, 0x404040, false);
			widgets.addText(Component.literal("In: " + String.join(" + ", this.recipe.inputs())), 0, 14, 0x404040, false);
			widgets.addText(Component.literal("Out: " + String.join(" + ", this.recipe.outputs())), 0, 28, 0x404040, false);
		}
	}
}
