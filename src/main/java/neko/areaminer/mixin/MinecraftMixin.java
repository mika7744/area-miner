package neko.areaminer.mixin;

import neko.areaminer.AreaMinerClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	/** Vanilla aborts block breaking every tick the attack key is up; keep our breaking progress. */
	@Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
	private void areaMiner$keepBreaking(boolean attackHeld, CallbackInfo ci) {
		if (AreaMinerClient.MINER.isBreaking()) {
			ci.cancel();
		}
	}
}
