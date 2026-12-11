package dev.nexus.gui;

import dev.nexus.NexusClient;
import dev.nexus.agent.AgentEngine;
import dev.nexus.ai.Brain;
import dev.nexus.ai.Scanner;
import dev.nexus.config.ScanLimits;
import dev.nexus.util.Draw;
import dev.nexus.util.Lang;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI &amp; Smart Scanner screen (Minus key). Top switcher with three modes:
 * Chat AI, World / Base / Block Finder AI, and the Autonomous in-game Agent.
 */
public class AiScreen extends NexusScreen {
	private static Brain.Mode mode = Brain.Mode.CHAT;
	private static final StringBuilder INPUT = new StringBuilder();

	private record Btn(int x, int y, int w, int h, Runnable action) {
	}

	private final List<Btn> buttons = new ArrayList<>();
	private final Map<Brain.Msg, List<String>> wrapCache = new IdentityHashMap<>();
	private int cacheWidth = -1;
	private boolean cachePersian;
	private int scroll;
	private int maxScroll;

	public AiScreen() {
		super("Nexus AI");
	}

	private int winW() {
		return Math.min(620, width - 24);
	}

	private int winH() {
		return Math.min(370, height - 24);
	}

	@Override
	protected void init() {
		Brain.greet();
	}

	// ------------------------------------------------------------------ render
	@Override
	protected void draw(DrawContext ctx, int mx, int my, float delta) {
		buttons.clear();
		int W = winW(), H = winH();
		int x0 = (width - W) / 2, y0 = (height - H) / 2;
		drawLangSwitch(ctx, mx, my);

		Draw.round(ctx, x0, y0, W, H, 0xF50D0F15);
		Draw.outline(ctx, x0, y0, W, H, 0xFF22273A);
		ctx.fillGradient(x0 + 1, y0, x0 + W - 1, y0 + 22, 0xFF1B1F2C, 0xFF12151D);
		Draw.text(ctx, "NEXUS AI", x0 + 10, y0 + 7, ACCENT);
		Draw.text(ctx, Lang.pick("Smart assistant - scanner - autonomous agent", "دستیار هوشمند - اسکنر - ایجنت خودکار"), x0 + 10 + Draw.width("NEXUS AI") + 8, y0 + 7, DIM);
		Draw.right(ctx, Lang.pick("[-] / Esc: close", "[-] / Esc: بستن"), x0 + W - 8, y0 + 7, 0xFF4F566C);

		// ---- mode switcher
		String[] labels = {Lang.pick("Chat AI", "چت هوشمند"), Lang.pick("World / Base Finder", "یابنده دنیا و بیس"), Lang.pick("Autonomous Agent", "ایجنت خودکار")};
		Brain.Mode[] modes = Brain.Mode.values();
		int tabW = (W - 12) / 3;
		for (int i = 0; i < 3; i++) {
			int tx = x0 + 6 + i * tabW;
			boolean sel = mode == modes[i];
			boolean hov = Draw.inside(mx, my, tx, y0 + 26, tabW - 4, 18);
			Draw.round(ctx, tx, y0 + 26, tabW - 4, 18, sel ? 0xFF1F2745 : hov ? 0xFF171B28 : 0xFF12141C);
			if (sel) Draw.rect(ctx, tx + 4, y0 + 42, tabW - 12, 2, ACCENT);
			Draw.center(ctx, labels[i], tx + (tabW - 4) / 2, y0 + 31, sel ? 0xFFFFFFFF : hov ? TEXT : DIM);
			final Brain.Mode target = modes[i];
			buttons.add(new Btn(tx, y0 + 26, tabW - 4, 18, () -> {
				mode = target;
				scroll = 0;
			}));
		}

		int sideW = Math.min(170, W / 3);
		int logX = x0 + 6, logY = y0 + 50, logW = W - sideW - 18, logH = H - 50 - 34;
		int sideX = x0 + W - sideW - 6;

		drawLog(ctx, logX, logY, logW, logH);
		drawSide(ctx, sideX, logY, sideW, logH, mx, my);
		drawInput(ctx, x0 + 6, y0 + H - 28, W - 12, mx, my);
	}

