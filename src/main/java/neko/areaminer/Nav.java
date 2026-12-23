package neko.areaminer;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import baritone.api.utils.input.Input;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Thin wrapper around Baritone: walking, bridging, pillaring and raw movement keys. */
final class Nav {
	private static final int STUCK_TICKS = 200;

	private final List<Runnable> restore = new ArrayList<>();
	private IBaritone baritone;
	private Goal goal;
	private Vec3 lastPos = Vec3.ZERO;
	private int still;
	private boolean keysForced;

	/** Applies the safe settings this mod needs; {@link #end()} puts the previous values back. */
	void begin() {
		baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
		end();
		Settings s = BaritoneAPI.getSettings();
		set(s.allowBreak, false);
		set(s.allowPlace, true);
		set(s.allowInventory, true);
		set(s.allowSprint, false);
		set(s.allowParkour, false);
		set(s.allowParkourAscend, false);
		set(s.allowParkourPlace, false);
		set(s.allowWaterBucketFall, false);
		set(s.maxFallHeightNoWater, Safety.maxFall);
		set(s.strictLiquidCheck, true);
		set(s.avoidance, true);
		set(s.itemSaver, true);
		set(s.itemSaverThreshold, Inv.MIN_DURABILITY);
		set(s.acceptableThrowawayItems, Config.get().scaffoldItems());
		set(s.blocksToDisallowBreaking, Protection.neverDigThrough());
		set(s.renderGoal, false);
		set(s.chatDebug, false);
		set(s.logger, message -> { });
	}

	void end() {
		cancel();
		restore.forEach(Runnable::run);
		restore.clear();
	}

	private <T> void set(Settings.Setting<T> setting, T value) {
		T before = setting.value;
		restore.add(() -> setting.value = before);
		setting.value = value;
	}

	void goTo(Goal newGoal, boolean allowBreak, boolean allowPlace) {
		Settings s = BaritoneAPI.getSettings();
		s.allowBreak.value = allowBreak;
		s.allowPlace.value = allowPlace;
		// Sprinting overshoots ledges, so only sprint on long walks.
		s.allowSprint.value = newGoal.heuristic(feet()) > 100;
		goal = newGoal;
		still = 0;
		baritone.getCustomGoalProcess().setGoalAndPath(newGoal);
	}

	/** True while Baritone works on the goal. Gives up when the player has not moved for a while. */
	boolean isMoving(Vec3 playerPos) {
		if (goal == null || !baritone.getCustomGoalProcess().isActive()) {
			return false;
		}
		still = playerPos.distanceToSqr(lastPos) < 0.01 ? still + 1 : 0;
		lastPos = playerPos;
		if (still > STUCK_TICKS) {
			cancel();
			return false;
		}
		return true;
	}

	boolean arrived() {
		return goal != null && goal.isInGoal(feet());
	}

	BlockPos feet() {
		return baritone.getPlayerContext().playerFeet();
	}

	void cancel() {
		goal = null;
		if (baritone != null) {
			baritone.getPathingBehavior().cancelEverything();
			releaseKeys();
		}
	}

	void hold(Input... inputs) {
		for (Input input : inputs) {
			baritone.getInputOverrideHandler().setInputForceState(input, true);
		}
		keysForced = true;
	}

	void releaseKeys() {
		if (keysForced) {
			baritone.getInputOverrideHandler().clearAllKeys();
			keysForced = false;
		}
	}
}
