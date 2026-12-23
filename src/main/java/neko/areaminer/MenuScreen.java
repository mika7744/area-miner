package neko.areaminer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

public final class MenuScreen extends Screen {
	static final int ACCENT = FlatButton.ACCENT;
	private static final int ACCENT_2 = 0xFF8A6BFF;
	private static final int GRAY = 0xFF8B94A7;
	private static final int WIDTH = 280;
	private static final int HEIGHT = 226;
	private static final int INNER = WIDTH - 24;
	private static final int ROWS = 5;

	private enum Tab {
		MINER("Miner", 46), PROTECTED("Protected Blocks", 100), TRIDENT("Trident", 50), SAFETY("Safety", 48),
		/** Opened from the Miner tab. */
		SCAFFOLD("Scaffold Blocks", 0);

		final String label;
		final int width;

		Tab(String label, int width) {
			this.label = label;
			this.width = width;
		}
	}

	private static Tab tab = Tab.MINER;

	private final Miner miner = AreaMinerClient.MINER;
	private final Config config = Config.get();
	private final long openedAt = Util.getMillis();
	private int left;
	private int top;
	private int page;
	private EditBox input;
	private String hint = "";
	private String blockCount = "-";

	public MenuScreen() {
		super(Component.literal("Area Miner"));
	}

	@Override
	protected void init() {
		left = (width - WIDTH) / 2;
		top = Math.max(2, (height - HEIGHT) / 2);
		input = null;
		int x = 0;
		for (Tab t : Tab.values()) {
			if (t.width > 0) {
				addRenderableWidget(new FlatButton(left + 12 + x, top + 24, t.width, 16, t.label, () -> open(t),
						() -> true, () -> tab == t || t == Tab.MINER && tab == Tab.SCAFFOLD));
				x += t.width + 4;
			}
		}
		switch (tab) {
			case MINER -> initMiner();
			case PROTECTED -> {
				toggle(0, 46, INNER, "Ask Before Mining Builds", () -> config.askBeforeBuilds, v -> config.askBeforeBuilds = v, () -> true);
				initList(config.protectedBlocks, false);
			}
			case SCAFFOLD -> {
				add(0, 46, INNER, "Back", () -> open(Tab.MINER), () -> true);
				initList(config.scaffoldBlocks, true);
			}
			case TRIDENT -> initTrident();
			case SAFETY -> initSafety();
		}
	}

	private void open(Tab next) {
		tab = next;
		page = 0;
		hint = "";
		rebuildWidgets();
	}

	private void initMiner() {
		int third = (INNER - 12) / 3;
		add(0, 46, 78, "Set Corner 1", () -> setCorner(true), () -> !isWorking());
		add(82, 46, 78, "Set Corner 2", () -> setCorner(false), () -> !isWorking());
		add(164, 46, INNER - 164, "Clear Selection", this::clear, () -> miner.selection.corner1 != null || miner.selection.corner2 != null);
		add(0, 70, third, "Start", () -> miner.start(minecraft), () -> miner.selection.isComplete() && !isWorking());
		add(third + 6, 70, third, "Pause", () -> miner.pause("Paused. Press Start to resume."), this::isWorking);
		add(2 * (third + 6), 70, third, "Stop", () -> miner.stop("Stopped."), () -> miner.state() != Miner.State.IDLE);
		toggle(0, 94, 102, "Collect Blocks", () -> config.collectBlocks, v -> config.collectBlocks = v, () -> true);
		toggle(105, 94, 98, "Free Camera", () -> config.freeCamera, v -> config.freeCamera = v, () -> true);
		add(206, 94, INNER - 206, "Scaffold", () -> open(Tab.SCAFFOLD), () -> true);
		countBlocks();
	}

