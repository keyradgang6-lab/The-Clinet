package dev.nexus.ai;

import dev.nexus.util.Lang;

/** Short practical guidance shown next to scanner alerts. */
public final class Advisor {
	private Advisor() {
	}

	public static String tip(String label, boolean base) {
		String l = label.toLowerCase();
		if (base) {
			return Lang.pick(
				"Player activity detected. Approach carefully: bases can have traps, TNT or claims. Check the server rules before touching anything.",
				"فعالیت بازیکن شناسایی شد. با احتیاط نزدیک شو: ممکن است تله، TNT یا محافظت (claim) داشته باشد. قبل از دست زدن قوانین سرور را بخوان.");
		}
		if (l.contains("diamond") || l.contains("الماس")) {
			return Lang.pick(
				"Diamonds need an iron pickaxe or better. Dig a staircase towards the red box, keep water and blocks for lava, and avoid mining straight down.",
				"الماس به کلنگ آهنی یا بهتر نیاز دارد. به‌صورت پله‌ای به سمت جعبه قرمز حفر کن، آب و بلوک برای گدازه همراه داشته باش و مستقیم به پایین نکن.");
		}
		if (l.contains("debris") || l.contains("netherite")) {
			return Lang.pick(
				"Ancient Debris needs a diamond pickaxe. Mine it from a safe 1x2 tunnel, keep fire resistance and bridge blocks ready - lava lakes are common.",
				"Ancient Debris به کلنگ الماسی نیاز دارد. از داخل یک تونل امن ۱×۲ استخراجش کن و آب/بلوک و مقاومت در برابر آتش همراه داشته باش.");
		}
		if (l.contains("ender")) {
			return Lang.pick("An ender chest usually means a player base nearby - be careful.", "اندر چست معمولاً نشانهٔ بیس بازیکن در نزدیکی است - احتیاط کن.");
		}
		if (l.contains("chest") || l.contains("صندوق") || l.contains("shulker") || l.contains("barrel")) {
			return Lang.pick(
				"Storage found. If it is inside a base, it belongs to someone - check the server rules. Natural chests (dungeons, mineshafts) are fair loot.",
				"محل ذخیره پیدا شد. اگر داخل یک بیس است متعلق به کسی است - قوانین سرور را چک کن. صندوق‌های طبیعی (دانجن، معدن) آزادند.");
		}
		if (l.contains("spawner") || l.contains("اسپاونر")) {
			return Lang.pick(
				"Spawner found. Light the room with torches to stop spawns, bring a sword and a silk touch pickaxe if you want to move it.",
				"اسپاونر پیدا شد. با مشعل اتاق را روشن کن تا موجودات اسپاون نشوند و برای برداشتن آن کلنگ سیلک‌تاچ بیاور.");
		}
		if (l.contains("lava") || l.contains("گدازه")) {
			return Lang.pick("Lava ahead! Never dig straight down and keep a water bucket.", "گدازه پیش رو! هرگز مستقیم به پایین نکن و سطل آب همراه داشته باش.");
		}
		if (l.contains("log") || l.contains("wood") || l.contains("چوب")) {
			return Lang.pick("Trees nearby. Switch to Agent mode and say \"chop wood\" to let me collect it.", "درخت نزدیک است. در حالت Agent بگو «برو چوب بزن» تا خودم جمع کنم.");
		}
		return Lang.pick(
			"Follow the red box / tracer. In Agent mode I can mine it for you: say \"mine " + label + "\".",
			"دنبال جعبه قرمز / خط برو. در حالت Agent می‌توانم برایت بکنمش: بگو «" + label + " بکن».");
	}
}
