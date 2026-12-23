package dev.spacecubism.mixin;

import dev.ryanhcode.sable.api.entity.EntitySubLevelUtil;
import dev.spacecubism.PlayerGravity;
import net.minecraft.world.entity.Entity;
import org.joml.Quaterniondc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Plugs the smoothed, server-synchronized gravity frame into Sable's entity orientation hook. */
@Mixin(EntitySubLevelUtil.class)
public abstract class EntitySubLevelUtilMixin {
	@Inject(method = "getCustomEntityOrientation", at = @At("RETURN"), cancellable = true, remap = false)
	private static void spacecubism$orientation(Entity entity, float partialTicks, CallbackInfoReturnable<Quaterniondc> cir) {
		Quaterniondc smoothed = PlayerGravity.orientation(entity, partialTicks);
		if (smoothed != null) {
			cir.setReturnValue(smoothed);
		}
	}

	@Inject(method = "hasCustomEntityOrientation", at = @At("RETURN"), cancellable = true, remap = false)
	private static void spacecubism$hasOrientation(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (PlayerGravity.hasOrientation(entity)) {
			cir.setReturnValue(true);
		}
	}
}
