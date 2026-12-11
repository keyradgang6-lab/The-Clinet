package dev.nexus.agent;

import dev.nexus.NexusClient;
import dev.nexus.ai.NameResolver;
import dev.nexus.render.Notifications;
import dev.nexus.util.Lang;
import dev.nexus.util.Util;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * "Analyse this server and progress on your own": a staged survival plan that runs for hours.
 * PROBE (safe commands) -> WOOD -> wooden tools -> STONE -> stone tools -> IRON -> SMELT -> iron tools
 * -> DIAMONDS -> diamond tools -> LOOP (endless valuable-ore mining). Every stage has a timeout and
 * a graceful fallback so the agent never gets stuck on a single problem.
 */
public final class ProgressGoal implements Goal {
	private enum Stage { PROBE, WOOD, CRAFT_WOOD, STONE, CRAFT_STONE, IRON, SMELT, CRAFT_IRON, DIAMONDS, CRAFT_DIAMOND, LOOP }

	private record Step(Supplier<Item> item, int times, BooleanSupplier needed) {
	}

	private static final Item[] PICKS = {Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE};
	private static final Item[] AXES = {Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE, Items.DIAMOND_AXE, Items.NETHERITE_AXE};
	private static final Item[] SWORDS = {Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD};

	private Stage stage = Stage.PROBE;
	private long stageTicks;
	private Goals.Mine mine;
	private final Crafter crafter = new Crafter();
	private final Smelter smelter = new Smelter();
	private final List<Step> steps = new ArrayList<>();
	private int stepIdx;
	private boolean stepRunning;
	private boolean smeltStarted;
	private boolean probeStarted;
	private int loopRestart;
	private String status = "";

	@Override
	public String title() {
		return Lang.pick("Autonomous progression - stage: ", "پیشرفت خودکار - مرحله: ") + stage;
	}

	@Override
	public String status() {
		return status;
	}

	@Override
	public void start(AgentEngine e) {
		MinecraftClient mc = MinecraftClient.getInstance();
		String server = mc.getCurrentServerEntry() != null ? mc.getCurrentServerEntry().address : "singleplayer";
		e.log(Lang.pick("Analysing: server=" + server + ", mode=" + mc.interactionManager.getCurrentGameMode().getName()
				+ ", dimension=" + mc.world.getRegistryKey().getValue().getPath() + ", players online=" + mc.getNetworkHandler().getPlayerList().size()
				+ ", difficulty=" + mc.world.getDifficulty().getName(),
			"آنالیز: سرور=" + server + "، حالت=" + mc.interactionManager.getCurrentGameMode().getName()
				+ "، بعد=" + mc.world.getRegistryKey().getValue().getPath() + "، بازیکنان آنلاین=" + mc.getNetworkHandler().getPlayerList().size()
				+ "، درجه سختی=" + mc.world.getDifficulty().getName()));
		stage = Stage.PROBE;
		enter(e, Stage.PROBE);
	}

	// ------------------------------------------------------------------ helpers
	private static boolean has(Item... items) {
		for (Item it : items) if (Util.inventory(s -> s.isOf(it) && ToolUtil.usable(s, 0.05)) >= 0) return true;
		return false;
	}

	private static boolean atLeast(Item[] tiers, int tier) {
		for (int i = tier; i < tiers.length; i++) if (has(tiers[i])) return true;
		return false;
	}

	private static int count(Item it) {
		return Util.count(s -> s.isOf(it));
	}

	private static int logs() {
		return Util.count(s -> s.isIn(ItemTags.LOGS));
	}

	private static int planks() {
		return Util.count(s -> s.isIn(ItemTags.PLANKS));
	}

	private static int cobble() {
		return count(Items.COBBLESTONE) + count(Items.COBBLED_DEEPSLATE);
	}

	private static boolean tableNeeded() {
		return Crafter.findTable(MinecraftClient.getInstance().player) == null && count(Items.CRAFTING_TABLE) == 0;
	}

