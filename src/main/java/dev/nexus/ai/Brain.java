package dev.nexus.ai;

import dev.nexus.NexusClient;
import dev.nexus.agent.AgentEngine;
import dev.nexus.agent.Goal;
import dev.nexus.agent.TaskParser;
import dev.nexus.config.NexusConfig;
import dev.nexus.module.Module;
import dev.nexus.render.Notifications;
import dev.nexus.setting.Setting;
import dev.nexus.util.Lang;
import dev.nexus.util.Util;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeType;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The assistant. Three modes share one conversation log each:
 * CHAT (questions), FINDER (block / base search) and AGENT (autonomous actions).
 * Everything works offline with the built-in knowledge base and live game state; an optional HTTP LLM
 * endpoint can be enabled for open-ended questions.
 */
public final class Brain {
	public enum Mode { CHAT, FINDER, AGENT }

	public record Msg(boolean user, String text, long time) {
	}

	private static final Map<Mode, List<Msg>> LOGS = new EnumMap<>(Mode.class);
	public static volatile boolean thinking;

	static {
		for (Mode m : Mode.values()) LOGS.put(m, Collections.synchronizedList(new ArrayList<>()));
	}

	private Brain() {
	}

	public static List<Msg> log(Mode m) {
		return LOGS.get(m);
	}

	public static void say(Mode m, String text) {
		List<Msg> l = LOGS.get(m);
		l.add(new Msg(false, text, System.currentTimeMillis()));
		while (l.size() > 250) l.remove(0);
	}

	private static void user(Mode m, String text) {
		LOGS.get(m).add(new Msg(true, text, System.currentTimeMillis()));
	}

	public static void greet() {
		if (!LOGS.get(Mode.CHAT).isEmpty()) return;
		say(Mode.CHAT, Lang.pick("Hi! Ask me anything about Minecraft, your current state, recipes (\"how to craft an iron pickaxe\") or this mod's modules.",
			"سلام! هر سوالی درباره ماینکرفت، وضعیت فعلی‌ات، دستور ساخت (مثلاً «آهنی کلنگ چطور بسازم») یا ماژول‌های مود بپرس."));
		say(Mode.FINDER, Lang.pick("Type any block, ore, station or structure (e.g. diamond ore, ancient debris, chest, spawner, base). Matches are highlighted in red and announced top-right.",
			"اسم هر بلوک، معدن یا سازه‌ای را بنویس (مثل الماس، ancient debris، صندوق، spawner، base). موارد پیدا شده قرمز می‌شوند و بالا سمت راست اعلام می‌شوند."));
		say(Mode.AGENT, Lang.pick("Give me a task in plain language: \"chop wood\", \"mine iron 20\", \"go 100 64 -200\", \"analyze this server and progress on your own\". Say \"stop\" to halt me.",
			"یک کار بده: «برو چوب بزن»، «آهن بکن»، «برو 100 64 -200»، «این سرور رو آنالیز کن و خودت پیشرفت کن». برای توقف بگو «وایسا»."));
	}

	// ------------------------------------------------------------------ input
	public static void submit(Mode mode, String text) {
		text = text.trim();
		if (text.isEmpty()) return;
		user(mode, text);
		if (text.startsWith("/")) {
			say(mode, command(text));
			return;
		}
		switch (mode) {
			case CHAT -> chat(text);
			case FINDER -> finder(text);
			case AGENT -> agent(text);
		}
	}

