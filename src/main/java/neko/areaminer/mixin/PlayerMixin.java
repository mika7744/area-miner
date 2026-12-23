package neko.areaminer.mixin;

import neko.areaminer.Safety;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class PlayerMixin {
	@Inject(method = "causeFallDamage", at = @At("HEAD"), cancellable = true)
	private void areaMiner$noFallDamage(double distance, float multiplier, DamageSource source, CallbackInfoReturnable<Boolean> cir) {
		if (Safety.ignoresFalls((Player) (Object) this)) {
			cir.setReturnValue(false);
		}
	}
}