	private void initTrident() {
		toggle(0, 46, INNER, "Always Trident", () -> config.alwaysTrident, v -> config.alwaysTrident = v, () -> true);
		slider(70, (config.tridentBoost - 1) / (Config.MAX_BOOST - 1),
				v -> config.tridentBoost = Math.round((1 + v * (Config.MAX_BOOST - 1)) * 10) / 10.0,
				v -> String.format(Locale.ROOT, "Trident Boost: x%.1f", config.tridentBoost), true);
	}

	private void initSafety() {
		slider(46, (config.maxFallHeight - 1) / (Config.MAX_FALL_LIMIT - 1.0),
				v -> config.maxFallHeight = 1 + (int) Math.round(v * (Config.MAX_FALL_LIMIT - 1)),
				v -> "Max Safe Fall Height: " + config.maxFallHeight + (config.maxFallHeight == 1 ? " block" : " blocks"), true);
		toggle(0, 70, INNER, "Leave on Totem Pop", () -> config.leaveOnTotemPop, v -> config.leaveOnTotemPop = v, () -> true);
		toggle(0, 94, INNER, "No Fall Damage", () -> config.noFallDamage, v -> config.noFallDamage = v, () -> true);
		toggle(0, 118, INNER, "Tool Break Protection", () -> config.protectTools, v -> config.protectTools = v, () -> true);
		slider(142, config.leaveAtHearts / Config.MAX_LEAVE_HEARTS,
				v -> config.leaveAtHearts = Math.round(v * Config.MAX_LEAVE_HEARTS * 2) / 2.0,
				v -> "Leave at Low Health: " + (config.leaveAtHearts == 0 ? "OFF" : String.format(Locale.ROOT, "%.1f hearts", config.leaveAtHearts)), true);
	}

	/** An editable list of block ids: remove buttons, paging and an input field. */
	private void initList(List<String> entries, boolean scaffold) {
		int pages = Math.max(1, (entries.size() + ROWS - 1) / ROWS);
		page = Math.clamp(page, 0, pages - 1);
		for (int i = 0; i < ROWS && page * ROWS + i < entries.size(); i++) {
			String entry = entries.get(page * ROWS + i);
			add(INNER - 60, 72 + i * 20, 60, 18, "Remove", () -> {
				entries.remove(entry);
				config.save();
				rebuildWidgets();
			}, () -> true);
		}
		add(0, 174, 30, "<", () -> turnPage(-1), () -> page > 0);
		add(34, 174, 30, ">", () -> turnPage(1), () -> page < pages - 1);
		input = new EditBox(font, left + 12 + 70, top + 174, INNER - 70 - 56, 20, Component.literal("Block id"));
		input.setMaxLength(120);
		input.setHint(Component.literal(scaffold ? "stone" : "stone or #logs"));
		addRenderableWidget(input);
		add(INNER - 50, 174, 50, "Add", () -> {
			String entry = Config.normalize(input.getValue(), scaffold);
			if (entry == null) {
				hint = scaffold ? "Not a full block that stays in place." : "There is no such block.";
			} else {
				if (!entries.contains(entry)) {
					entries.add(entry);
					config.save();
				}
				page = Integer.MAX_VALUE / ROWS - 1;
				hint = "";
				rebuildWidgets();
			}
		}, () -> true);
	}

	private void turnPage(int by) {
		page += by;
		rebuildWidgets();
	}

	private void add(int x, int y, int w, String label, Runnable onPress, BooleanSupplier enabled) {
		add(x, y, w, 20, label, onPress, enabled);
	}

	private void add(int x, int y, int w, int h, String label, Runnable onPress, BooleanSupplier enabled) {
		addRenderableWidget(new FlatButton(left + 12 + x, top + y, w, h, label, onPress, enabled, () -> false));
	}

	private interface Setter {
		void set(boolean value);
	}

	private void toggle(int x, int y, int w, String label, BooleanSupplier value, Setter setter, BooleanSupplier enabled) {
		addRenderableWidget(new FlatButton(left + 12 + x, top + y, w, 20, label + ": " + (value.getAsBoolean() ? "ON" : "OFF"), () -> {
			setter.set(!value.getAsBoolean());
			config.save();
			rebuildWidgets();
		}, enabled, value));
	}