	private static String command(String t) {
		NexusConfig c = NexusConfig.get();
		String[] p = t.substring(1).trim().split("\\s+", 2);
		String arg = p.length > 1 ? p[1].trim() : "";
		switch (p[0].toLowerCase()) {
			case "llm":
				c.llmEnabled = arg.equalsIgnoreCase("on") || arg.equalsIgnoreCase("true");
				NexusConfig.markDirty();
				return "LLM: " + (c.llmEnabled ? "ON (" + c.llmEndpoint + ", model " + c.llmModel + ")" : "OFF");
			case "endpoint":
				c.llmEndpoint = arg;
				NexusConfig.markDirty();
				return "Endpoint = " + arg;
			case "key":
				c.llmKey = arg;
				NexusConfig.markDirty();
				return "API key saved (" + arg.length() + " chars)";
			case "model":
				c.llmModel = arg;
				NexusConfig.markDirty();
				return "Model = " + arg;
			case "prefer":
				c.llmPreferred = arg.equalsIgnoreCase("on");
				NexusConfig.markDirty();
				return "Prefer LLM answers: " + c.llmPreferred;
			case "radius":
				try {
					c.scanChunkRadius = Math.max(2, Math.min(32, Integer.parseInt(arg)));
				} catch (NumberFormatException ignored) {
				}
				NexusConfig.markDirty();
				return "Scan radius (chunks) = " + c.scanChunkRadius;
			case "probe":
				c.probeCommands = arg.equalsIgnoreCase("on");
				NexusConfig.markDirty();
				return "Server command probing: " + c.probeCommands;
			case "clear":
				LOGS.values().forEach(List::clear);
				return "Cleared.";
			default:
				return "/llm on|off   /endpoint <url>   /key <api-key>   /model <name>   /prefer on|off\n/radius <chunks>   /probe on|off   /clear";
		}
	}

	// ------------------------------------------------------------------- CHAT
	private static void chat(String q) {
		NexusConfig c = NexusConfig.get();
		if (LlmClient.available() && c.llmPreferred) {
			askLlm(Mode.CHAT, q, null);
			return;
		}
		String a = answer(q);
		if (a != null) {
			say(Mode.CHAT, a);
		} else if (LlmClient.available()) {
			askLlm(Mode.CHAT, q, null);
		} else {
			say(Mode.CHAT, Lang.pick(
				"I do not know that one offline. Try asking about ores, mobs, recipes (\"how to craft X\"), your status, or a module name. You can also enable an LLM endpoint with /llm on (see /help).",
				"این را در حالت آفلاین نمی‌دانم. درباره معدن‌ها، موجودات، دستور ساخت («چطور X بسازم»)، وضعیتت یا اسم یک ماژول بپرس. می‌توانی با /llm on یک LLM هم وصل کنی (/help)."));
		}
	}

	private static void askLlm(Mode mode, String q, java.util.function.Consumer<String> custom) {
		thinking = true;
		String system = "You are the in-game assistant of a Minecraft 1.21 client mod. Be concise and practical. "
			+ "Answer in the same language as the player (Persian or English). Current state: " + state();
		List<Msg> hist = new ArrayList<>(LOGS.get(mode));
		if (!hist.isEmpty()) hist.remove(hist.size() - 1); // the question is passed separately
		LlmClient.ask(system, hist, q).whenComplete((r, ex) -> {
			thinking = false;
			if (custom != null) {
				custom.accept(ex == null ? r : null);
				return;
			}
			if (ex != null) {
				String fallback = answer(q);
				say(mode, (fallback != null ? fallback + "\n" : "") + "[LLM error: " + ex.getMessage() + "]");
			} else {
				say(mode, r);
			}
		});
	}

	// ----------------------------------------------------------------- FINDER
	private static void finder(String text) {
		String n = NameResolver.normalize(text);
		if (n.equals("stop") || n.equals("clear") || n.contains("پاک") || n.contains("وایسا") || n.equals("off")) {
			Scanner.I.clear();
			say(Mode.FINDER, Lang.pick("Scanner stopped and highlights cleared.", "اسکنر متوقف شد و هایلایت‌ها پاک شدند."));
			return;
		}
		NameResolver.Query q = NameResolver.resolve(text);
		if (q == null) {
			say(Mode.FINDER, Lang.pick("I could not match \"" + text + "\" to any block. Try the English id (e.g. deepslate_diamond_ore) or words like diamond, iron, chest, spawner, base.",
				"«" + text + "» را به هیچ بلوکی نتوانستم وصل کنم. اسم انگلیسی (مثل deepslate_diamond_ore) یا کلماتی مثل الماس، آهن، صندوق، spawner، base را امتحان کن."));
			return;
		}
		Scanner.I.start(q);
		say(Mode.FINDER, q.base()
			? Lang.pick("Base finder started. I scan every loaded chunk (nearest first) for chests, ender chests, shulkers, furnaces, beds, farms and straight dug-out tunnels. Suspected bases are boxed in red and announced top-right.",
			"بیس‌یاب شروع شد. همه چانک‌های لود شده (از نزدیک به دور) را برای صندوق، اندرچست، شالکر، کوره، تخت، مزرعه و تونل‌های مستقیم حفرشده اسکن می‌کنم. بیس‌های مشکوک قرمز می‌شوند و بالا سمت راست اعلام می‌شوند.")
			: Lang.pick("Scanning for \"" + q.label() + "\" in loaded chunks (time-sliced, never freezes the game). Matches are drawn red through walls with tracers.",
			"در حال اسکن «" + q.label() + "» در چانک‌های لود شده (تکه‌تکه، بدون فریز). موارد پیدا شده قرمز و از پشت دیوار با خط نمایش داده می‌شوند."));
	}