	private static Item planksItem() {
		for (int i = 0; i < 36; i++) {
			var s = MinecraftClient.getInstance().player.getInventory().getStack(i);
			if (s.isIn(ItemTags.LOGS)) {
				String path = Registries.ITEM.getId(s.getItem()).getPath().replace("stripped_", "").replace("_log", "_planks").replace("_wood", "_planks");
				Item it = Registries.ITEM.get(Identifier.of("minecraft", path));
				if (it != Items.AIR) return it;
			}
		}
		return Items.OAK_PLANKS;
	}

	private static Predicate<BlockState> ores(String... ids) {
		List<Predicate<BlockState>> l = new ArrayList<>();
		for (String id : ids) l.add(NameResolver.forToken(id));
		return s -> {
			for (Predicate<BlockState> p : l) if (p.test(s)) return true;
			return false;
		};
	}

	private boolean skip(Stage s) {
		MinecraftClient mc = MinecraftClient.getInstance();
		return switch (s) {
			case PROBE -> mc.getCurrentServerEntry() == null || !NexusClient.config().probeCommands;
			case WOOD -> atLeast(PICKS, 0) || logs() * 4 + planks() >= 20;
			case STONE -> atLeast(PICKS, 1) || cobble() >= 20 || !atLeast(PICKS, 0);
			case IRON -> !atLeast(PICKS, 1) || atLeast(PICKS, 2) || count(Items.RAW_IRON) + count(Items.IRON_INGOT) >= 6;
			case SMELT -> Util.inventory(st -> st.isOf(Items.RAW_IRON) || st.isOf(Items.RAW_COPPER) || st.isOf(Items.RAW_GOLD)) < 0;
			case DIAMONDS -> !atLeast(PICKS, 2) || atLeast(PICKS, 3) || count(Items.DIAMOND) >= 3;
			default -> false;
		};
	}

	private void enter(AgentEngine e, Stage s) {
		stage = s;
		while (skip(stage) && stage != Stage.LOOP) stage = Stage.values()[stage.ordinal() + 1];
		stageTicks = 0;
		steps.clear();
		stepIdx = 0;
		stepRunning = false;
		smeltStarted = false;
		if (mine != null) mine.stop();
		mine = null;
		String msg = switch (stage) {
			case PROBE -> Lang.pick("Probing the server with safe, rate-limited commands.", "بررسی سرور با دستورات امن و محدود شده.");
			case WOOD -> Lang.pick("Stage 1: collecting wood.", "مرحله ۱: جمع کردن چوب.");
			case CRAFT_WOOD -> Lang.pick("Crafting planks, sticks, crafting table and wooden tools.", "ساخت تخته، چوب، میز کار و ابزار چوبی.");
			case STONE -> Lang.pick("Stage 2: mining stone.", "مرحله ۲: کندن سنگ.");
			case CRAFT_STONE -> Lang.pick("Crafting stone tools and a furnace.", "ساخت ابزار سنگی و کوره.");
			case IRON -> Lang.pick("Stage 3: looking for iron and coal.", "مرحله ۳: پیدا کردن آهن و ذغال.");
			case SMELT -> Lang.pick("Smelting raw ore in a furnace.", "ذوب کردن سنگ معدن در کوره.");
			case CRAFT_IRON -> Lang.pick("Crafting iron tools.", "ساخت ابزار آهنی.");
			case DIAMONDS -> Lang.pick("Stage 4: strip-mining for diamonds.", "مرحله ۴: حفر تونل برای الماس.");
			case CRAFT_DIAMOND -> Lang.pick("Crafting diamond tools.", "ساخت ابزار الماسی.");
			case LOOP -> Lang.pick("Endless phase: mining valuable ores (I keep going until you say stop).", "مرحله بی‌پایان: استخراج معدن‌های ارزشمند (تا وقتی نگویی وایسا ادامه می‌دهم).");
		};
		e.log(msg);
		Notifications.push(Lang.pick("AI progress", "پیشرفت هوش مصنوعی"), msg, Notifications.INFO);
	}

	private void next(AgentEngine e) {
		if (stage == Stage.LOOP) return;
		enter(e, Stage.values()[stage.ordinal() + 1]);
	}

