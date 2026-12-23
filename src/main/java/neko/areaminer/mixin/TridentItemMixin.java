package neko.areaminer.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import neko.areaminer.TridentTweaks;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.TridentItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(TridentItem.class)
abstract class TridentItemMixin {
	@ModifyExpressionValue(method = "use", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/player/Player;isInWaterOrRain()Z"))
	private boolean areaMiner$useAnywhere(boolean wet, @Local(argsOnly = true) Player player) {
		return wet || TridentTweaks.ignoresWater(player);
	}

	@ModifyExpressionValue(method = "releaseUsing", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/player/Player;isInWaterOrRain()Z"))
	private boolean areaMiner$launchAnywhere(boolean wet, @Local(argsOnly = true) LivingEntity entity) {
		return wet || entity instanceof Player player && TridentTweaks.ignoresWater(player);
	}

	/** Stays 0 without Riptide, so thrown tridents are not affected. */
	@ModifyExpressionValue(method = "releaseUsing", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getTridentSpinAttackStrength(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;)F"))
	private float areaMiner$boost(float strength, @Local(argsOnly = true) LivingEntity entity) {
		return entity instanceof Player player ? TridentTweaks.boost(player, strength) : strength;
	}
}