	/** Plain vanilla slider, the same widget the FOV option uses. */
	private void slider(int y, double value, DoubleConsumer apply, DoubleFunction<String> label, boolean enabled) {
		AbstractSliderButton slider = new AbstractSliderButton(left + 12, top + y, INNER, 20, Component.literal(label.apply(value)), value) {
			@Override
			protected void updateMessage() {
				setMessage(Component.literal(label.apply(this.value)));
			}

			@Override
			protected void applyValue() {
				apply.accept(this.value);
			}
		};
		slider.active = enabled;
		addRenderableWidget(slider);
	}

	@Override
	public void removed() {
		config.save();
	}

	private boolean isWorking() {
		return miner.state() == Miner.State.RUNNING || miner.state() == Miner.State.STOPPING;
	}

	private void setCorner(boolean first) {
		if (miner.state() == Miner.State.PAUSED) {
			miner.stop("Stopped: the selection was changed.");
		}
		HitResult hit = minecraft.player.pick(minecraft.player.blockInteractionRange(), 1, false);
		BlockPos pos = hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK
				? block.getBlockPos() : minecraft.player.blockPosition();
		if (first) {
			miner.selection.corner1 = pos.immutable();
		} else {
			miner.selection.corner2 = pos.immutable();
		}
		countBlocks();
	}

	private void clear() {
		miner.clearSelection();
		countBlocks();
	}

	private void countBlocks() {
		Selection s = miner.selection;
		if (!s.isComplete()) {
			blockCount = "-";
			return;
		}
		if (s.volume() > Miner.COUNT_LIMIT) {
			blockCount = String.format(Locale.ROOT, "up to %,d", s.volume());
			return;
		}
		int count = 0;
		for (BlockPos p : BlockPos.betweenClosed(s.min(), s.max())) {
			if (!minecraft.level.getBlockState(p).isAir()) {
				count++;
			}
		}
		blockCount = String.format(Locale.ROOT, "%,d of %,d", count, s.volume());
	}

	static String percent(double value) {
		return String.format(Locale.ROOT, "%.1f%%", value * 100);
	}

	private static String describe(BlockPos p) {
		return p == null ? "not set" : p.getX() + ", " + p.getY() + ", " + p.getZ();
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		float open = 1 - (float) Math.pow(1 - Mth.clamp((Util.getMillis() - openedAt) / 180F, 0, 1), 3);
		g.pose().pushMatrix();
		g.pose().translate(0, (1 - open) * 12);
		drawPanel(g, open);
		super.render(g, mouseX, mouseY, delta);
		switch (tab) {
			case MINER -> drawStatus(g);
			case PROTECTED -> drawList(g, config.protectedBlocks);
			case SCAFFOLD -> drawList(g, config.scaffoldBlocks);
			case TRIDENT -> note(g, 98, TridentTweaks.isHosting()
					? "Always Trident: a Riptide trident launches you anywhere, without water or rain. Boost: how strong every Riptide launch is. A strong launch can end in a deadly fall."
					: "This is not your own world. A server without anti-cheat accepts up to about x2.5 with Riptide III and pulls you back above that. Many servers ban for this, so check the rules first. A launch can end in a deadly fall.");
			case SAFETY -> note(g, 167, (TridentTweaks.isHosting() ? "No Fall Damage: falls do not hurt you in this world."
					: "No Fall Damage: on this server, a water bucket or a scaffold block is used to land. Carry a water bucket.")
					+ " Low health: leaves when a hit takes you to that many hearts. A fall height above 3 lets the miner take drops that hurt.");
		}
		g.pose().popMatrix();
	}

