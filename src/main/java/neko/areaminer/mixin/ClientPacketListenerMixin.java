package neko.areaminer.mixin;

import neko.areaminer.AutoLeave;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.world.entity.EntityEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	/** Health before the latest update. Lives as long as the connection. */
	@Unique
	private float areaMiner$health = -1;

	@Inject(method = "handleSetHealth", at = @At("TAIL"))
	private void areaMiner$lowHealth(ClientboundSetHealthPacket packet, CallbackInfo ci) {
		float before = areaMiner$health;
		areaMiner$health = packet.getHealth();
		AutoLeave.onHealth((ClientPacketListener) (Object) this, before, packet.getHealth());
	}

	@Inject(method = "handleEntityEvent", at = @At("TAIL"))
	private void areaMiner$ownTotem(ClientboundEntityEventPacket packet, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (packet.getEventId() == EntityEvent.PROTECTED_FROM_DEATH && mc.player != null
				&& packet.getEntity(mc.level) == mc.player) {
			AutoLeave.onOwnTotemPop((ClientPacketListener) (Object) this);
		}
	}
}
