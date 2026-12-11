package dev.nexus.gui;

import dev.nexus.NexusClient;
import dev.nexus.config.NexusConfig;
import dev.nexus.module.Category;
import dev.nexus.module.Module;
import dev.nexus.setting.BoolSetting;
import dev.nexus.setting.ModeSetting;
import dev.nexus.setting.NumberSetting;
import dev.nexus.setting.Setting;
import dev.nexus.setting.StringSetting;
import dev.nexus.util.Draw;
import dev.nexus.util.Lang;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Wurst-inspired dark ClickGUI.
 * <ul>
 *   <li>One draggable / collapsible / scrollable panel per category, or a single category via the tabs</li>
 *   <li>Live search (type anywhere) matching names and descriptions in both languages</li>
 *   <li>Left click = toggle, right click = settings, middle click = bind key</li>
 *   <li>EN / FA switch in the top-right corner</li>
 * </ul>
 */
public class ClickGuiScreen extends NexusScreen {
	private static final int PW = 124;
	private static final int HEAD = 17;
	private static final int ROW_H = 14;

	private static final int T_MODULE = 0, T_BOOL = 1, T_NUM = 2, T_MODE = 3, T_STR = 4, T_BIND = 5;

	private record Row(int type, Module m, Setting<?> s, int y, int h) {
	}

	private static final class Panel {
		Category cat;
		double x;
		double y;
		boolean open = true;
		float scroll;
		int bodyH;
		int contentH;
	}

	private final List<Panel> panels = new ArrayList<>();
	private final Map<Module, Float> hover = new HashMap<>();
	private Category tab;
	private String search = "";
	private Panel dragging;
	private double dragDX;
	private double dragDY;
	private NumberSetting slider;
	private double sliderX;
	private Panel sliderPanel;
	private StringSetting editing;
	private Module binding;
	private Module hoveredModule;

	public ClickGuiScreen() {
		super("Nexus");
	}

	@Override
	protected void init() {
		if (!panels.isEmpty()) return;
		Map<String, double[]> saved = NexusConfig.get().panels;
		int i = 0;
		double x = 8, y = 50;
		for (Category c : Category.values()) {
			Panel p = new Panel();
			p.cat = c;
			double[] s = saved.get(c.name());
			if (s != null && s.length >= 3) {
				p.x = s[0];
				p.y = s[1];
				p.open = s[2] > 0;
			} else {
				if (x + PW > width - 4) {
					x = 8;
					y += 150;
				}
				p.x = x;
				p.y = y;
				x += PW + 6;
			}
			p.x = Math.max(0, Math.min(width - PW, p.x));
			p.y = Math.max(0, Math.min(height - 30, p.y));
			panels.add(p);
			i++;
		}
	}

	// ------------------------------------------------------------------ layout
	private boolean matches(Module m) {
		if (search.isEmpty()) return true;
		String q = search.toLowerCase();
		return m.name.toLowerCase().contains(q) || m.description.toLowerCase().contains(q)
			|| Lang.moduleName(m).toLowerCase().contains(q) || Lang.moduleDesc(m).toLowerCase().contains(q);
	}

	private List<Module> modulesOf(Category c) {
		List<Module> out = new ArrayList<>();
		for (Module m : NexusClient.modules.in(c)) if (matches(m)) out.add(m);
		return out;
	}

	private List<Row> rows(Panel p) {
		List<Row> out = new ArrayList<>();
		int y = 0;
		for (Module m : modulesOf(p.cat)) {
			out.add(new Row(T_MODULE, m, null, y, ROW_H));
			y += ROW_H;
			if (m.guiExpanded) {
				for (Setting<?> s : m.settings) {
					int type = s instanceof BoolSetting ? T_BOOL : s instanceof NumberSetting ? T_NUM : s instanceof ModeSetting ? T_MODE : T_STR;
					int h = type == T_NUM ? 18 : 13;
					out.add(new Row(type, m, s, y, h));
					y += h;
				}
				out.add(new Row(T_BIND, m, null, y, 13));
				y += 13;
			}
		}
		return out;
	}

	private boolean visible(Panel p) {
		if (tab != null) return p.cat == tab;
		return search.isEmpty() || !modulesOf(p.cat).isEmpty();
	}

	private double px(Panel p) {
		return tab != null ? width / 2.0 - PW / 2.0 : p.x;
	}

	private double py(Panel p) {
		return tab != null ? 50 : p.y;
	}

