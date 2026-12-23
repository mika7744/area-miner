package neko.areaminer;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/**
 * Riptide without water, and with a stronger launch. In worlds this client hosts, the integrated server
 * runs this code too, so both sides agree. Other servers only see the movement and may reject it.
 */
public final class TridentTweaks {
	private TridentTweaks() {
	}

	static boolean isHosting() {
		return Minecraft.getInstance().hasSingleplayerServer();
	}

	private static boolean appliesTo(Player player) {
		// Guests on a LAN world do not run this code, so changing them would only make them rubber-band.
		return player == Minecraft.getInstance().player
				|| isHosting() && player.getUUID().equals(Minecraft.getInstance().getGameProfile().id());
	}

	public static boolean ignoresWater(Player player) {
		return Config.get().alwaysTrident && appliesTo(player);
	}

	public static float boost(Player player, float strength) {
		return appliesTo(player) ? strength * (float) Config.get().tridentBoost : strength;
	}
}
