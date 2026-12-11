package dev.nexus.agent;

import dev.nexus.ai.NameResolver;
import dev.nexus.util.Lang;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rule based natural-language understanding for agent commands (English + Persian). */
public final class TaskParser {
	public record Parsed(Goal goal, boolean stop, String reply) {
	}

	private static final Pattern COORDS = Pattern.compile("(-?\\d+)[ ,]+(-?\\d+)[ ,]+(-?\\d+)");
	private static final Pattern NUMBER = Pattern.compile("(\\d+)");

	private TaskParser() {
	}

	private static String digits(String s) {
		StringBuilder sb = new StringBuilder();
		for (char c : s.toCharArray()) {
			if (c >= '۰' && c <= '۹') sb.append((char) ('0' + (c - '۰')));
			else if (c >= '٠' && c <= '٩') sb.append((char) ('0' + (c - '٠')));
			else sb.append(c);
		}
		return sb.toString();
	}

	private static boolean any(String t, String... keys) {
		for (String k : keys) if (t.contains(k)) return true;
		return false;
	}

	public static Parsed parse(String raw) {
		String t = digits(NameResolver.normalize(raw));
		if (t.isEmpty()) return null;

		if (any(t, "وایسا", "وایستا", "بایست", "توقف", "ایست", "بسه", "دست نگه", "stop", "halt", "cancel", "abort", "freeze", "enough")) {
			return new Parsed(null, true, Lang.pick("Stopping now.", "باشه، متوقف می‌شوم."));
		}
		Matcher cm = COORDS.matcher(digits(raw));
		if (cm.find() && any(t, "go", "walk", "goto", "برو", "بیا", "مختصات", "coord", "تلپورت", "move")) {
			BlockPos pos = new BlockPos(Integer.parseInt(cm.group(1)), Integer.parseInt(cm.group(2)), Integer.parseInt(cm.group(3)));
			return new Parsed(new Goals.GoTo(pos), false, Lang.pick("Walking to " + pos.toShortString() + ".", "به " + pos.toShortString() + " می‌روم."));
		}
		if (any(t, "آنالیز", "analy", "پیشرفت", "progress", "survive", "survival", "خودت", "بازی کن", "autonomous", "take over", "play the game", "تا ابد", "ساعت")) {
			return new Parsed(new ProgressGoal(), false,
				Lang.pick("Understood. I will analyse the server, probe safe commands and progress on my own until you say \"stop\".",
					"متوجه شدم. سرور را آنالیز می‌کنم، دستورات امن را تست می‌کنم و خودم پیشرفت می‌کنم تا وقتی بگویی «وایسا»."));
		}
		if (any(t, "دنبال من", "follow", "دنبالم", "همراه")) {
			String name = "";
			String[] w = t.split(" ");
			for (int i = 0; i < w.length - 1; i++) if (w[i].equals("follow")) name = w[i + 1];
			return new Parsed(new Goals.Follow(name), false, Lang.pick("Following.", "دنبالت می‌آیم."));
		}
		Matcher nm = NUMBER.matcher(t);
		int number = nm.find() ? Integer.parseInt(nm.group(1)) : 0;

		boolean mineWord = any(t, "بکن", "بشکن", "کن", "mine", "dig", "break", "gather", "استخراج", "بزن", "بیار", "get ", "جمع");
		if (any(t, "چوب", "درخت", "wood", "tree", "chop", "lumber", " log")) {
			return new Parsed(new Goals.Mine("logs", s -> s.isIn(BlockTags.LOGS), number, false, null), false,
				Lang.pick("On my way to chop wood" + (number > 0 ? " (" + number + " logs)" : "") + ".", "می‌روم چوب می‌زنم" + (number > 0 ? " (" + number + " تا)" : "") + "."));
		}
		if (any(t, "جمع کن", "collect", "pick up", "pickup", "بردار", "loot")) {
			return new Parsed(new Goals.Collect(), false, Lang.pick("Collecting items on the ground.", "آیتم‌های روی زمین را جمع می‌کنم."));
		}
		NameResolver.Query q = NameResolver.resolve(t);
		if (q != null && !q.base() && (mineWord || t.split(" ").length <= 3)) {
			Integer y = Goals.idealY(q.label());
			return new Parsed(new Goals.Mine(q.label(), q.test(), number, y != null, y), false,
				Lang.pick("Okay, I will mine " + q.label() + (number > 0 ? " x" + number : "") + ": I walk to it, look at it first, then break it with the best tool.",
					"باشه، " + q.label() + " را می‌کنم: به سمتش می‌روم، اول نگاهش می‌کنم و بعد با بهترین ابزار می‌شکنمش."));
		}
		return null;
	}
}
