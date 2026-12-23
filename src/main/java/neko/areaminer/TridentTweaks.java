package neko.areaminer;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/**
 * Riptide without water, and with a stronger launch. Only in worlds this client hosts: there both the
 * client and the integrated server run this code, so they always agree on the movement.
 */
public final class TridentTweaks {
	private TridentTweaks() {
	}

	public static boolean isAvailable() {
		return Minecraft.getInstance().hasSingleplayerServer();
	}

	private static boolean appliesTo(Player player) {
		// Guests on a LAN world do not run this code, so changing them would only make them rubber-band.
		return isAvailable() && player.getUUID().equals(Minecraft.getInstance().getGameProfile().id());
	}

	public static boolean ignoresWater(Player player) {
		return Config.get().alwaysTrident && appliesTo(player);
	}

	public static float boost(Player player, float strength) {
		return appliesTo(player) ? strength * (float) Config.get().tridentBoost : strength;
	}
}
