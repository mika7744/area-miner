package neko.areaminer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Asks what to do with blocks that look like a player build. Closing it decides nothing. */
public final class AskScreen extends Screen {
	private static final int WIDTH = 280;
	private static final int HEIGHT = 120;

	private final Consumer<Boolean> answer;
	private final Component text;

	AskScreen(Map<String, Integer> found, Consumer<Boolean> answer) {
		super(Component.literal("This looks like a player build"));
		this.answer = answer;
		String list = found.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(5)
				.map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
		text = Component.literal("Found in your area: " + list + (found.size() > 5 ? " and more" : "") + ". Should these blocks be mined too?");
	}

	@Override
	protected void init() {
		int left = (width - WIDTH) / 2 + 12;
		int y = (height + HEIGHT) / 2 - 32;
		int w = (WIDTH - 36) / 3;
		addRenderableWidget(new FlatButton(left, y, w, 20, "Mine Them", () -> choose(true), () -> true, () -> false));
		addRenderableWidget(new FlatButton(left + w + 6, y, w, 20, "Leave Them", () -> choose(false), () -> true, () -> false));
		addRenderableWidget(new FlatButton(left + 2 * (w + 6), y, w, 20, "Cancel", this::onClose, () -> true, () -> false));
	}

	private void choose(boolean mine) {
		onClose();
		answer.accept(mine);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		int left = (width - WIDTH) / 2;
		int top = (height - HEIGHT) / 2;
		g.fill(left, top, left + WIDTH, top + HEIGHT, 0xF010141C);
		g.renderOutline(left, top, WIDTH, HEIGHT, 0xFFFFC857);
		g.drawString(font, title, left + 12, top + 12, 0xFFFFC857, false);
		g.drawWordWrap(font, text, left + 12, top + 28, WIDTH - 24, 0xFFFFFFFF, false);
		super.render(g, mouseX, mouseY, delta);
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
