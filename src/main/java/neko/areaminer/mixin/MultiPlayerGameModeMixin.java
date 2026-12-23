package neko.areaminer.mixin;

import neko.areaminer.AreaMinerClient;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
	/** Vanilla stops eating every tick the use key is up; let the miner finish its meal. */
	@Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
	private void areaMiner$keepEating(Player player, CallbackInfo ci) {
		if (AreaMinerClient.MINER.isEating()) {
			ci.cancel();
		}
	}
}