	private void measure(Panel p) {
		int content = 0;
		List<Row> rs = rows(p);
		if (!rs.isEmpty()) {
			Row last = rs.get(rs.size() - 1);
			content = last.y + last.h;
		}
		p.contentH = content;
		int maxBody = height - (int) py(p) - HEAD - 26;
		p.bodyH = Math.max(ROW_H, Math.min(content, maxBody));
		p.scroll = Math.max(0, Math.min(p.scroll, Math.max(0, content - p.bodyH)));
	}

	// ------------------------------------------------------------------ render
	@Override
	protected void draw(DrawContext ctx, int mx, int my, float delta) {
		// ---- top bar
		Draw.rect(ctx, 0, 0, width, 27, 0xE60B0D12);
		Draw.rect(ctx, 0, 27, width, 1, 0xFF22273A);
		Draw.text(ctx, "NEXUS", 10, 9, ACCENT);
		Draw.text(ctx, "client", 10 + Draw.width("NEXUS") + 4, 9, DIM);
		drawTabs(ctx, mx, my);
		drawLangSwitch(ctx, mx, my);

		// ---- search bar
		int sbw = 190;
		int sbx = width / 2 - sbw / 2;
		Draw.round(ctx, sbx, 31, sbw, 14, 0xFF14161D);
		Draw.outline(ctx, sbx, 31, sbw, 14, editing == null && binding == null ? 0xFF3A4264 : 0xFF22273A);
		boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
		if (search.isEmpty() && editing == null) Draw.text(ctx, Lang.pick("Search modules...", "جستجوی ماژول..."), sbx + 6, 34, 0xFF5B6178);
		else if (!search.isEmpty()) Draw.text(ctx, Draw.fit(search, sbw - 18) + (blink && editing == null ? "_" : ""), sbx + 6, 34, TEXT);
		String count = NexusClient.modules.all().size() + "";
		Draw.right(ctx, count + " modules", width - 10, 34, 0xFF4F566C);

		// ---- panels
		hoveredModule = null;
		for (Panel p : panels) if (visible(p)) drawPanel(ctx, p, mx, my, delta);

		// ---- footer with the description of the hovered module
		if (hoveredModule != null) {
			Module m = hoveredModule;
			String key = m.keybind >= 0 ? "  [" + keyName(m.keybind) + "]" : "";
			String line = Lang.moduleName(m) + key + " - " + Lang.moduleDesc(m);
			List<String> lines = Draw.wrap(line, Math.min(width - 40, 420));
			int h = lines.size() * 10 + 8;
			int w = 0;
			for (String l : lines) w = Math.max(w, Draw.width(l));
			int x = 8, y = height - h - 8;
			Draw.round(ctx, x, y, w + 14, h, 0xF0101218);
			Draw.outline(ctx, x, y, w + 14, h, 0xFF2A2F40);
			int ly = y + 4;
			for (String l : lines) {
				Draw.text(ctx, l, x + 7, ly, TEXT);
				ly += 10;
			}
		} else {
			Draw.text(ctx, Lang.pick("Left click: toggle   Right click: settings   Middle click: bind key   Right Shift: close",
				"کلیک چپ: روشن/خاموش   کلیک راست: تنظیمات   کلیک وسط: انتخاب کلید   راست‌شیفت: بستن"), 8, height - 13, 0xFF4F566C);
		}
	}

	private void drawTabs(DrawContext ctx, int mx, int my) {
		List<String> names = new ArrayList<>();
		names.add(Lang.pick("All", "همه"));
		for (Category c : Category.values()) names.add(c.label());
		int total = 0;
		for (String n : names) total += Draw.width(n) + 14;
		int x = width / 2 - total / 2;
		int idx = 0;
		for (String n : names) {
			int w = Draw.width(n) + 14;
			boolean sel = (idx == 0 && tab == null) || (idx > 0 && tab == Category.values()[idx - 1]);
			boolean hov = Draw.inside(mx, my, x, 5, w, 17);
			if (sel) Draw.round(ctx, x, 5, w, 17, 0xFF1D2233);
			else if (hov) Draw.round(ctx, x, 5, w, 17, 0xFF151822);
			if (sel) Draw.rect(ctx, x + 4, 20, w - 8, 2, ACCENT);
			Draw.text(ctx, n, x + 7, 9, sel ? 0xFFFFFFFF : hov ? TEXT : DIM);
			x += w;
			idx++;
		}
	}

