package neko.areaminer.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import neko.areaminer.Safety;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
	/**
	 * A server adds up the fall until the client reports the ground, so report it before three blocks are reached.
	 * Not while gliding: it would close the elytra.
	 */
	@ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;onGround()Z"))
	private boolean areaMiner$noFallDamage(boolean onGround) {
		LocalPlayer player = (LocalPlayer) (Object) this;
		return onGround || player.fallDistance > 2 && !player.isFallFlying() && Safety.ignoresFalls(player);
	}
}