	private void drawPanel(GuiGraphics g, float open) {
		for (int i = 6; i > 0; i--) { // soft glow
			g.fill(left - i, top - i, left + WIDTH + i, top + HEIGHT + i, ARGB.color((int) (open * 9), ACCENT));
		}
		g.fill(left, top, left + WIDTH, top + HEIGHT, ARGB.color((int) (open * 235), 0x10141C));
		float phase = (Util.getMillis() % 6000) / 6000F;
		for (int x = 0; x < WIDTH; x += 2) { // moving accent line
			float mix = 0.5F + 0.5F * Mth.sin((x / (float) WIDTH + phase) * Mth.TWO_PI);
			g.fill(left + x, top, left + x + 2, top + 2, ARGB.srgbLerp(mix, ACCENT, ACCENT_2));
		}
		g.drawString(font, title, left + 12, top + 10, 0xFFFFFFFF, false);
		String state = switch (miner.state()) {
			case IDLE -> "Idle";
			case RUNNING -> "Running";
			case PAUSED -> "Paused";
			case STOPPING -> "Stopping";
		};
		int color = isWorking() ? 0xFF5CFF9D : miner.state() == Miner.State.PAUSED ? 0xFFFFC857 : GRAY;
		g.drawString(font, state, left + WIDTH - 12 - font.width(state), top + 10, color, false);
	}

	private void drawList(GuiGraphics g, List<String> entries) {
		for (int i = 0; i < ROWS && page * ROWS + i < entries.size(); i++) {
			String text = font.plainSubstrByWidth(entries.get(page * ROWS + i), INNER - 70);
			g.drawString(font, text, left + 14, top + 77 + i * 20, 0xFFFFFFFF, false);
		}
		String footer = hint.isEmpty() ? entries.size() + " entries. \"#\" adds a whole block tag." : hint;
		if (tab == Tab.SCAFFOLD && hint.isEmpty()) {
			footer = "Only these blocks are ever placed.";
		}
		g.drawString(font, footer, left + 12, top + 204, hint.isEmpty() ? GRAY : 0xFFFF9AA5, false);
	}

	private void note(GuiGraphics g, int y, String text) {
		g.drawWordWrap(font, Component.literal(text), left + 12, top + y, INNER, GRAY, false);
	}

	private void drawStatus(GuiGraphics g) {
		Selection s = miner.selection;
		int y = top + 121;
		row(g, y, "Corner 1", describe(s.corner1));
		row(g, y + 12, "Corner 2", describe(s.corner2));
		row(g, y + 24, "Size", s.isComplete() ? s.sizeX() + " x " + s.sizeY() + " x " + s.sizeZ() : "-");
		row(g, y + 36, "Blocks", blockCount);
		row(g, y + 48, "Mined", String.format(Locale.ROOT, "%,d", miner.mined())
				+ (miner.skippedCount() > 0 ? " (" + miner.skippedCount() + " skipped)" : ""));
		row(g, y + 60, "Action", miner.action());
		int barY = y + 75;
		g.fill(left + 12, barY, left + 12 + INNER, barY + 6, 0xFF232A38);
		g.fillGradient(left + 12, barY, left + 12 + (int) (INNER * miner.progress()), barY + 6, ACCENT, ACCENT_2);
		String footer = miner.lastMessage().isEmpty() ? config.freeCamera ? "Movement keys fly the camera. End stops the miner." : "Moving yourself always takes back control." : miner.lastMessage();
		g.drawString(font, font.plainSubstrByWidth(percent(miner.progress()) + "  " + footer, INNER), left + 12, barY + 12, GRAY, false);
	}

	private void row(GuiGraphics g, int y, String label, String value) {
		g.drawString(font, label, left + 12, y, GRAY, false);
		String text = font.plainSubstrByWidth(value, WIDTH - 90);
		g.drawString(font, text, left + WIDTH - 12 - font.width(text), y, 0xFFFFFFFF, false);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (input == null || !input.isFocused()) { // while typing, Shift and friends belong to the text field
			if (AreaMinerClient.MENU_KEY.matches(event)) {
				onClose();
				return true;
			}
			if (AreaMinerClient.STOP_KEY.matches(event)) {
				miner.stop("Stopped.");
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}
}
