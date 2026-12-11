package dev.nexus.util;

import com.ibm.icu.text.ArabicShaping;
import com.ibm.icu.text.Bidi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 2D drawing helpers. Persian / Arabic text is shaped (letter joining) and bidi-reordered with ICU4J
 * (shipped with Minecraft) so it renders correctly in the vanilla left-to-right font renderer.
 */
public final class Draw {
	private static final ArabicShaping SHAPER = new ArabicShaping(ArabicShaping.LETTERS_SHAPE);
	private static final Map<String, String> CACHE = new HashMap<>();

	private Draw() {
	}

	public static boolean hasRtl(String s) {
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if ((c >= 0x0590 && c <= 0x08FF) || (c >= 0xFB1D && c <= 0xFEFF)) return true;
		}
		return false;
	}

	/** Converts logical text to the visual string that the renderer should draw. */
	public static String vis(String s) {
		if (s == null || s.isEmpty() || !hasRtl(s)) return s == null ? "" : s;
		String cached = CACHE.get(s);
		if (cached != null) return cached;
		String out;
		try {
			String shaped = SHAPER.shape(s);
			Bidi bidi = new Bidi(shaped, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
			bidi.setReorderingMode(Bidi.REORDER_DEFAULT);
			out = bidi.writeReordered(Bidi.DO_MIRRORING);
		} catch (Exception e) {
			out = s;
		}
		if (CACHE.size() > 3000) CACHE.clear();
		CACHE.put(s, out);
		return out;
	}

	private static MinecraftClient mc() {
		return MinecraftClient.getInstance();
	}

	public static int width(String s) {
		return mc().textRenderer.getWidth(vis(s));
	}

	public static int lineHeight() {
		return mc().textRenderer.fontHeight;
	}

	public static void text(DrawContext c, String s, int x, int y, int color) {
		c.drawText(mc().textRenderer, vis(s), x, y, color, false);
	}

	public static void shadow(DrawContext c, String s, int x, int y, int color) {
		c.drawText(mc().textRenderer, vis(s), x, y, color, true);
	}

	public static void right(DrawContext c, String s, int xRight, int y, int color) {
		c.drawText(mc().textRenderer, vis(s), xRight - width(s), y, color, false);
	}

	public static void center(DrawContext c, String s, int cx, int y, int color) {
		c.drawText(mc().textRenderer, vis(s), cx - width(s) / 2, y, color, false);
	}

	/** Truncates logical text so that its visual width fits, adding an ellipsis. */
	public static String fit(String s, int maxW) {
		if (width(s) <= maxW) return s;
		String t = s;
		while (t.length() > 1 && width(t + "..") > maxW) t = t.substring(0, t.length() - 1);
		return t + "..";
	}

	/** Greedy word wrapping on logical text. */
	public static List<String> wrap(String text, int maxW) {
		List<String> lines = new ArrayList<>();
		for (String para : text.split("\n", -1)) {
			String[] words = para.split(" ");
			StringBuilder cur = new StringBuilder();
			for (String w : words) {
				String cand = cur.length() == 0 ? w : cur + " " + w;
				if (width(cand) <= maxW || cur.length() == 0) {
					cur = new StringBuilder(cand);
				} else {
					lines.add(cur.toString());
					cur = new StringBuilder(w);
				}
			}
			lines.add(cur.toString());
		}
		return lines;
	}

	// ------------------------------------------------------------- primitives
	public static void rect(DrawContext c, int x, int y, int w, int h, int color) {
		c.fill(x, y, x + w, y + h, color);
	}

	public static void outline(DrawContext c, int x, int y, int w, int h, int color) {
		c.fill(x, y, x + w, y + 1, color);
		c.fill(x, y + h - 1, x + w, y + h, color);
		c.fill(x, y, x + 1, y + h, color);
		c.fill(x + w - 1, y, x + w, y + h, color);
	}

	/** Panel with 1px cut corners (cheap "rounded" look). */
	public static void round(DrawContext c, int x, int y, int w, int h, int color) {
		c.fill(x + 1, y, x + w - 1, y + h, color);
		c.fill(x, y + 1, x + w, y + h - 1, color);
	}

	public static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	public static int alpha(int color, int a) {
		return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
	}

	public static int lerp(int a, int b, float t) {
		t = Math.max(0f, Math.min(1f, t));
		int aa = (int) ((a >>> 24) + ((b >>> 24) - (a >>> 24)) * t);
		int ar = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
		int ag = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
		int ab = (int) ((a & 255) + ((b & 255) - (a & 255)) * t);
		return (aa << 24) | (ar << 16) | (ag << 8) | ab;
	}
}