	private void clickTabs(double mx, double my) {
		List<String> names = new ArrayList<>();
		names.add(Lang.pick("All", "همه"));
		for (Category c : Category.values()) names.add(c.label());
		int total = 0;
		for (String n : names) total += Draw.width(n) + 14;
		int x = width / 2 - total / 2;
		int idx = 0;
		for (String n : names) {
			int w = Draw.width(n) + 14;
			if (Draw.inside(mx, my, x, 5, w, 17)) {
				tab = idx == 0 ? null : Category.values()[idx - 1];
				click();
				return;
			}
			x += w;
			idx++;
		}
	}

	private void drawPanel(DrawContext ctx, Panel p, int mx, int my, float delta) {
		measure(p);
		int x = (int) px(p), y = (int) py(p);
		int bodyH = p.open ? p.bodyH : 0;
		// header
		ctx.fillGradient(x, y, x + PW, y + HEAD, 0xFF1B1F2C, 0xFF14171F);
		Draw.rect(ctx, x, y + HEAD - 1, PW, 1, ACCENT);
		Draw.text(ctx, p.cat.label(), x + 7, y + 5, 0xFFFFFFFF);
		int enabled = 0;
		for (Module m : NexusClient.modules.in(p.cat)) if (m.isEnabled()) enabled++;
		Draw.right(ctx, enabled + "/" + NexusClient.modules.in(p.cat).size(), x + PW - 16, y + 5, DIM);
		Draw.text(ctx, p.open ? "-" : "+", x + PW - 11, y + 5, DIM);
		if (!p.open) return;

		Draw.rect(ctx, x, y + HEAD, PW, bodyH, PANEL);
		ctx.enableScissor(x, y + HEAD, x + PW, y + HEAD + bodyH);
		for (Row r : rows(p)) {
			int ry = y + HEAD + r.y - (int) p.scroll;
			if (ry + r.h < y + HEAD || ry > y + HEAD + bodyH) continue;
			boolean inBody = my >= y + HEAD && my < y + HEAD + bodyH;
			boolean over = inBody && Draw.inside(mx, my, x, ry, PW, r.h);
			drawRow(ctx, r, x, ry, over, delta);
			if (over && r.type == T_MODULE) hoveredModule = r.m;
		}
		ctx.disableScissor();
		// scrollbar
		if (p.contentH > p.bodyH) {
			int bh = Math.max(12, p.bodyH * p.bodyH / p.contentH);
			int by = y + HEAD + (int) ((p.bodyH - bh) * (p.scroll / (p.contentH - p.bodyH)));
			Draw.rect(ctx, x + PW - 2, by, 2, bh, 0xFF3A4264);
		}
		Draw.outline(ctx, x, y, PW, HEAD + bodyH, 0xFF22273A);
	}

