package dev.nexus.gui;

import dev.nexus.config.NexusConfig;
import dev.nexus.render.Notifications;
import dev.nexus.util.Draw;
import dev.nexus.util.Lang;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

/** Common base: dark dim background, language switch button and notification overlay. */
public abstract class NexusScreen extends Screen {
	public static final int ACCENT = 0xFF6C8CFF;
	public static final int TEXT = 0xFFE6E8EF;
	public static final int DIM = 0xFF8A90A2;
	public static final int PANEL = 0xF2101218;
	public static final int PANEL_HEAD = 0xFF171A23;
	public static final int ROW = 0xD014161D;
	public static final int ROW_HOVER = 0xFF1F2332;

	protected NexusScreen(String title) {
		super(Text.literal(title));
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	@Override
	public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
		ctx.fillGradient(0, 0, width, height, 0xA0080A10, 0xC0080A10);
	}

	@Override
	public void render(DrawContext ctx, int mx, int my, float delta) {
		renderBackground(ctx, mx, my, delta);
		draw(ctx, mx, my, delta);
		Notifications.render(ctx);
	}

	protected abstract void draw(DrawContext ctx, int mx, int my, float delta);

	/** EN | FA switch drawn in the top-right corner. Returns its width. */
	protected void drawLangSwitch(DrawContext ctx, int mx, int my) {
		int w = 56, h = 15;
		int x = width - w - 8, y = 6;
		Draw.round(ctx, x, y, w, h, 0xFF14161D);
		boolean fa = Lang.persian;
		Draw.round(ctx, fa ? x + w / 2 : x + 1, y + 1, w / 2 - 1, h - 2, ACCENT);
		Draw.center(ctx, "EN", x + w / 4, y + 4, fa ? DIM : 0xFFFFFFFF);
		Draw.center(ctx, "فا", x + 3 * w / 4, y + 4, fa ? 0xFFFFFFFF : DIM);
		Draw.outline(ctx, x, y, w, h, 0xFF2A2F40);
	}

	protected boolean clickLangSwitch(double mx, double my) {
		int w = 56, h = 15;
		int x = width - w - 8, y = 6;
		if (!Draw.inside(mx, my, x, y, w, h)) return false;
		Lang.setPersian(mx >= x + w / 2.0);
		click();
		NexusConfig.markDirty();
		return true;
	}

	protected void click() {
		if (client != null) client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1.2f));
	}

	@Override
	public void close() {
		NexusConfig.save();
		super.close();
	}
}