	// --------------------------------------------------------------------- tick
	@Override
	public Result tick(AgentEngine e) {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		stageTicks++;
		if (stageTicks > 14000 && stage != Stage.LOOP) {
			e.log(Lang.pick("Stage timed out - moving on.", "زمان این مرحله تمام شد - می‌روم مرحله بعد."));
			next(e);
			return Result.RUNNING;
		}
		status = stage + " (" + (stageTicks / 20) + "s)";
		switch (stage) {
			case PROBE -> {
				if (!probeStarted) {
					probeStarted = true;
					e.probe.begin(NexusClient.config().probeTeleportCommands);
				}
				HumanLook.idleDrift(3f);
				String line = e.probe.tick();
				if (line != null) e.log(Lang.pick("Probe ", "بررسی ") + line);
				if (e.probe.isDone()) {
					StringBuilder sb = new StringBuilder();
					e.probe.result.forEach((k, v) -> sb.append("/").append(k).append("=").append(v).append("  "));
					e.log(Lang.pick("Server profile: ", "پروفایل سرور: ") + sb);
					next(e);
				}
			}
			case WOOD -> {
				if (mine == null) mine = startMine(e, "logs", s -> s.isIn(BlockTags.LOGS), false, null);
				Result r = mine.tick(e);
				if (logs() >= 10) next(e);
				else if (r == Result.FAILED) fail(e, mine.toolLow());
			}
			case STONE -> {
				if (mine == null) mine = startMine(e, "stone", ores("stone", "cobblestone", "deepslate"), true, null);
				Result r = mine.tick(e);
				if (cobble() >= 24) next(e);
				else if (r == Result.FAILED) fail(e, mine.toolLow());
			}
			case IRON -> {
				if (mine == null) mine = startMine(e, "iron/coal", ores("iron_ore", "deepslate_iron_ore", "coal_ore", "deepslate_coal_ore"), true, 16);
				Result r = mine.tick(e);
				if (count(Items.RAW_IRON) >= 6) next(e);
				else if (r == Result.FAILED) fail(e, mine.toolLow());
			}
			case DIAMONDS -> {
				if (mine == null) mine = startMine(e, "diamond", ores("diamond_ore", "deepslate_diamond_ore"), true, -58);
				Result r = mine.tick(e);
				if (count(Items.DIAMOND) >= 3) {
					Notifications.push(Lang.pick("Diamonds collected!", "الماس جمع شد!"), count(Items.DIAMOND) + " x diamond", Notifications.OK, null, true);
					next(e);
				} else if (r == Result.FAILED) fail(e, mine.toolLow());
			}
			case LOOP -> {
				if (mine == null) mine = startMine(e, "ores", ores("#ores"), true, -16);
				Result r = mine.tick(e);
				if (r == Result.FAILED) {
					if (mine.toolLow()) {
						e.log(Lang.pick("Stopping: my pickaxe is nearly broken. Give me a new tool and tell me to continue.", "متوقف شدم: کلنگم تقریباً خراب شده. ابزار جدید بده و دوباره دستور بده."));
						return Result.FAILED;
					}
					if (++loopRestart > 400) loopRestart = 0;
					mine = null;
				}
			}
			case CRAFT_WOOD, CRAFT_STONE, CRAFT_IRON, CRAFT_DIAMOND -> runSteps(e);
			case SMELT -> {
				if (!smeltStarted) {
					smeltStarted = true;
					smelter.start();
				}
				Smelter.Status st = smelter.tick();
				if (st == Smelter.Status.DONE) {
					e.log(Lang.pick("Smelting finished.", "ذوب کردن تمام شد."));
					next(e);
				} else if (st == Smelter.Status.FAILED) {
					e.log(Lang.pick("Smelting failed: ", "ذوب ناموفق بود: ") + smelter.error);
					next(e);
				}
			}
		}
		return Result.RUNNING;
	}

	private Goals.Mine startMine(AgentEngine e, String label, Predicate<BlockState> pred, boolean underground, Integer y) {
		Goals.Mine m = new Goals.Mine(label, pred, 0, underground, y);
		m.start(e);
		return m;
	}