	private void drawLog(DrawContext ctx, int x, int y, int w, int h) {
		Draw.round(ctx, x, y, w, h, 0xFF0A0C11);
		if (cacheWidth != w || cachePersian != Lang.persian) {
			wrapCache.clear();
			cacheWidth = w;
			cachePersian = Lang.persian;
		}
		List<Brain.Msg> all = new ArrayList<>(Brain.log(mode));
		int from = Math.max(0, all.size() - 70);
		int bubbleMax = (int) ((w - 20) * 0.86);

		// measure
		int total = 0;
		List<int[]> heights = new ArrayList<>();
		for (int i = from; i < all.size(); i++) {
			Brain.Msg m = all.get(i);
			List<String> lines = wrapCache.computeIfAbsent(m, k -> Draw.wrap(k.text(), bubbleMax - 16));
			int bh = lines.size() * 10 + 10;
			heights.add(new int[] {bh});
			total += bh + 5;
		}
		if (Brain.thinking) total += 16;
		maxScroll = Math.max(0, total - h + 8);
		scroll = Math.max(0, Math.min(scroll, maxScroll));

		ctx.enableScissor(x, y, x + w, y + h);
		int bottom = y + h - 4 + scroll;
		if (Brain.thinking) {
			Draw.text(ctx, Lang.pick("thinking", "در حال فکر") + "...", x + 10, bottom - 12, DIM);
			bottom -= 16;
		}
		for (int i = all.size() - 1; i >= from; i--) {
			Brain.Msg m = all.get(i);
			List<String> lines = wrapCache.get(m);
			int bh = heights.get(i - from)[0];
			int top = bottom - bh;
			if (top < y + h && bottom > y) {
				int bw = 0;
				for (String l : lines) bw = Math.max(bw, Draw.width(l));
				bw += 16;
				int bx = m.user() ? x + w - bw - 8 : x + 8;
				Draw.round(ctx, bx, top, bw, bh, m.user() ? 0xFF263055 : 0xFF151926);
				if (!m.user()) Draw.rect(ctx, bx, top + 1, 2, bh - 2, mode == Brain.Mode.AGENT ? 0xFF3DDC84 : mode == Brain.Mode.FINDER ? 0xFFFF4040 : ACCENT);
				int ly = top + 5;
				for (String l : lines) {
					boolean rtl = Draw.hasRtl(l);
					int lx = rtl ? bx + bw - 8 - Draw.width(l) : bx + 8;
					Draw.text(ctx, l, lx, ly, m.user() ? 0xFFFFFFFF : TEXT);
					ly += 10;
				}
			}
			bottom = top - 5;
			if (bottom < y - 40) break;
		}
		ctx.disableScissor();
		if (maxScroll > 0) {
			int bh = Math.max(14, h * h / (h + maxScroll));
			int by = y + (int) ((h - bh) * (1.0 - scroll / (double) maxScroll));
			Draw.rect(ctx, x + w - 3, by, 2, bh, 0xFF3A4264);
		}
	}

	private void chip(DrawContext ctx, int x, int y, int w, String label, int color, int mx, int my, Runnable r) {
		boolean hov = Draw.inside(mx, my, x, y, w, 14);
		Draw.round(ctx, x, y, w, 14, hov ? 0xFF222844 : 0xFF151926);
		Draw.outline(ctx, x, y, w, 14, hov ? color : 0xFF252B3D);
		Draw.text(ctx, Draw.fit(label, w - 8), x + 4, y + 3, hov ? 0xFFFFFFFF : 0xFFB5BACB);
		buttons.add(new Btn(x, y, w, 14, r));
	}

