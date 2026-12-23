package neko.areaminer.mixin;

import neko.areaminer.Freecam;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class CameraMixin {
	@Shadow
	private boolean detached;

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Inject(method = "setup", at = @At("TAIL"))
	private void areaMiner$fly(Level level, Entity entity, boolean thirdPerson, boolean mirrored, float partialTick, CallbackInfo ci) {
		if (Freecam.isActive()) {
			detached = true; // also makes the player's own body visible
			setRotation(Freecam.yaw(), Freecam.pitch());
			setPosition(Freecam.position(partialTick));
		}
	}
}
