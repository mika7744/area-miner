package neko.areaminer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Leaves the world or server in an emergency: own totem used up, or health too low. */
public final class AutoLeave {
	private AutoLeave() {
	}

	public static void onOwnTotemPop(ClientPacketListener connection) {
		if (Config.get().leaveOnTotemPop) {
			leave(connection, "Your Totem of Undying popped");
		}
	}

	/** Only a loss of health counts, so joining again with little health does not throw you out right away. */
	public static void onHealth(ClientPacketListener connection, float before, float now) {
		if (now > 0 && now < before && now <= Config.get().leaveAtHearts * 2) {
			leave(connection, String.format(Locale.ROOT, "Your health dropped to %.1f hearts", now / 2));
		}
	}

	private static void leave(ClientPacketListener connection, String reason) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || !connection.getConnection().isConnected()) {
			return;
		}
		BlockPos p = mc.player.blockPosition();
		String text = reason + " at " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
				+ ", at X " + p.getX() + ", Y " + p.getY() + ", Z " + p.getZ()
				+ " (" + mc.level.dimension().identifier().getPath() + "). Area Miner left the game to keep you alive.";
		AreaMinerClient.MINER.stop("Stopped: " + reason.toLowerCase(Locale.ROOT) + ".");
		// Closes the connection right away; vanilla then shows the reason on the disconnect screen.
		connection.getConnection().disconnect(Component.literal(text));
	}
}
