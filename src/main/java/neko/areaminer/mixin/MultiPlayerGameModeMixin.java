package neko.areaminer.mixin;

import neko.areaminer.AreaMinerClient;
import neko.areaminer.Inv;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
	@Inject(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At("HEAD"), cancellable = true)
	private void areaMiner$spareTool(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (Inv.mustSpareTool(player, player.level().getBlockState(pos))) {
			((MultiPlayerGameMode) (Object) this).stopDestroyBlock();
			player.displayClientMessage(Component.literal(player.getMainHandItem().getHoverName().getString()
					+ " is about to break. Switch tools or turn off Tool Break Protection.").withStyle(ChatFormatting.RED), true);
			cir.setReturnValue(false);
		}
	}

	/** Vanilla stops eating every tick the use key is up; let the miner finish its meal. */
	@Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
	private void areaMiner$keepEating(Player player, CallbackInfo ci) {
		if (AreaMinerClient.MINER.isEating()) {
			ci.cancel();
		}
	}
}