	private void drawRow(DrawContext ctx, Row r, int x, int y, boolean over, float delta) {
		Module m = r.m;
		switch (r.type) {
			case T_MODULE -> {
				float target = m.isEnabled() ? 1f : 0f;
				m.guiAnim += (target - m.guiAnim) * 0.28f;
				float hv = hover.getOrDefault(m, 0f);
				hv += ((over ? 1f : 0f) - hv) * 0.3f;
				hover.put(m, hv);
				int bg = Draw.lerp(ROW, ROW_HOVER, hv);
				bg = Draw.lerp(bg, 0xFF1B2342, m.guiAnim * 0.7f);
				Draw.rect(ctx, x, y, PW, r.h, bg);
				Draw.rect(ctx, x, y, 2, r.h, Draw.alpha(ACCENT, (int) (255 * m.guiAnim)));
				int col = Draw.lerp(0xFF9AA0B4, 0xFFFFFFFF, Math.max(m.guiAnim, hv * 0.6f));
				Draw.text(ctx, Draw.fit(Lang.moduleName(m), PW - 26), x + 7, y + 3, col);
				if (!m.settings.isEmpty()) Draw.text(ctx, m.guiExpanded ? "v" : ">", x + PW - 10, y + 3, 0xFF5B6178);
			}
			case T_BOOL -> {
				BoolSetting s = (BoolSetting) r.s;
				Draw.rect(ctx, x, y, PW, r.h, over ? 0xFF181B27 : 0xFF11131A);
				Draw.text(ctx, Lang.settingName(s.name), x + 10, y + 3, 0xFFB5BACB);
				int tx = x + PW - 24;
				Draw.round(ctx, tx, y + 3, 16, 8, s.on() ? ACCENT : 0xFF2A2F40);
				Draw.rect(ctx, s.on() ? tx + 9 : tx + 1, y + 4, 6, 6, 0xFFFFFFFF);
			}
			case T_NUM -> {
				NumberSetting s = (NumberSetting) r.s;
				Draw.rect(ctx, x, y, PW, r.h, over ? 0xFF181B27 : 0xFF11131A);
				Draw.text(ctx, Lang.settingName(s.name), x + 10, y + 2, 0xFFB5BACB);
				String v = s.isInteger() ? String.valueOf(s.i()) : String.valueOf(s.d());
				Draw.right(ctx, v, x + PW - 8, y + 2, ACCENT);
				int tx = x + 10, tw = PW - 20;
				Draw.rect(ctx, tx, y + 13, tw, 3, 0xFF2A2F40);
				double f = (s.d() - s.min) / (s.max - s.min);
				Draw.rect(ctx, tx, y + 13, (int) (tw * f), 3, ACCENT);
				Draw.rect(ctx, tx + (int) (tw * f) - 1, y + 11, 3, 7, 0xFFFFFFFF);
			}
			case T_MODE -> {
				ModeSetting s = (ModeSetting) r.s;
				Draw.rect(ctx, x, y, PW, r.h, over ? 0xFF181B27 : 0xFF11131A);
				Draw.text(ctx, Lang.settingName(s.name), x + 10, y + 3, 0xFFB5BACB);
				Draw.right(ctx, s.get(), x + PW - 8, y + 3, ACCENT);
			}
			case T_STR -> {
				StringSetting s = (StringSetting) r.s;
				Draw.rect(ctx, x, y, PW, r.h, over ? 0xFF181B27 : 0xFF11131A);
				Draw.text(ctx, Lang.settingName(s.name), x + 10, y + 3, 0xFFB5BACB);
				boolean ed = editing == s;
				int bx = x + 52, bw = PW - 58;
				Draw.rect(ctx, bx, y + 1, bw, r.h - 2, ed ? 0xFF222844 : 0xFF0B0D12);
				String v = s.get();
				boolean blink = (System.currentTimeMillis() / 450) % 2 == 0;
				String shown = ed ? tail(v, bw - 6) + (blink ? "_" : "") : Draw.fit(v, bw - 6);
				Draw.text(ctx, shown, bx + 3, y + 3, ed ? 0xFFFFFFFF : 0xFF9AA0B4);
			}
			case T_BIND -> {
				Draw.rect(ctx, x, y, PW, r.h, over ? 0xFF181B27 : 0xFF11131A);
				Draw.text(ctx, Lang.pick("Bind", "کلید"), x + 10, y + 3, 0xFFB5BACB);
				String v = binding == m ? "..." : m.keybind < 0 ? Lang.pick("None", "هیچ") : keyName(m.keybind);
				Draw.right(ctx, v, x + PW - 8, y + 3, binding == m ? 0xFFFFD83A : ACCENT);
			}
			default -> {
			}
		}
	}

	private String tail(String s, int maxW) {
		if (Draw.width(s) <= maxW) return s;
		String t = s;
		while (t.length() > 1 && Draw.width(t) > maxW) t = t.substring(1);
		return t;
	}

	private static String keyName(int code) {
		try {
			return InputUtil.fromKeyCode(code, 0).getLocalizedText().getString();
		} catch (Exception e) {
			return "K" + code;
		}
	}

	// ------------------------------------------------------------------- input
	@Override
	public boolean mouseClicked(double mx, double my, int button) {
		if (clickLangSwitch(mx, my)) return true;
		if (my < 27) {
			if (button == 0) clickTabs(mx, my);
			return true;
		}
		stopEditing();
		binding = null;
		for (int i = panels.size() - 1; i >= 0; i--) {
			Panel p = panels.get(i);
			if (!visible(p)) continue;
			int x = (int) px(p), y = (int) py(p);
			int total = HEAD + (p.open ? p.bodyH : 0);
			if (!Draw.inside(mx, my, x, y, PW, total)) continue;
			panels.remove(i);
			panels.add(p);
			if (my < y + HEAD) {
				if (button == 1) p.open = !p.open;
				else if (button == 0 && tab == null) {
					dragging = p;
					dragDX = mx - p.x;
					dragDY = my - p.y;
				}
				click();
				return true;
			}
			for (Row r : rows(p)) {
				int ry = y + HEAD + r.y - (int) p.scroll;
				if (!Draw.inside(mx, my, x, ry, PW, r.h) || my >= y + HEAD + p.bodyH) continue;
				rowClick(r, p, x, mx, button);
				return true;
			}
			return true;
		}
		return super.mouseClicked(mx, my, button);
	}

