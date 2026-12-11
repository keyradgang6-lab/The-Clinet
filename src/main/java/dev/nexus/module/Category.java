package dev.nexus.module;

import dev.nexus.util.Lang;

/** Module categories shown as panels / tabs in the ClickGUI. */
public enum Category {
	COMBAT("Combat", "نبرد"),
	MOVEMENT("Movement", "حرکت"),
	RENDER("Render", "نمایش"),
	PLAYER("Player", "بازیکن"),
	WORLD("World", "دنیا"),
	EXPLOIT("Exploit", "اکسپلویت"),
	MISC("Misc", "متفرقه"),
	HUD("HUD", "نمایشگر");

	private final String en;
	private final String fa;

	Category(String en, String fa) {
		this.en = en;
		this.fa = fa;
	}

	public String label() {
		return Lang.pick(en, fa);
	}
}