	private void drawSide(DrawContext ctx, int x, int y, int w, int h, int mx, int my) {
		Draw.round(ctx, x, y, w, h, 0xFF0F1118);
		int cy = y + 6;
		int cw = w - 10;
		switch (mode) {
			case CHAT -> {
				Draw.text(ctx, Lang.pick("Try asking", "امتحان کن"), x + 6, cy, DIM);
				cy += 12;
				String[][] q = {
					{"Where am I?", "کجام؟"},
					{"How do I find diamonds?", "الماس کجا پیدا میشه؟"},
					{"How to craft an iron pickaxe?", "کلنگ آهنی چطور بسازم؟"},
					{"What does KillAura do?", "KillAura چیکار میکنه؟"},
					{"How does anti-xray work?", "آنتی ایکس ری چطور کار میکنه؟"},
					{"What is in my inventory?", "تو اینونتوری چی دارم؟"}
				};
				for (String[] s : q) {
					String text = Lang.pick(s[0], s[1]);
					chip(ctx, x + 5, cy, cw, text, ACCENT, mx, my, () -> Brain.submit(mode, text));
					cy += 17;
				}
				cy += 6;
				Draw.text(ctx, Lang.pick("Optional LLM:", "LLM اختیاری:"), x + 6, cy, DIM);
				cy += 11;
				for (String l : Draw.wrap(Lang.pick("/llm on  /endpoint <url>  /key <key>  /model <name>  (type /help)", "/llm on  /endpoint <url>  /key <key>  /model <name>  (/help)"), cw)) {
					Draw.text(ctx, l, x + 6, cy, 0xFF5B6178);
					cy += 10;
				}
			}
			case FINDER -> {
				Scanner sc = Scanner.I;
				Draw.text(ctx, Lang.pick("Quick search", "جستجوی سریع"), x + 6, cy, DIM);
				cy += 12;
				String[][] q = {{"diamond ore", "الماس"}, {"ancient debris", "ancient debris"}, {"chest", "صندوق"}, {"spawner", "spawner"}, {"ender chest", "ender chest"}, {"base", "بیس"}};
				int half = (cw - 4) / 2;
				for (int i = 0; i < q.length; i++) {
					String text = Lang.pick(q[i][0], q[i][1]);
					chip(ctx, x + 5 + (i % 2) * (half + 4), cy + (i / 2) * 17, half, text, 0xFFFF4040, mx, my, () -> Brain.submit(mode, text));
				}
				cy += 3 * 17 + 3;
				chip(ctx, x + 5, cy, cw, Lang.pick("Stop & clear", "توقف و پاک کردن"), 0xFFFF4040, mx, my, () -> Brain.submit(mode, "stop"));
				cy += 20;
				String st = sc.isActive() ? Lang.pick("ACTIVE", "فعال") : Lang.pick("idle", "غیرفعال");
				Draw.text(ctx, Lang.pick("Scanner: ", "اسکنر: ") + st, x + 6, cy, sc.isActive() ? 0xFF3DDC84 : DIM);
				cy += 10;
				if (sc.query() != null) {
					Draw.text(ctx, Draw.fit(Lang.pick("Target: ", "هدف: ") + sc.query().label(), cw), x + 6, cy, TEXT);
					cy += 10;
					Draw.text(ctx, Lang.pick("Found: ", "پیدا شده: ") + (sc.query().base() ? sc.sites().size() + " site(s)" : sc.hits().size()), x + 6, cy, 0xFFFF6060);
					cy += 10;
					Draw.text(ctx, Lang.pick("Passes: ", "دور اسکن: ") + sc.passes(), x + 6, cy, DIM);
					cy += 10;
				}
				Draw.text(ctx, Draw.fit("Block budget " + ScanLimits.BLOCK_SEARCH_LIMIT, cw), x + 6, cy, 0xFF4F566C);
				cy += 9;
				Draw.text(ctx, Draw.fit("Base budget  " + ScanLimits.BASE_SEARCH_LIMIT, cw), x + 6, cy, 0xFF4F566C);
				cy += 12;
				if (client != null && client.player != null) {
					List<BlockPos> hits = new ArrayList<>(sc.hits());
					hits.sort((a, b) -> Double.compare(client.player.squaredDistanceTo(a.toCenterPos()), client.player.squaredDistanceTo(b.toCenterPos())));
					for (int i = 0; i < Math.min(4, hits.size()) && cy < y + h - 10; i++) {
						BlockPos p = hits.get(i);
						Draw.text(ctx, p.getX() + " " + p.getY() + " " + p.getZ() + "  " + (int) Math.sqrt(client.player.squaredDistanceTo(p.toCenterPos())) + "m", x + 6, cy, 0xFFFF8080);
						cy += 10;
					}
				}
			}
			case AGENT -> {
				AgentEngine ag = AgentEngine.I;
				boolean on = ag.isActive();
				Draw.text(ctx, on ? Lang.pick("RUNNING", "در حال اجرا") : Lang.pick("idle", "بیکار"), x + 6, cy, on ? 0xFF3DDC84 : DIM);
				if (on) {
					long s = ag.runtimeSeconds();
					Draw.right(ctx, String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60), x + w - 6, cy, DIM);
					cy += 11;
					for (String l : Draw.wrap(ag.goal().title(), cw)) {
						Draw.text(ctx, l, x + 6, cy, TEXT);
						cy += 10;
					}
					for (String l : Draw.wrap(ag.goal().status(), cw)) {
						Draw.text(ctx, l, x + 6, cy, 0xFF9AA0B4);
						cy += 10;
					}
					cy += 2;
					boolean armed = client != null && client.player != null;
					if (armed && ag.guard.target() != null) {
						Draw.text(ctx, Lang.pick("Fighting: ", "در حال نبرد: ") + ag.guard.target().getName().getString(), x + 6, cy, 0xFFFF6060);
						cy += 10;
					}
				} else {
					cy += 11;
				}
				// stop button
				chip(ctx, x + 5, cy, cw, Lang.pick("STOP  (وایسا)", "توقف (stop)"), 0xFFFF4040, mx, my, () -> Brain.submit(mode, "stop"));
				cy += 20;
				Draw.text(ctx, Lang.pick("Quick tasks", "کارهای سریع"), x + 6, cy, DIM);
				cy += 12;
				String[][] q = {
					{"chop wood", "برو چوب بزن"}, {"mine iron", "آهن بکن"}, {"mine diamond", "الماس بکن"}, {"collect items", "آیتم‌ها رو جمع کن"},
					{"analyze this server and progress", "این سرور رو آنالیز کن و خودت توش پیشرفت کن"}
				};
				for (String[] s : q) {
					String text = Lang.pick(s[0], s[1]);
					chip(ctx, x + 5, cy, cw, text, 0xFF3DDC84, mx, my, () -> Brain.submit(mode, text));
					cy += 17;
				}
				cy += 4;
				Draw.text(ctx, Lang.pick("Chat silence: ON", "سکوت در چت: فعال"), x + 6, cy, 0xFF4F566C);
			}
		}
	}

	private void drawInput(DrawContext ctx, int x, int y, int w, int mx, int my) {
		int sendW = 58;
		int bw = w - sendW - 6;
		Draw.round(ctx, x, y, bw, 20, 0xFF14161D);
		Draw.outline(ctx, x, y, bw, 20, 0xFF3A4264);
		String text = INPUT.toString();
		boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
		if (text.isEmpty()) {
			String hint = switch (mode) {
				case CHAT -> Lang.pick("Ask me anything...", "هر چیزی بپرس...");
				case FINDER -> Lang.pick("Block / ore / chest / spawner / base ...", "بلوک / معدن / صندوق / اسپاونر / بیس ...");
				case AGENT -> Lang.pick("Give a task, e.g. chop wood   (stop = halt)", "یک کار بده، مثلاً برو چوب بزن   (وایسا = توقف)");
			};
			Draw.text(ctx, Draw.fit(hint, bw - 16), x + 7, y + 6, 0xFF5B6178);
		} else {
			String shown = text;
			while (shown.length() > 1 && Draw.width(shown) > bw - 20) shown = shown.substring(1);
			Draw.text(ctx, shown + (blink ? "_" : ""), x + 7, y + 6, TEXT);
		}
		boolean hov = Draw.inside(mx, my, x + bw + 6, y, sendW, 20);
		Draw.round(ctx, x + bw + 6, y, sendW, 20, hov ? 0xFF7E9BFF : ACCENT);
		Draw.center(ctx, Lang.pick("Send", "ارسال"), x + bw + 6 + sendW / 2, y + 6, 0xFFFFFFFF);
		buttons.add(new Btn(x + bw + 6, y, sendW, 20, this::send));
	}

	private void send() {
		String t = INPUT.toString().trim();
		if (t.isEmpty()) return;
		INPUT.setLength(0);
		scroll = 0;
		Brain.submit(mode, t);
	}

	// ------------------------------------------------------------------- input
	@Override
	public boolean mouseClicked(double mx, double my, int button) {
		if (clickLangSwitch(mx, my)) return true;
		for (Btn b : buttons) {
			if (Draw.inside(mx, my, b.x, b.y, b.w, b.h)) {
				click();
				b.action.run();
				return true;
			}
		}
		return super.mouseClicked(mx, my, button);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double h, double v) {
		scroll = (int) Math.max(0, Math.min(maxScroll, scroll + v * 24));
		return true;
	}

	@Override
	public boolean keyPressed(int key, int scan, int mods) {
		boolean ctrl = (mods & GLFW.GLFW_MOD_CONTROL) != 0;
		if (key == GLFW.GLFW_KEY_ESCAPE) {
			close();
			return true;
		}
		if ((key == GLFW.GLFW_KEY_MINUS || key == GLFW.GLFW_KEY_KP_SUBTRACT) && INPUT.length() == 0) {
			close();
			return true;
		}
		if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
			send();
			return true;
		}
		if (key == GLFW.GLFW_KEY_BACKSPACE) {
			if (INPUT.length() > 0) INPUT.setLength(INPUT.length() - 1);
			return true;
		}
		if (key == GLFW.GLFW_KEY_TAB) {
			Brain.Mode[] m = Brain.Mode.values();
			mode = m[(mode.ordinal() + 1) % m.length];
			scroll = 0;
			return true;
		}
		if (key == GLFW.GLFW_KEY_PAGE_UP) {
			scroll = Math.min(maxScroll, scroll + 80);
			return true;
		}
		if (key == GLFW.GLFW_KEY_PAGE_DOWN) {
			scroll = Math.max(0, scroll - 80);
			return true;
		}
		if (ctrl && key == GLFW.GLFW_KEY_V && client != null) {
			INPUT.append(client.keyboard.getClipboard().replace("\n", " "));
			return true;
		}
		if (ctrl && key == GLFW.GLFW_KEY_A) {
			INPUT.setLength(0);
			return true;
		}
		return super.keyPressed(key, scan, mods);
	}

	@Override
	public boolean charTyped(char c, int mods) {
		if (c < 32 || c == 127 || INPUT.length() > 400) return false;
		INPUT.append(c);
		return true;
	}

	public static void unusedRef() {
		NexusClient.LOGGER.debug("ai");
	}
}
