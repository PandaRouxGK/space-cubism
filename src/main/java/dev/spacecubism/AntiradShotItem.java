package dev.spacecubism;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Anti-radiation shot: right-click to lower the radiation dose by 50 mSv. One item is consumed. */
public class AntiradShotItem extends Item {
	public static final int REDUCTION_MILLI = 50;

	public AntiradShotItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer sp) {
			int before = EnvironmentManager.radiation(sp);
			if (before <= 0) {
				sp.sendSystemMessage(Component.literal("Aucune radiation à traiter (dose 0 mSv).").withStyle(ChatFormatting.GRAY));
				return InteractionResult.FAIL;
			}
			int after = EnvironmentManager.treatRadiation(sp, REDUCTION_MILLI);
			sp.sendSystemMessage(Component.literal("Antidote anti-radiations : dose " + before + " -> " + after + " mSv."));
			sp.level().playSound(null, sp.blockPosition(), SoundEvents.HONEY_DRINK, SoundSource.PLAYERS, 1.0F, 1.0F);
			if (!sp.isCreative()) {
				sp.getItemInHand(hand).shrink(1);
				EnvironmentManager.save(sp.level().getServer());
			}
		}
		return InteractionResult.SUCCESS;
	}
}