	private void rowClick(Row r, Panel p, int x, double mx, int button) {
		switch (r.type) {
			case T_MODULE -> {
				if (button == 0) r.m.toggle();
				else if (button == 1 && !r.m.settings.isEmpty()) r.m.guiExpanded = !r.m.guiExpanded;
				else if (button == 1) r.m.guiExpanded = !r.m.guiExpanded;
				else if (button == 2) binding = r.m;
				click();
			}
			case T_BOOL -> {
				((BoolSetting) r.s).toggle();
				NexusConfig.markDirty();
				click();
			}
			case T_NUM -> {
				slider = (NumberSetting) r.s;
				sliderX = x;
				sliderPanel = p;
				updateSlider(mx);
			}
			case T_MODE -> {
				((ModeSetting) r.s).cycle(button == 1 ? -1 : 1);
				NexusConfig.markDirty();
				click();
			}
			case T_STR -> editing = (StringSetting) r.s;
			case T_BIND -> {
				binding = r.m;
				click();
			}
			default -> {
			}
		}
	}

	private void updateSlider(double mx) {
		if (slider == null) return;
		double f = (mx - (sliderX + 10)) / (PW - 20.0);
		f = Math.max(0, Math.min(1, f));
		slider.set(slider.min + f * (slider.max - slider.min));
		NexusConfig.markDirty();
	}

	@Override
	public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
		if (dragging != null) {
			dragging.x = Math.max(0, Math.min(width - PW, mx - dragDX));
			dragging.y = Math.max(0, Math.min(height - 30, my - dragDY));
			NexusConfig.markDirty();
			return true;
		}
		if (slider != null) {
			updateSlider(mx);
			return true;
		}
		return super.mouseDragged(mx, my, button, dx, dy);
	}

	@Override
	public boolean mouseReleased(double mx, double my, int button) {
		if (dragging != null) savePanels();
		dragging = null;
		slider = null;
		sliderPanel = null;
		return super.mouseReleased(mx, my, button);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double h, double v) {
		for (int i = panels.size() - 1; i >= 0; i--) {
			Panel p = panels.get(i);
			if (!visible(p) || !p.open) continue;
			int x = (int) px(p), y = (int) py(p);
			if (Draw.inside(mx, my, x, y + HEAD, PW, p.bodyH)) {
				p.scroll = (float) Math.max(0, Math.min(Math.max(0, p.contentH - p.bodyH), p.scroll - v * 14));
				return true;
			}
		}
		return super.mouseScrolled(mx, my, h, v);
	}

	private void stopEditing() {
		if (editing != null) NexusConfig.markDirty();
		editing = null;
	}

	@Override
	public boolean keyPressed(int key, int scan, int mods) {
		if (binding != null) {
			if (key == GLFW.GLFW_KEY_ESCAPE) binding = null;
			else {
				binding.keybind = (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) ? -1 : key;
				binding = null;
				NexusConfig.markDirty();
			}
			return true;
		}
		if (key == GLFW.GLFW_KEY_RIGHT_SHIFT) {
			close();
			return true;
		}
		boolean ctrl = (mods & GLFW.GLFW_MOD_CONTROL) != 0;
		if (editing != null) {
			if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) stopEditing();
			else if (key == GLFW.GLFW_KEY_BACKSPACE) {
				String v = editing.get();
				if (!v.isEmpty()) editing.set(v.substring(0, v.length() - 1));
			} else if (ctrl && key == GLFW.GLFW_KEY_V && client != null) {
				editing.set(editing.get() + client.keyboard.getClipboard());
			}
			return true;
		}
		if (key == GLFW.GLFW_KEY_ESCAPE) {
			if (!search.isEmpty()) search = "";
			else close();
			return true;
		}
		if (key == GLFW.GLFW_KEY_BACKSPACE) {
			if (!search.isEmpty()) search = search.substring(0, search.length() - 1);
			return true;
		}
		if (ctrl && key == GLFW.GLFW_KEY_V && client != null) {
			search += client.keyboard.getClipboard().replace("\n", " ");
			return true;
		}
		return super.keyPressed(key, scan, mods);
	}

	@Override
	public boolean charTyped(char c, int mods) {
		if (c < 32 || c == 127) return false;
		if (editing != null) {
			editing.set(editing.get() + c);
			return true;
		}
		if (binding == null && search.length() < 40) {
			search += c;
			return true;
		}
		return false;
	}

	private void savePanels() {
		for (Panel p : panels) NexusConfig.get().panels.put(p.cat.name(), new double[] {p.x, p.y, p.open ? 1 : 0});
		NexusConfig.markDirty();
	}

	@Override
	public void close() {
		savePanels();
		stopEditing();
		super.close();
	}
}
