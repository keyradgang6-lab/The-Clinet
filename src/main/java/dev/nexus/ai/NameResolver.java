package dev.nexus.ai;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Turns free text (English or Persian) into block predicates. */
public final class NameResolver {
	public record Query(String label, Predicate<BlockState> test, boolean base) {
	}

	/** key list (separated by |) -> block ids / "#group" tokens */
	private static final Map<String, String[]> SYN = new LinkedHashMap<>();
	private static final Set<String> STOP = new HashSet<>(Arrays.asList(
		"find", "search", "locate", "show", "me", "where", "is", "the", "a", "an", "for", "nearest", "closest", "look",
		"get", "go", "to", "mine", "dig", "break", "and", "some", "of", "please", "block", "blocks", "any", "all",
		"پیدا", "کن", "بگرد", "دنبال", "برای", "را", "رو", "بیاب", "نزدیک", "نزدیکترین", "لطفا", "بکن", "بزن", "برو", "بلوک", "یه", "یک", "و", "از", "کجاست", "کجا", "هست"));

	static {
		syn("ender chest|اندر چست|انتر چست|صندوق اندر", "ender_chest");
		syn("ancient debris|debris|netherite|نترایت|نیترایت|آنسینت|ancient", "ancient_debris");
		syn("diamond|الماس|دایموند", "diamond_ore", "deepslate_diamond_ore", "diamond_block");
		syn("iron|آهن|اهن", "iron_ore", "deepslate_iron_ore");
		syn("coal|ذغال|زغال", "coal_ore", "deepslate_coal_ore");
		syn("gold|طلا", "gold_ore", "deepslate_gold_ore", "nether_gold_ore");
		syn("emerald|زمرد", "emerald_ore", "deepslate_emerald_ore");
		syn("lapis|لاجورد|لاپیس", "lapis_ore", "deepslate_lapis_ore");
		syn("redstone|ردستون|رداستون", "redstone_ore", "deepslate_redstone_ore");
		syn("copper|مس", "copper_ore", "deepslate_copper_ore");
		syn("quartz|کوارتز", "nether_quartz_ore");
		syn("spawner|اسپاونر|اسپانر|مولد", "spawner");
		syn("trial spawner|ترایال", "trial_spawner");
		syn("chest|صندوق|چست", "chest", "trapped_chest", "barrel");
		syn("furnace|کوره", "furnace", "blast_furnace", "smoker");
		syn("crafting|workbench|میز کار|میز ساخت|کرفتینگ", "crafting_table");
		syn("shulker|شالکر|شولکر", "#shulkers");
		syn("bed|تخت", "#beds");
		syn("anvil|سندان", "anvil", "chipped_anvil", "damaged_anvil");
		syn("enchant|افسون", "enchanting_table");
		syn("beacon|بیکن|فانوس دریایی", "beacon");
		syn("obsidian|ابسیدین|ابسیدن", "obsidian", "crying_obsidian");
		syn("portal|پورتال|پرتال", "nether_portal", "end_portal_frame", "end_portal");
		syn("log|logs|wood|tree|چوب|درخت", "#logs");
		syn("leaves|برگ", "#leaves");
		syn("cobblestone|کوبل", "cobblestone");
		syn("stone|سنگ", "stone", "cobblestone", "deepslate");
		syn("sand|ماسه|ماسه", "sand", "red_sand");
		syn("gravel|شن", "gravel");
		syn("dirt|خاک", "dirt", "grass_block", "coarse_dirt");
		syn("clay|رس", "clay");
		syn("lava|گدازه|لاوا", "lava");
		syn("water|آب", "water");
		syn("hopper|هاپر|قیف", "hopper");
		syn("farm|farmland|مزرعه|کشاورزی", "farmland");
		syn("pumpkin|کدو", "pumpkin", "melon");
		syn("sugar cane|نیشکر", "sugar_cane");
		syn("ore|ores|معدن|سنگ معدن", "#ores");
	}

	private NameResolver() {
	}

	private static void syn(String keys, String... ids) {
		SYN.put(keys, ids);
	}

	public static String normalize(String s) {
		return s.toLowerCase().replace('ي', 'ی').replace('ك', 'ک').replace("\u200c", " ")
			.replaceAll("[\\p{Punct}&&[^_]]", " ").replaceAll("\\s+", " ").trim();
	}

