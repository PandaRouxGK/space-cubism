package dev.spacecubism;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Airlock controller of J5-3.
 * Short two-way cycle: pressurizing closes and locks the nearby doors for 3 s, then seals the room (lapis).
 * Depressurizing keeps the room safe and the doors locked for 3 s, then opens the doors for 4 s before they
 * close themselves. During a cycle the player cannot pass the doors.
 */
public class AirlockControllerBlock extends Block {
	public static final BooleanProperty PRESSURIZED = BlockStateProperties.POWERED;
	public static final BooleanProperty CYCLING = BooleanProperty.create("cycling");
	public static final int CYCLE_TICKS = 60;
	public static final int DOOR_OPEN_TICKS = 80;
	private static final int DOOR_RANGE = 8;

	public AirlockControllerBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(PRESSURIZED, false).setValue(CYCLING, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(PRESSURIZED, CYCLING);
	}

	private static List<BlockPos> doors(Level level, BlockPos pos) {
		List<BlockPos> found = new ArrayList<>();
		for (int x = -DOOR_RANGE; x <= DOOR_RANGE; x++) {
			for (int y = -DOOR_RANGE; y <= DOOR_RANGE; y++) {
				for (int z = -DOOR_RANGE; z <= DOOR_RANGE; z++) {
					BlockPos q = pos.offset(x, y, z);
					if (level.getBlockState(q).is(SpaceCubismBlocks.AIRLOCK_DOOR)) {
						found.add(q);
					}
				}
			}
		}
		return found;
	}

	private static void setDoors(ServerLevel level, BlockPos controller, boolean open, boolean scheduleClose) {
		for (BlockPos q : doors(level, controller)) {
			BlockState door = level.getBlockState(q);
			if (!door.is(SpaceCubismBlocks.AIRLOCK_DOOR)) continue;
			level.setBlock(q, door.setValue(AirlockDoorBlock.OPEN, open), 3);
			if (open && scheduleClose) {
				level.scheduleTick(q, SpaceCubismBlocks.AIRLOCK_DOOR, DOOR_OPEN_TICKS);
			}
		}
	}

	private static void tell(ServerLevel level, BlockPos pos, String text) {
		for (ServerPlayer player : level.players()) {
			if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 24.0 * 24.0) {
				player.sendSystemMessage(Component.literal(text));
			}
		}
	}

	private static InteractionResult trigger(BlockState state, Level level, BlockPos pos, Player player) {
		if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
			return InteractionResult.SUCCESS;
		}
		boolean pressurized = state.getValue(PRESSURIZED);
		boolean cycling = state.getValue(CYCLING);
		if (cycling) {
			if (player instanceof ServerPlayer sp) {
				sp.sendSystemMessage(Component.literal("Cycle de sas en cours : porte verrouillée."));
			}
			return InteractionResult.SUCCESS;
		}
		if (!pressurized) {
			// Start pressurizing: lock doors first, keep the room unpressurized until the cycle ends.
			setDoors(serverLevel, pos, false, false);
			serverLevel.setBlock(pos, state.setValue(CYCLING, true).setValue(PRESSURIZED, false), 3);
			serverLevel.scheduleTick(pos, SpaceCubismBlocks.AIRLOCK_CONTROLLER, CYCLE_TICKS);
			tell(serverLevel, pos, "Pressurisation en cours : porte verrouillée (3 s).");
			SpaceCubism.LOGGER.info("POC AIRLOCK phase=PRESSURIZING player={} pos={} doors={} pressurized=false cycling=true",
				player.getGameProfile().name(), pos.toShortString(), doors(serverLevel, pos).size());
		} else {
			// Start depressurizing: keep the room pressurized and the doors locked until the cycle ends.
			setDoors(serverLevel, pos, false, false);
			serverLevel.setBlock(pos, state.setValue(CYCLING, true).setValue(PRESSURIZED, true), 3);
			serverLevel.scheduleTick(pos, SpaceCubismBlocks.AIRLOCK_CONTROLLER, CYCLE_TICKS);
			tell(serverLevel, pos, "Dépressurisation en cours : porte verrouillée (3 s).");
			SpaceCubism.LOGGER.info("POC AIRLOCK phase=DEPRESSURIZING player={} pos={} doors={} pressurized=true cycling=true",
				player.getGameProfile().name(), pos.toShortString(), doors(serverLevel, pos).size());
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (!state.getValue(CYCLING)) return;
		boolean wasPressurized = state.getValue(PRESSURIZED);
		if (!wasPressurized) {
			level.setBlock(pos, state.setValue(CYCLING, false).setValue(PRESSURIZED, true), 3);
			tell(level, pos, "Sas pressurisé : vous pouvez retirer le casque.");
			SpaceCubism.LOGGER.info("POC AIRLOCK phase=PRESSURIZED pos={} doors={} pressurized=true cycling=false",
				pos.toShortString(), doors(level, pos).size());
		} else {
			level.setBlock(pos, state.setValue(CYCLING, false).setValue(PRESSURIZED, false), 3);
			setDoors(level, pos, true, true);
			tell(level, pos, "Sas dépressurisé : porte ouverte 4 s, fermeture automatique.");
			SpaceCubism.LOGGER.info("POC AIRLOCK phase=DEPRESSURIZED pos={} doors={} pressurized=false cycling=false door_open=true",
				pos.toShortString(), doors(level, pos).size());
		}
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return trigger(state, level, pos, player);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		return trigger(state, level, pos, player);
	}
}