	// ------------------------------------------------------------------ AGENT
	private static void agent(String text) {
		TaskParser.Parsed p = TaskParser.parse(text);
		if (p == null && LlmClient.available()) {
			thinking = true;
			String sys = "Convert the player's request into ONE short command from this list and output only the command: "
				+ "stop | chop wood [N] | mine <block> [N] | analyze server and progress | goto X Y Z | collect items | follow <player>. "
				+ "If impossible output: unknown";
			LlmClient.ask(sys, List.of(), text).whenComplete((r, ex) -> {
				thinking = false;
				TaskParser.Parsed q = ex == null ? TaskParser.parse(r) : null;
				if (q == null) say(Mode.AGENT, unknownAgent());
				else runParsed(q);
			});
			return;
		}
		if (p == null) {
			say(Mode.AGENT, unknownAgent());
			return;
		}
		runParsed(p);
	}

	private static String unknownAgent() {
		return Lang.pick("I did not understand that task. Examples: \"chop wood\", \"mine diamond\", \"mine iron 20\", \"go 100 64 -200\", \"collect items\", \"analyze this server and progress\", \"stop\".",
			"این دستور را متوجه نشدم. مثال: «برو چوب بزن»، «الماس بکن»، «آهن 20 تا بکن»، «برو 100 64 -200»، «آیتم‌ها را جمع کن»، «این سرور را آنالیز کن و پیشرفت کن»، «وایسا».");
	}

	private static void runParsed(TaskParser.Parsed p) {
		if (p.stop()) {
			AgentEngine.I.stop(true);
			return;
		}
		say(Mode.AGENT, p.reply());
		Goal g = p.goal();
		MinecraftClient.getInstance().execute(() -> {
			if (!Util.inGame()) {
				say(Mode.AGENT, Lang.pick("Join a world first.", "اول وارد یک دنیا شو."));
				return;
			}
			AgentEngine.I.start(g);
			Notifications.push(Lang.pick("Agent task", "کار ایجنت"), g.title(), Notifications.OK);
		});
	}

	// ------------------------------------------------------------ game state
	public static String state() {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		if (p == null || mc.world == null) return "not in a world";
		BlockPos b = p.getBlockPos();
		String biome = mc.world.getBiome(b).getKey().map(k -> k.getValue().getPath()).orElse("?");
		long t = mc.world.getTimeOfDay() % 24000;
		return "pos=" + b.toShortString() + ", dimension=" + mc.world.getRegistryKey().getValue().getPath() + ", biome=" + biome
			+ ", health=" + (int) p.getHealth() + "/20, food=" + p.getHungerManager().getFoodLevel() + ", time=" + t
			+ (mc.getCurrentServerEntry() != null ? ", server=" + mc.getCurrentServerEntry().address : ", singleplayer");
	}

	// -------------------------------------------------------- knowledge base
	private record Kb(Pattern p, String en, String fa) {
	}

	private static final Map<String, Kb> KB = new LinkedHashMap<>();