	public static boolean isBaseQuery(String t) {
		String n = normalize(t);
		return n.contains("base") || n.contains("بیس") || n.contains("پایگاه") || n.contains("خونه") || n.contains("خانه")
			|| n.contains("player build") || n.contains("hideout") || n.contains("claim");
	}

	public static Predicate<BlockState> forToken(String id) {
		switch (id) {
			case "#logs":
				return s -> s.isIn(BlockTags.LOGS);
			case "#leaves":
				return s -> s.isIn(BlockTags.LEAVES);
			case "#beds":
				return s -> s.isIn(BlockTags.BEDS);
			case "#shulkers":
				return s -> s.getBlock() instanceof ShulkerBoxBlock;
			case "#ores":
				return dev.nexus.render.BlockScan::isOre;
			default:
				Identifier ident = Identifier.of("minecraft", id);
				if (!Registries.BLOCK.containsId(ident)) return s -> false;
				Block b = Registries.BLOCK.get(ident);
				return s -> s.isOf(b);
		}
	}

	/** Resolves user text to a scan query, or null when nothing matched. */
	public static Query resolve(String text) {
		String n = normalize(text);
		if (n.isEmpty()) return null;
		if (isBaseQuery(n) && !n.contains("chest") && !n.contains("صندوق")) {
			return new Query("base", s -> false, true);
		}
		List<Predicate<BlockState>> preds = new ArrayList<>();
		List<String> labels = new ArrayList<>();
		String rest = " " + n + " ";
		for (Map.Entry<String, String[]> e : SYN.entrySet()) {
			for (String key : e.getKey().split("\\|")) {
				String k = normalize(key);
				boolean ascii = k.chars().allMatch(c -> c < 128);
				boolean hit = ascii ? (rest.contains(" " + k + " ") || rest.contains(" " + k + "s ")) : rest.contains(k);
				if (hit) {
					for (String id : e.getValue()) preds.add(forToken(id));
					labels.add(e.getKey().split("\\|")[0]);
					rest = rest.replace(k, " ");
					break;
				}
			}
		}
		if (!preds.isEmpty()) return new Query(String.join(", ", labels), orAll(preds), false);

		// fuzzy search in the block registry
		List<String> tokens = new ArrayList<>();
		for (String t : n.split(" ")) if (!t.isEmpty() && !STOP.contains(t)) tokens.add(t);
		if (tokens.isEmpty()) return null;
		String joined = String.join("_", tokens);
		Set<Block> found = new HashSet<>();
		for (Block b : Registries.BLOCK) {
			String path = Registries.BLOCK.getId(b).getPath();
			if (path.equals(joined)) {
				found.clear();
				found.add(b);
				break;
			}
			if (path.contains(joined)) found.add(b);
		}
		if (found.isEmpty()) {
			for (Block b : Registries.BLOCK) {
				String path = Registries.BLOCK.getId(b).getPath();
				boolean all = true;
				for (String t : tokens) if (!path.contains(t)) all = false;
				if (all) found.add(b);
			}
		}
		if (found.isEmpty() || found.size() > 80) return null;
		return new Query(joined, s -> found.contains(s.getBlock()), false);
	}

	/** Resolves a list of tokens (settings text) to one predicate. */
	public static Predicate<BlockState> resolveList(List<String> tokens) {
		List<Predicate<BlockState>> preds = new ArrayList<>();
		for (String t : tokens) {
			Query q = resolve(t);
			if (q != null && !q.base()) preds.add(q.test());
		}
		return preds.isEmpty() ? s -> false : orAll(preds);
	}

	private static Predicate<BlockState> orAll(List<Predicate<BlockState>> l) {
		return s -> {
			for (Predicate<BlockState> p : l) if (p.test(s)) return true;
			return false;
		};
	}

	/** Finds an item by (English / Persian) name, e.g. "iron pickaxe", "کلنگ آهنی". */
	public static Item findItem(String text) {
		String n = normalize(text).replace("آهنی", "iron").replace("چوبی", "wooden").replace("سنگی", "stone")
			.replace("الماسی", "diamond").replace("طلایی", "golden").replace("کلنگ", "pickaxe").replace("شمشیر", "sword")
			.replace("تبر", "axe").replace("بیل", "shovel").replace("میز کار", "crafting table");
		String joined = n.replace(' ', '_');
		Item best = null;
		for (Item it : Registries.ITEM) {
			String p = Registries.ITEM.getId(it).getPath();
			if (p.equals(joined)) return it;
			if (best == null && p.contains(joined)) best = it;
		}
		return best;
	}
}
