package neko.areaminer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * A camera of its own while the miner works. It starts above the player and follows it, and the movement
 * keys and the mouse fly it around. Only the view changes; the server never hears about it.
 */
public final class Freecam {
	private static final double HEIGHT = 6;
	private static final double SPEED = 0.6;
	private static final double SPRINT = 2.5;
	private static final double MAX_DISTANCE = 64;
	/** Share of the way to the player that the camera catches up per tick. Hides the small steps of mining. */
	private static final double FOLLOW = 0.15;

	private static boolean active;
	/** Keys still held when the camera ends must not walk the player off an edge. */
	private static boolean waitForRelease;
	private static Vec3 anchor = Vec3.ZERO;
	private static Vec3 offset = Vec3.ZERO;
	private static Vec3 previous = Vec3.ZERO;
	private static float yaw;
	private static float pitch;

	private Freecam() {
	}

	public static boolean isActive() {
		return active;
	}

	/** True while the movement keys do not belong to the player. */
	public static boolean ownsKeys() {
		return active || waitForRelease;
	}

	static void tick(Minecraft mc) {
		Miner.State state = AreaMinerClient.MINER.state();
		boolean wanted = Config.get().freeCamera && mc.player != null && mc.player.isAlive()
				&& (state == Miner.State.RUNNING || state == Miner.State.STOPPING);
		if (wanted && !active) {
			anchor = mc.player.position();
			offset = new Vec3(0, HEIGHT, 0);
			previous = anchor.add(offset);
			yaw = mc.player.getYRot();
			pitch = 70;
		} else if (!wanted && active) {
			waitForRelease = true;
		}
		active = wanted;
		if (!active) {
			waitForRelease = waitForRelease && isMoveKeyDown(mc.options);
			return;
		}
		previous = anchor.add(offset);
		anchor = anchor.lerp(mc.player.position(), FOLLOW);
		if (mc.screen == null) {
			offset = offset.add(movement(mc.options));
			if (offset.length() > MAX_DISTANCE) { // further out, the world may not be loaded
				offset = offset.normalize().scale(MAX_DISTANCE);
			}
		}
	}

	private static Vec3 movement(Options o) {
		double forward = (o.keyUp.isDown() ? 1 : 0) - (o.keyDown.isDown() ? 1 : 0);
		double left = (o.keyLeft.isDown() ? 1 : 0) - (o.keyRight.isDown() ? 1 : 0);
		double up = (o.keyJump.isDown() ? 1 : 0) - (o.keyShift.isDown() ? 1 : 0);
		double sin = Mth.sin(yaw * Mth.DEG_TO_RAD);
		double cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
		return new Vec3(left * cos - forward * sin, up, forward * cos + left * sin).normalize()
				.scale(o.keySprint.isDown() ? SPEED * SPRINT : SPEED);
	}

	static boolean isMoveKeyDown(Options o) {
		return o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown()
				|| o.keyJump.isDown() || o.keyShift.isDown();
	}

	/** Same factor as Entity.turn, so the mouse feels the same. */
	public static void turn(double x, double y) {
		yaw += (float) x * 0.15F;
		pitch = Mth.clamp(pitch + (float) y * 0.15F, -90, 90);
	}

	public static Vec3 position(float partialTick) {
		return previous.lerp(anchor.add(offset), partialTick);
	}

	public static float yaw() {
		return yaw;
	}

	public static float pitch() {
		return pitch;
	}
}
