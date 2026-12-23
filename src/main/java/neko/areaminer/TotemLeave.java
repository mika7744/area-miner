package neko.areaminer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** Leaves the world or server the moment the player's own Totem of Undying is used up. */
public final class TotemLeave {
	private TotemLeave() {
	}

	public static void onOwnTotemPop(ClientPacketListener connection) {
		if (!Config.get().leaveOnTotemPop) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		BlockPos p = mc.player.blockPosition();
		String text = "Your Totem of Undying popped at " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
				+ ", at X " + p.getX() + ", Y " + p.getY() + ", Z " + p.getZ()
				+ " (" + mc.level.dimension().identifier().getPath() + "). Area Miner left the game to keep you alive.";
		AreaMinerClient.MINER.stop("Stopped: your totem popped.");
		// Closes the connection right away; vanilla then shows the reason on the disconnect screen.
		connection.getConnection().disconnect(Component.literal(text));
	}
}
