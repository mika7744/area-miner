package neko.areaminer.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import neko.areaminer.Freecam;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
	@ModifyExpressionValue(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z"))
	private boolean areaMiner$noHand(boolean firstPerson) {
		return firstPerson && !Freecam.isActive();
	}

	@Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
	private void areaMiner$steadyView(PoseStack pose, float partialTick, CallbackInfo ci) {
		if (Freecam.isActive()) {
			ci.cancel();
		}
	}
}
