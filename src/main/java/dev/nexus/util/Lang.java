package dev.nexus.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.nexus.config.NexusConfig;
import dev.nexus.module.Module;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Tiny i18n layer: English (default) / Persian. */
public final class Lang {
	private static JsonObject fa = new JsonObject();
	public static boolean persian;

	private static final Map<String, String> SETTINGS = Map.ofEntries(
		Map.entry("Range", "محدوده"), Map.entry("Speed", "سرعت"), Map.entry("Delay", "تاخیر"),
		Map.entry("Radius", "شعاع"), Map.entry("Blocks", "بلوک‌ها"), Map.entry("Players", "بازیکنان"),
		Map.entry("Mobs", "موجودات"), Map.entry("Animals", "حیوانات"), Map.entry("Mode", "حالت"),
		Map.entry("Color", "رنگ"), Map.entry("Fill", "پر کردن"), Map.entry("Tracers", "خطوط"),
		Map.entry("Health", "سلامتی"), Map.entry("Min Durability %", "حداقل دوام ٪"),
		Map.entry("Auto Walk", "حرکت خودکار"), Map.entry("Look First", "اول نگاه کن"),
		Map.entry("Safe Mode", "حالت امن"), Map.entry("Pick Up Drops", "جمع کردن آیتم"),
		Map.entry("Use Inventory", "استفاده از اینونتوری"), Map.entry("Weapons", "سلاح‌ها"),
		Map.entry("Height", "ارتفاع"), Map.entry("Strength", "قدرت"), Map.entry("Chance", "شانس"),
		Map.entry("Smooth Look", "چرخش نرم"), Map.entry("Look Speed", "سرعت چرخش"),
		Map.entry("Scan Radius", "شعاع اسکن"), Map.entry("Max Targets", "حداکثر هدف"),
		Map.entry("Only Visible", "فقط قابل‌دید"), Map.entry("Alerts", "هشدارها"),
		Map.entry("Amount", "مقدار"), Map.entry("Slot", "اسلات"), Map.entry("Threshold", "آستانه"),
		Map.entry("Include Enchanted", "با افسون"), Map.entry("Message", "پیام"),
		Map.entry("Walk Mode", "نوع حرکت"), Map.entry("Max Distance", "حداکثر فاصله")
	);

	private Lang() {
	}

	public static void init() {
		try (InputStream in = Lang.class.getResourceAsStream("/assets/nexus/i18n/fa.json")) {
			if (in != null) {
				fa = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			}
		} catch (Exception ignored) {
		}
		persian = "fa".equalsIgnoreCase(NexusConfig.get().language);
	}

	public static void setPersian(boolean value) {
		persian = value;
		NexusConfig.get().language = value ? "fa" : "en";
		NexusConfig.markDirty();
	}

	public static String pick(String en, String faText) {
		return persian ? faText : en;
	}

	public static String moduleName(Module m) {
		if (!persian) return m.name;
		String v = faEntry(m);
		if (v == null) return m.name;
		int i = v.indexOf('|');
		return i < 0 ? v : v.substring(0, i);
	}

	public static String moduleDesc(Module m) {
		if (!persian) return m.description;
		String v = faEntry(m);
		if (v == null) return m.description;
		int i = v.indexOf('|');
		return i < 0 ? m.description : v.substring(i + 1);
	}

	public static String settingName(String name) {
		if (!persian) return name;
		return SETTINGS.getOrDefault(name, name);
	}

	private static String faEntry(Module m) {
		return fa.has(m.name) ? fa.get(m.name).getAsString() : null;
	}
}