	private static void kb(String id, String regex, String en, String fa) {
		KB.put(id, new Kb(Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE), en, fa));
	}

	static {
		kb("diamond", "diamond|الماس|دایموند",
			"Diamonds: Y -64 to 16 in 1.18+, most common around Y -58 (deepslate). Use an iron pickaxe or better. Strip-mine at Y -58 with 1x2 tunnels spaced 3 blocks apart; carry water for lava.",
			"الماس: از Y ‎-64 تا 16، بیشترین شانس نزدیک Y ‎-58 (دیپ‌اسلیت). با کلنگ آهنی یا بهتر. در Y ‎-58 تونل‌های ۱×۲ با فاصله ۳ بلوک بکن و آب برای گدازه همراه داشته باش.");
		kb("debris", "debris|netherite|نترایت|نیترایت",
			"Ancient Debris (Nether): best at Y 15 (also 8-22). Dig 1x2 tunnels, or use beds/TNT carefully. Needs a diamond pickaxe. Smelt it, combine 4 scraps + 4 gold ingots = 1 netherite ingot.",
			"Ancient Debris (ندر): بهترین ارتفاع Y ‎15 (محدوده 8 تا 22). تونل ۱×۲ بکن. کلنگ الماسی لازم است. ذوبش کن؛ ۴ تکه + ۴ شمش طلا = ۱ شمش نترایت.");
		kb("iron", "\\biron\\b|آهن|اهن",
			"Iron: common at Y 15 and in mountains (Y 232). Needs a stone pickaxe. Smelt raw iron in a furnace.",
			"آهن: فراوان در Y ‎15 و کوه‌ها (Y ‎232). کلنگ سنگی لازم است. آهن خام را در کوره ذوب کن.");
		kb("gold", "\\bgold\\b|طلا", "Gold: best at Y -16 (and Badlands surface). Needs an iron pickaxe. Nether gold ore drops nuggets.", "طلا: بهترین ارتفاع Y ‎-16 (و سطح Badlands). کلنگ آهنی لازم است.");
		kb("redstone", "redstone|ردستون", "Redstone: best at Y -59. Iron pickaxe needed.", "ردستون: بهترین ارتفاع Y ‎-59. کلنگ آهنی لازم است.");
		kb("lapis", "lapis|لاجورد", "Lapis: best around Y 0. Stone pickaxe is enough.", "لاجورد: بهترین ارتفاع Y ‎0. کلنگ سنگی کافی است.");
		kb("coal", "\\bcoal\\b|ذغال|زغال", "Coal: most common at Y 45, but found everywhere.", "ذغال: بیشتر در Y ‎45، ولی همه‌جا هست.");
		kb("emerald", "emerald|زمرد", "Emerald only spawns in mountain biomes (high Y, up to 236). Villagers also trade them.", "زمرد فقط در بایوم‌های کوهستانی (Y بالا تا 236) پیدا می‌شود. با روستایی‌ها هم می‌شود معامله کرد.");
		kb("quartz", "quartz|کوارتز", "Nether quartz ore is everywhere in the Nether, most in the open caves above lava level.", "سنگ معدن کوارتز در ندر همه‌جا هست.");
		kb("portal", "nether portal|portal|پورتال|پرتال",
			"Nether portal: obsidian frame 4 wide x 5 tall (corners optional = 10 blocks min), light with flint & steel. Water bucket on lava source makes obsidian.",
			"پورتال ندر: قاب ابسیدین ۴ عرض × ۵ ارتفاع (حداقل ۱۰ بلوک، گوشه‌ها لازم نیست) و با فلینت اند استیل روشنش کن.");
		kb("stronghold", "stronghold|end portal|پورتال اند|دژ",
			"Find a stronghold by throwing Eyes of Ender (craft: ender pearl + blaze powder). They fly towards it; dig down where they sink.",
			"برای پیدا کردن stronghold چشم اندر (Eye of Ender) پرتاب کن؛ به سمت آن می‌رود و جایی که داخل زمین می‌رود پایین بکن.");
		kb("village", "village|دهکده|روستا", "Villages spawn on plains, deserts, savanna, taiga and snowy biomes. Bells, hay bales and dirt paths give them away.", "دهکده‌ها در دشت، بیابان، ساوانا، تایگا و برفی هستند. زنگ، بالات کاه و مسیر خاکی نشانه‌اش است.");
		kb("creeper", "creeper|کریپر", "Creepers explode when close. Hit and back off (sprint-hit knocks them back), or kill with a bow. Cats scare them.", "کریپر نزدیک که شود منفجر می‌شود. بزن و عقب برو یا با کمان بکش. گربه می‌ترساندشان.");
		kb("enderman", "enderman|اندرمن", "Do not look at an enderman's eyes. Water hurts them. Wear a carved pumpkin to look safely.", "به چشم اندرمن نگاه نکن. آب به آن‌ها آسیب می‌زند. کدوی کنده‌کاری‌شده بپوش.");
		kb("wither", "wither|ویدر", "Wither: 4 soul sand/soil in a T + 3 wither skeleton skulls. Fight in a tunnel with a strong sword/bow and healing.", "ویدر: ۴ سول سند به شکل T و ۳ جمجمه ویدر اسکلتون. در تونل و با سلاح قوی بجنگ.");
		kb("dragon", "dragon|اژدها|ender dragon", "Ender Dragon: destroy the end crystals on the pillars first (bow), then fight it while it perches on the portal.", "اژدها: اول کریستال‌های روی ستون‌ها را با کمان بزن، بعد وقتی روی پورتال نشست بجنگ.");
		kb("food", "food|eat|hungry|غذا|گرسنه|بخور", "Best early food: cooked beef/porkchop/salmon, bread, golden carrots. Keep hunger above 18 to regenerate.", "غذای خوب: گوشت پخته، نان، هویج طلایی. برای ریجنریت گرسنگی را بالای ۱۸ نگه دار.");
		kb("xp", "xp|experience|تجربه|اکس پی", "Fast XP: mob farms, smelting, trading, or mining ores. Mending + XP repairs tools.", "تجربه سریع: مزرعه موجودات، ذوب کردن، معامله، استخراج معدن.");
		kb("enchant", "enchant|افسون", "Enchanting table: 15 bookshelves around it for level 30. Prefer Efficiency, Unbreaking and Mending on pickaxes.", "میز افسون: ۱۵ قفسه کتاب دورش برای لول ۳۰. روی کلنگ Efficiency، Unbreaking و Mending بگیر.");
		kb("keys", "key|bind|shortcut|right shift|کلید|شورتکات", "Right Shift: ClickGUI. Minus (-): this AI screen. Every module can be bound: right-click a module, then click Bind.", "راست-شیفت: منوی کلیک‌گوی. کلید منفی (-): همین صفحه هوش مصنوعی. هر ماژول را با کلیک راست و Bind می‌توان به کلید وصل کرد.");
		kb("antixray", "anti.?xray|xray|ایکس ری",
			"Server anti-XRay (Paper engine-mode 1/2) hides ores by sending fake blocks (stone/netherrack) for everything that is not exposed to air. The client only knows real blocks next to air or within a few blocks of you. So the XRay module highlights real ores near you and exposed ones; deep hidden ores appear as you approach.",
			"آنتی‌ایکس‌ری سرور (Paper) بلوک‌های بدون تماس با هوا را جعلی (سنگ/نترک) می‌فرستد. کلاینت فقط بلوک واقعی کنار هوا یا نزدیک تو را می‌داند. پس ماژول XRay معادن واقعی نزدیک و در معرض هوا را نشان می‌دهد و معادن عمیق هنگام نزدیک شدن ظاهر می‌شوند.");
	}

	/** Returns an offline answer or null when nothing matches. */
	public static String answer(String question) {
		String q = question.trim();
		String n = NameResolver.normalize(q);
		MinecraftClient mc = MinecraftClient.getInstance();
		boolean in = Util.inGame();

		if (Pattern.compile("^(hi|hello|hey|salam|سلام|درود|هلو)\\b.*").matcher(n).matches() && n.split(" ").length <= 3) {
			return Lang.pick("Hello! How can I help?", "سلام! چه کمکی از من برمی‌آید؟");
		}
		if (Pattern.compile("help|what can you do|who are you|کمک|راهنما|چیکار می|چه کار").matcher(n).find()) {
			return Lang.pick("I can answer Minecraft questions, tell your status, show recipes, explain every module, find blocks/bases (Finder tab) and play for you (Agent tab). Slash commands: /help.",
				"می‌توانم به سوال‌های ماینکرفت جواب بدهم، وضعیتت را بگویم، دستور ساخت نشان بدهم، ماژول‌ها را توضیح بدهم، بلوک/بیس پیدا کنم (تب Finder) و برایت بازی کنم (تب Agent).");
		}
		if (in && Pattern.compile("where am i|my position|coordinates|coords|کجام|مختصات|موقعیت").matcher(n).find()) {
			return Lang.pick("You are at ", "تو در ") + state();
		}
		if (in && Pattern.compile("status|state|health|hp|hunger|وضعیت|جان|سلامتی|گرسنگی|خون").matcher(n).find()) {
			return state();
		}
		if (in && Pattern.compile("what time|time is it|day or night|ساعت|شب|روز").matcher(n).find()) {
			long t = mc.world.getTimeOfDay() % 24000;
			boolean night = t > 12541 && t < 23458;
			return Lang.pick("World time " + t + " - it is " + (night ? "night (mobs spawn, you can sleep in a bed)." : "day."), "زمان دنیا " + t + " - الان " + (night ? "شب است (موجودات اسپاون می‌شوند، با تخت می‌توانی بخوابی)." : "روز است."));
		}
		if (in && Pattern.compile("inventory|what do i have|my items|اینونتوری|چی دارم|کوله").matcher(n).find()) {
			return Lang.pick("Inventory: ", "اینونتوری: ") + inventorySummary();
		}
		if (Pattern.compile("craft|recipe|how (do i|to) make|how to build|بساز|ساخت|دستور ساخت|چطور").matcher(n).find()) {
			String r = recipe(n);
			if (r != null) return r;
		}
		// module explanation
		for (Module m : NexusClient.modules.all()) {
			if (n.contains(m.name.toLowerCase()) || n.contains(Lang.moduleName(m).toLowerCase())) {
				StringBuilder sb = new StringBuilder(m.name + " [" + m.category.label() + "]: " + Lang.moduleDesc(m));
				if (!m.settings.isEmpty()) {
					sb.append("\n").append(Lang.pick("Settings: ", "تنظیمات: "));
					for (Setting<?> s : m.settings) sb.append(Lang.settingName(s.name)).append(", ");
					sb.setLength(sb.length() - 2);
				}
				return sb.toString();
			}
		}
		Kb best = null;
		int bestHits = 0;
		for (Kb k : KB.values()) {
			java.util.regex.Matcher mm = k.p.matcher(n);
			int hits = 0;
			while (mm.find()) hits++;
			if (hits > bestHits) {
				bestHits = hits;
				best = k;
			}
		}
		return best == null ? null : Lang.pick(best.en, best.fa);
	}

	private static String inventorySummary() {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		Map<String, Integer> m = new LinkedHashMap<>();
		for (int i = 0; i < 41; i++) {
			ItemStack s = p.getInventory().getStack(i);
			if (!s.isEmpty()) m.merge(s.getName().getString(), s.getCount(), Integer::sum);
		}
		if (m.isEmpty()) return Lang.pick("empty", "خالی");
		StringBuilder sb = new StringBuilder();
		m.forEach((k, v) -> sb.append(v).append("x ").append(k).append(", "));
		sb.setLength(sb.length() - 2);
		return sb.toString();
	}

	private static String recipe(String n) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.world == null) return null;
		String cleaned = n.replaceAll("\\b(how|do|i|to|make|craft|recipe|for|a|an|the|build)\\b", " ").replace("چطور", " ").replace("بسازم", " ")
			.replace("بساز", " ").replace("دستور", " ").replace("ساخت", " ").replace("چجوری", " ").trim();
		Item item = NameResolver.findItem(cleaned);
		if (item == null) return null;
		for (RecipeEntry<CraftingRecipe> e : mc.world.getRecipeManager().listAllOfType(RecipeType.CRAFTING)) {
			ItemStack out = e.value().getResult(mc.world.getRegistryManager());
			if (!out.isOf(item)) continue;
			Map<String, Integer> need = new LinkedHashMap<>();
			for (Ingredient ing : e.value().getIngredients()) {
				if (ing.isEmpty()) continue;
				ItemStack[] opts = ing.getMatchingStacks();
				if (opts.length == 0) continue;
				need.merge(opts[0].getName().getString() + (opts.length > 1 ? " (or similar)" : ""), 1, Integer::sum);
			}
			StringBuilder sb = new StringBuilder(Lang.pick("To craft ", "برای ساخت ") + out.getCount() + "x " + out.getName().getString() + Lang.pick(" you need: ", " نیاز داری: "));
			need.forEach((k, v) -> sb.append(v).append("x ").append(k).append(", "));
			sb.setLength(sb.length() - 2);
			sb.append(e.value().fits(2, 2) ? Lang.pick("  (fits the 2x2 inventory grid)", "  (در گرید ۲×۲ اینونتوری جا می‌شود)") : Lang.pick("  (needs a crafting table)", "  (میز کار لازم است)"));
			return sb.toString();
		}
		return Lang.pick("\"" + item.getName().getString() + "\" has no crafting-table recipe (try furnace, loot or trading).", "«" + item.getName().getString() + "» دستور ساخت روی میز کار ندارد (کوره، لوت یا معامله).");
	}
}
