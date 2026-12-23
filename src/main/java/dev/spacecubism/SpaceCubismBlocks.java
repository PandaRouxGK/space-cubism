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
	public static final Item OXYGEN_TANK = simpleItem("oxygen_tank", 1);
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

	private static Item simpleItem(String name, int maxStack) {
		Identifier id = Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, name);
		return Registry.register(BuiltInRegistries.ITEM, id,
			new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)).stacksTo(maxStack)));
	}

	public static void register() {
		// Static fields register the blocks, items and block entity types when the class loads.
	}
}
