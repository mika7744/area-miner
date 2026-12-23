package neko.areaminer.mixin;

import neko.areaminer.AreaMinerClient;
import neko.areaminer.Freecam;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	/** With the free camera, clicks would hit whatever the player happens to face. */
	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void areaMiner$noAttack(CallbackInfoReturnable<Boolean> cir) {
		if (Freecam.isActive()) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = {"startUseItem", "pickBlock"}, at = @At("HEAD"), cancellable = true)
	private void areaMiner$noUse(CallbackInfo ci) {
		if (Freecam.isActive()) {
			ci.cancel();
		}
	}

	/** Vanilla aborts block breaking every tick the attack key is up; keep our breaking progress. */
	@Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
	private void areaMiner$keepBreaking(boolean attackHeld, CallbackInfo ci) {
		if (AreaMinerClient.MINER.isBreaking() || Freecam.isActive()) {
			ci.cancel();
		}
	}
}
