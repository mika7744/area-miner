package neko.areaminer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

import java.util.function.BooleanSupplier;

/** Vanilla button behaviour (keyboard, narration, sound) with a flat, animated look. */
final class FlatButton extends Button {
	static final int ACCENT = 0xFF35E0FF;

	private final BooleanSupplier enabled;
	private final BooleanSupplier highlighted;
	private float glow;

	FlatButton(int x, int y, int width, int height, String label, Runnable onPress, BooleanSupplier enabled, BooleanSupplier highlighted) {
		super(x, y, width, height, Component.literal(label), b -> onPress.run(), DEFAULT_NARRATION);
		this.enabled = enabled;
		this.highlighted = highlighted;
		active = enabled.getAsBoolean();
	}

	@Override
	protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float delta) {
		active = enabled.getAsBoolean();
		boolean lit = highlighted.getAsBoolean();
		glow = Mth.lerp(Math.min(1, delta * 0.4F), glow, active && isHoveredOrFocused() || lit ? 1 : 0);
		g.fill(getX(), getY(), getRight(), getBottom(), ARGB.srgbLerp(glow, active ? 0xFF1D2432 : 0xFF161B25, 0xFF27405A));
		int edge = ARGB.srgbLerp(glow, active ? 0xFF33405A : 0xFF1F2634, ACCENT);
		g.renderOutline(getX(), getY(), getWidth(), getHeight(), edge);
		g.drawCenteredString(Minecraft.getInstance().font, getMessage(), getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2,
				active || lit ? 0xFFFFFFFF : 0xFF5A6377);
	}
}
