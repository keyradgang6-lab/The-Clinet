package dev.nexus.render;

import dev.nexus.util.Draw;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Toast notifications in the top-right corner of the screen (scanner finds, agent status, warnings). */
public final class Notifications {
	public static final int INFO = 0xFF5B8CFF;
	public static final int FOUND = 0xFFFF3030;
	public static final int OK = 0xFF3DDC84;
	public static final int WARN = 0xFFFFB020;

	private static final long LIFETIME_MS = 9000;
	private static final long SLIDE_MS = 260;
	private static final int WIDTH = 210;
	private static final List<Toast> TOASTS = new ArrayList<>();

	private static final class Toast {
		String title;
		String body;
		int color;
		long created = System.currentTimeMillis();
		BlockPos pos;
	}

	private Notifications() {
	}

	public static void push(String title, String body, int color) {
		push(title, body, color, null, false);
	}

	public static void push(String title, String body, int color, BlockPos pos, boolean sound) {
		Toast t = new Toast();
		t.title = title;
		t.body = body;
		t.color = color;
		t.pos = pos;
		synchronized (TOASTS) {
			TOASTS.add(t);
			while (TOASTS.size() > 6) TOASTS.remove(0);
		}
		if (sound) {
			try {
				MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_PLING.value(), 1.6f, 0.6f));
			} catch (Throwable ignored) {
			}
		}
	}

	public static void render(DrawContext ctx) {
		long now = System.currentTimeMillis();
		int sw = ctx.getScaledWindowWidth();
		int y = 6;
		synchronized (TOASTS) {
			Iterator<Toast> it = TOASTS.iterator();
			while (it.hasNext()) {
				Toast t = it.next();
				long age = now - t.created;
				if (age > LIFETIME_MS) {
					it.remove();
					continue;
				}
				List<String> lines = Draw.wrap(t.body, WIDTH - 18);
				if (lines.size() > 4) lines = lines.subList(0, 4);
				int h = 15 + lines.size() * 10 + 4;
				float slide = Math.min(1f, age / (float) SLIDE_MS);
				slide = 1f - (1f - slide) * (1f - slide);
				float fade = age > LIFETIME_MS - 500 ? (LIFETIME_MS - age) / 500f : 1f;
				int x = sw - 6 - (int) (WIDTH * slide);
				int a = (int) (235 * fade);
				if (a < 8) continue;
				Draw.round(ctx, x, y, WIDTH, h, Draw.alpha(0x0E1016, a));
				Draw.rect(ctx, x, y + 1, 3, h - 2, Draw.alpha(t.color, (int) (255 * fade)));
				Draw.outline(ctx, x, y, WIDTH, h, Draw.alpha(t.color, (int) (70 * fade)));
				Draw.text(ctx, t.title, x + 9, y + 4, Draw.alpha(t.color | 0x00404040, (int) (255 * fade)));
				int ly = y + 15;
				for (String l : lines) {
					Draw.text(ctx, l, x + 9, ly, Draw.alpha(0xFFE6E8EF, (int) (255 * fade)));
					ly += 10;
				}
				y += h + 4;
			}
		}
	}
}
