package neko.areaminer;

import baritone.api.BaritoneAPI;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

public final class AreaMinerClient implements ClientModInitializer {
	public static final String ID = "area-miner";
	public static final Miner MINER = new Miner();

	private static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
	public static final KeyMapping MENU_KEY =
			new KeyMapping("key.area-miner.menu", InputConstants.KEY_RSHIFT, CATEGORY);
	public static final KeyMapping STOP_KEY =
			new KeyMapping("key.area-miner.stop", InputConstants.KEY_END, CATEGORY);

	public static final KeyMapping PROTECT_KEY =
			new KeyMapping("key.area-miner.protect", InputConstants.KEY_B, CATEGORY);
	public static final KeyMapping FREECAM_KEY =
			new KeyMapping("key.area-miner.freecam", InputConstants.KEY_V, CATEGORY);
	private static final int MAX_HIGHLIGHTS = 200;

	@Override
	public void onInitializeClient() {
		KeyBindingHelper.registerKeyBinding(PROTECT_KEY);
		KeyBindingHelper.registerKeyBinding(FREECAM_KEY);
		KeyBindingHelper.registerKeyBinding(MENU_KEY);
		KeyBindingHelper.registerKeyBinding(STOP_KEY);
		// Without this, bundled Baritone treats plain chat messages such as "stop" as commands.
		ClientTickEvents.START_CLIENT_TICK.register(new ClientTickEvents.StartTick() {
			private boolean done;

			@Override
			public void onStartTick(Minecraft mc) {
				if (!done && mc.player != null) {
					BaritoneAPI.getSettings().chatControl.value = false;
					done = true;
				}
				tick(mc);
			}
		});
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "status"), AreaMinerClient::renderHud);
	}

	private static void tick(Minecraft mc) {
		while (MENU_KEY.consumeClick()) {
			if (mc.screen == null && mc.player != null) {
				mc.setScreen(new MenuScreen());
			}
		}
		while (STOP_KEY.consumeClick()) {
			MINER.stop("Stopped.");
		}
		while (PROTECT_KEY.consumeClick()) {
			protectTarget(mc);
		}
		while (FREECAM_KEY.consumeClick()) {
			Config config = Config.get();
			config.freeCamera = !config.freeCamera;
			config.save();
			if (mc.player != null) {
				mc.player.displayClientMessage(Component.literal("Free camera while mining: " + (config.freeCamera ? "ON" : "OFF")), true);
			}
		}
		Freecam.tick(mc);
		MINER.tick(mc);
		if (mc.level != null) {
			drawSelection(MINER.selection);
			drawSkipped(mc);
		}
	}

	private static void protectTarget(Minecraft mc) {
		if (mc.player == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
			return;
		}
		Block block = mc.level.getBlockState(hit.getBlockPos()).getBlock();
		boolean isProtected = Config.get().toggleProtected(block);
		mc.player.displayClientMessage(Component.literal(block.getName().getString()
				+ (isProtected ? " is now protected" : " is no longer protected")), true);
	}

	/** Red outlines on skipped blocks, with the reason written over the ones close by. */
	private static void drawSkipped(Minecraft mc) {
		if (mc.player == null) {
			return;
		}
		Vec3 eye = mc.player.getEyePosition();
		MINER.skipped().entrySet().stream()
				.filter(e -> e.getKey().distToCenterSqr(eye) < 48 * 48 && !mc.level.getBlockState(e.getKey()).isAir())
				.sorted(Comparator.comparingDouble(e -> e.getKey().distToCenterSqr(eye)))
				.limit(MAX_HIGHLIGHTS)
				.forEach(e -> {
					Gizmos.cuboid(new AABB(e.getKey()).inflate(0.015), GizmoStyle.strokeAndFill(0xFFFF5566, 2, 0x20FF5566)).setAlwaysOnTop();
					if (e.getKey().distToCenterSqr(eye) < 10 * 10) {
						Gizmos.billboardTextOverBlock(e.getValue(), e.getKey(), 0, 0xFFFF9AA5, 0.32F);
					}
				});
	}

	private static void drawSelection(Selection s) {
		if (s.isComplete()) {
			// Slightly larger than the blocks, so the faces do not flicker against them.
			Gizmos.cuboid(s.box().inflate(0.01), GizmoStyle.strokeAndFill(0xFF35E0FF, 3, 0x2635E0FF)).setAlwaysOnTop();
		}
		if (s.corner1 != null) {
			Gizmos.cuboid(new AABB(s.corner1).inflate(0.02), GizmoStyle.stroke(0xFF5CFF9D, 3)).setAlwaysOnTop();
		}
		if (s.corner2 != null) {
			Gizmos.cuboid(new AABB(s.corner2).inflate(0.02), GizmoStyle.stroke(0xFFFF7AD9, 3)).setAlwaysOnTop();
		}
	}

	private static void renderHud(GuiGraphics g, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		if (MINER.state() == Miner.State.IDLE || mc.screen instanceof MenuScreen) {
			return;
		}
		String text = "Area Miner  " + MenuScreen.percent(MINER.progress()) + "  " + MINER.action();
		int width = mc.font.width(text) + 12;
		g.fill(6, 6, 6 + width, 24, 0xB010141C);
		g.fill(6, 23, 6 + (int) (width * MINER.progress()), 24, MenuScreen.ACCENT);
		g.drawString(mc.font, text, 12, 11, 0xFFFFFFFF, false);
	}
}
