package dev.spacecubism;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/** Airlock controller: right-click toggles pressurization of the closed room around it. */
public class AirlockControllerBlock extends Block {
	public static final BooleanProperty PRESSURIZED = BlockStateProperties.POWERED;

	public AirlockControllerBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(PRESSURIZED, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(PRESSURIZED);
	}

	private InteractionResult toggle(BlockState state, Level level, BlockPos pos, Player player) {
		if (!level.isClientSide() && player instanceof ServerPlayer sp) {
			boolean now = !state.getValue(PRESSURIZED);
			level.setBlock(pos, state.setValue(PRESSURIZED, now), 3);
			if (now) {
				sp.sendSystemMessage(Component.literal("Sas pressurisé. Vous pouvez retirer le casque dans la pièce."));
			} else {
				sp.sendSystemMessage(Component.literal("Sas dépressurisé. Remettez le casque avant de sortir."));
			}
			SpaceCubism.LOGGER.info("POC AIRLOCK player={} pos={} pressurized={} sheltered={}", sp.getGameProfile().name(), pos.toShortString(), now, EnvironmentManager.isSheltered(sp));
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return toggle(state, level, pos, player);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		return toggle(state, level, pos, player);
	}
}