	private void fail(AgentEngine e, boolean toolLow) {
		e.log(toolLow
			? Lang.pick("Tool durability too low for this stage - skipping it.", "دوام ابزار برای این مرحله کم است - از آن می‌گذرم.")
			: Lang.pick("This stage cannot be completed right now - skipping it.", "این مرحله فعلاً شدنی نیست - از آن می‌گذرم."));
		next(e);
	}

	// ----------------------------------------------------------------- crafting
	private void buildSteps() {
		steps.clear();
		Supplier<Item> pl = ProgressGoal::planksItem;
		Step planks4 = new Step(pl, 4, () -> planks() < 16 && logs() > 0);
		Step sticks = new Step(() -> Items.STICK, 2, () -> count(Items.STICK) < 5 && planks() >= 2);
		Step tablePlanks = new Step(pl, 1, () -> tableNeeded() && planks() < 4 && logs() > 0);
		Step table = new Step(() -> Items.CRAFTING_TABLE, 1, ProgressGoal::tableNeeded);
		switch (stage) {
			case CRAFT_WOOD -> {
				steps.add(planks4);
				steps.add(sticks);
				steps.add(table);
				steps.add(new Step(() -> Items.WOODEN_PICKAXE, 1, () -> !atLeast(PICKS, 0)));
				steps.add(new Step(() -> Items.WOODEN_AXE, 1, () -> !atLeast(AXES, 0)));
				steps.add(new Step(() -> Items.WOODEN_SWORD, 1, () -> !atLeast(SWORDS, 0)));
			}
			case CRAFT_STONE -> {
				steps.add(tablePlanks);
				steps.add(table);
				steps.add(sticks);
				steps.add(new Step(() -> Items.STONE_PICKAXE, 1, () -> !atLeast(PICKS, 1)));
				steps.add(new Step(() -> Items.STONE_AXE, 1, () -> !atLeast(AXES, 1)));
				steps.add(new Step(() -> Items.STONE_SWORD, 1, () -> !atLeast(SWORDS, 1)));
				steps.add(new Step(() -> Items.FURNACE, 1, () -> count(Items.FURNACE) == 0 && cobble() >= 8));
			}
			case CRAFT_IRON -> {
				steps.add(tablePlanks);
				steps.add(table);
				steps.add(sticks);
				steps.add(new Step(() -> Items.IRON_PICKAXE, 1, () -> !atLeast(PICKS, 2)));
				steps.add(new Step(() -> Items.IRON_SWORD, 1, () -> !atLeast(SWORDS, 2)));
				steps.add(new Step(() -> Items.IRON_AXE, 1, () -> !atLeast(AXES, 2)));
			}
			default -> {
				steps.add(tablePlanks);
				steps.add(table);
				steps.add(sticks);
				steps.add(new Step(() -> Items.DIAMOND_PICKAXE, 1, () -> !atLeast(PICKS, 3)));
				steps.add(new Step(() -> Items.DIAMOND_SWORD, 1, () -> !atLeast(SWORDS, 3)));
			}
		}
		stepIdx = 0;
		stepRunning = false;
	}

	private void runSteps(AgentEngine e) {
		if (steps.isEmpty()) buildSteps();
		while (stepIdx < steps.size()) {
			Step s = steps.get(stepIdx);
			if (!stepRunning) {
				if (!s.needed().getAsBoolean()) {
					stepIdx++;
					continue;
				}
				crafter.start(s.item().get(), s.times());
				stepRunning = true;
				status = Lang.pick("Crafting ", "ساخت ") + s.item().get().getName().getString();
			}
			Crafter.Status st = crafter.tick();
			if (st == Crafter.Status.WORKING) return;
			stepRunning = false;
			stepIdx++;
			if (st == Crafter.Status.FAILED) e.log(Lang.pick("Could not craft ", "ساخت ممکن نشد: ") + s.item().get().getName().getString() + " (" + crafter.error + ")");
			else e.log(Lang.pick("Crafted ", "ساخته شد: ") + s.item().get().getName().getString());
			return;
		}
		next(e);
	}

	@Override
	public void stop() {
		if (mine != null) mine.stop();
		Controls.release();
	}

	public static boolean unusedBlocksReference() {
		return Blocks.AIR != null;
	}
}
