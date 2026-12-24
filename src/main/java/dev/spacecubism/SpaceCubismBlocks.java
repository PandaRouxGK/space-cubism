package dev.spacecubism;

import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Blocks of Space Cubism. */
public final class SpaceCubismBlocks {
	public static final Block THRUSTER = block("thruster", new ThrusterBlock(properties("thruster")));
	public static final Item THRUSTER_ITEM = item(THRUSTER);
	public static final Item SPACE_SUIT_HELMET = simpleItem("space_suit_helmet", 1);
	public static final Item REINFORCED_SUIT = simpleItem("reinforced_suit", 1);
	public static final Item THERMAL_INSULATION = simpleItem("thermal_insulation", 1);
	public static final Item HEAT_SHIELD = simpleItem("heat_shield", 1);
	public static final Item RAD_SHIELD = simpleItem("rad_shield", 1);
	public static final Item ANTIRAD_SHOT = Registry.register(BuiltInRegistries.ITEM,
		Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "antirad_shot"),
		new AntiradShotItem(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "antirad_shot"))).stacksTo(1)));
	public static final Item OXYGEN_TANK = durableItem("oxygen_tank", OxygenManager.TANK_MAX);
	public static final Item OXYGEN_CANISTER = simpleItem("oxygen_canister", 16);
	public static final Block OXYGEN_GENERATOR = block("oxygen_generator", new OxygenGeneratorBlock(properties("oxygen_generator")));
	public static final Item OXYGEN_GENERATOR_ITEM = item(OXYGEN_GENERATOR);
	public static final Block AIRLOCK_CONTROLLER = block("airlock_controller", new AirlockControllerBlock(properties("airlock_controller")));
	public static final Item AIRLOCK_CONTROLLER_ITEM = item(AIRLOCK_CONTROLLER);
	public static final Block AIRLOCK_DOOR = block("airlock_door", new AirlockDoorBlock(properties("airlock_door")));
	public static final Item AIRLOCK_DOOR_ITEM = item(AIRLOCK_DOOR);
	public static final BlockEntityType<ThrusterBlockEntity> THRUSTER_ENTITY = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE,
		Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "thruster"),
		FabricBlockEntityTypeBuilder.create(ThrusterBlockEntity::new, THRUSTER).build()
	);

	private SpaceCubismBlocks() {}

	private static BlockBehaviour.Properties properties(String name) {
		Identifier id = Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, name);
		return BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK).setId(ResourceKey.create(Registries.BLOCK, id));
	}

	private static Block block(String name, Block block) {
		Identifier id = Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, name);
		return Registry.register(BuiltInRegistries.BLOCK, id, block);
	}

	private static Item item(Block block) {
		Identifier id = BuiltInRegistries.BLOCK.getKey(block);
		return Registry.register(
			BuiltInRegistries.ITEM, id,
			new BlockItem(block, new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)).useBlockDescriptionPrefix())
		);
	}

	private static Item durableItem(String name, int durability) {
		Identifier id = Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, name);
		return Registry.register(BuiltInRegistries.ITEM, id,
			new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)).stacksTo(1).durability(durability)));
	}

	private static Item simpleItem(String name, int maxStack) {
		Identifier id = Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, name);
		return Registry.register(BuiltInRegistries.ITEM, id,
			new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)).stacksTo(maxStack)));
	}

	public static void register() {
		// Static fields register the blocks, items and block entity types when the class loads.
	}
}
