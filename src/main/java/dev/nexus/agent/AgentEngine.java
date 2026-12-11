package dev.nexus.agent;

import dev.nexus.ai.Brain;
import dev.nexus.render.Notifications;
import dev.nexus.util.Lang;
import dev.nexus.util.Util;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;

import java.util.Random;

/**
 * Autonomous in-game agent. Runs one {@link Goal} at a time and layers three always-on behaviours on
 * top of it: self defence ({@link CombatGuard}), eating, and inventory housekeeping. It never writes in
 * chat - incoming chat is only recorded - and it automatically respawns after dying.
 */
public final class AgentEngine {
	public static final AgentEngine I = new AgentEngine();

	public final CombatGuard guard = new CombatGuard();
	public final ServerProbe probe = new ServerProbe();
	private final Random rnd = new Random();

	private Goal goal;
	private long startedMs;
	private int deadTicks;
	private int junkTimer;
	private String lastGuardEvent = "";

	public boolean isActive() {
		return goal != null;
	}

	public Goal goal() {
		return goal;
	}

	public long runtimeSeconds() {
		return goal == null ? 0 : (System.currentTimeMillis() - startedMs) / 1000;
	}

	public void log(String text) {
		Brain.say(Brain.Mode.AGENT, text);
	}

	public void start(Goal g) {
		stop(false);
		goal = g;
		startedMs = System.currentTimeMillis();
		guard.reset();
		HumanLook.reset();
		try {
			g.start(this);
		} catch (Throwable t) {
			goal = null;
			log("Could not start: " + t);
			return;
		}
		Notifications.push(Lang.pick("AI agent started", "ایجنت شروع شد"), g.title(), Notifications.OK);
	}

	public void stop(boolean announce) {
		if (goal != null) {
			try {
				goal.stop();
			} catch (Throwable ignored) {
			}
			goal = null;
			if (announce) {
				log(Lang.pick("Stopped. I am standing by.", "متوقف شدم. منتظر دستور بعدی هستم."));
				Notifications.push(Lang.pick("AI agent stopped", "ایجنت متوقف شد"), Lang.pick("Waiting for your next command.", "منتظر دستور بعدی."), Notifications.WARN);
			}
		}
		BlockBreaker.stop();
		Controls.release();
		HumanLook.reset();
		guard.reset();
	}

	/** Called for every incoming player chat message. The agent never answers - it stays silent. */
	public void onChat(String sender, String message) {
		if (goal == null) return;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player != null && message.toLowerCase().contains(mc.player.getName().getString().toLowerCase())) {
			log(Lang.pick("(ignored chat from " + sender + ": \"" + message + "\" - staying silent)", "(چت " + sender + " نادیده گرفته شد: «" + message + "» - ساکت می‌مانم)"));
		}
	}

	// -------------------------------------------------------------------- tick
	public void tick() {
		if (goal == null) return;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.world == null) {
			stop(false);
			return;
		}
		ClientPlayerEntity p = mc.player;

		// ---- death handling
		if (p.isDead() || mc.currentScreen instanceof DeathScreen) {
			Controls.release();
			if (++deadTicks > 50 + rnd.nextInt(30)) {
				p.requestRespawn();
				log(Lang.pick("I died - respawning and continuing.", "مردم - دوباره spawn می‌شوم و ادامه می‌دهم."));
				deadTicks = 0;
				guard.reset();
			}
			return;
		}
		deadTicks = 0;

		Controls.begin();
		boolean fighting = false;
		try {
			fighting = guard.tick();
			if (fighting && !guard.lastEvent.equals(lastGuardEvent)) {
				lastGuardEvent = guard.lastEvent;
				log(Lang.pick("Self-defence: ", "دفاع از خود: ") + guard.lastEvent);
			}
			if (!fighting && !survive(p)) {
				housekeeping(p);
				Goal.Result r = goal.tick(this);
				if (r == Goal.Result.DONE) {
					log(Lang.pick("Task finished: ", "کار تمام شد: ") + goal.title());
					Notifications.push(Lang.pick("Task finished", "کار تمام شد"), goal.title(), Notifications.OK, null, true);
					stop(false);
					return;
				}
				if (r == Goal.Result.FAILED) {
					log(Lang.pick("Task could not continue: ", "کار ادامه پیدا نکرد: ") + goal.title());
					Notifications.push(Lang.pick("Task stopped", "کار متوقف شد"), goal.title(), Notifications.WARN);
					stop(false);
					return;
				}
			}
		} catch (Throwable t) {
			log("Agent error: " + t);
			dev.nexus.NexusClient.LOGGER.error("Agent crashed", t);
			stop(false);
			return;
		}
		Controls.apply();
	}

	// ------------------------------------------------------------ survival
	private boolean survive(ClientPlayerEntity p) {
		int food = p.getHungerManager().getFoodLevel();
		if (p.isUsingItem() && Util.isFood(p.getActiveItem())) {
			Controls.use(true);
			return true;
		}
		boolean need = food <= 14 || (p.getHealth() <= 12 && food < 20);
		if (!need || Util.nearest(6, Util::isHostile) != null) return false;
		int slot = bestFood(p, p.getHealth() <= 8);
		if (slot < 0) return false;
		BlockBreaker.stop();
		ToolUtil.equip(new ToolUtil.Choice(slot, ToolUtil.Pick.OK));
		if (slot < 9 && p.getInventory().selectedSlot == slot) Controls.use(true);
		return true;
	}

	private int bestFood(ClientPlayerEntity p, boolean allowGolden) {
		int best = -1;
		int bestN = -1;
		for (int i = 0; i < 36; i++) {
			ItemStack s = p.getInventory().getStack(i);
			if (!Util.isFood(s)) continue;
			String id = net.minecraft.registry.Registries.ITEM.getId(s.getItem()).getPath();
			if (id.contains("rotten") || id.contains("spider_eye") || id.contains("pufferfish") || id.contains("poisonous") || id.contains("chorus")
				|| s.isOf(Items.SUSPICIOUS_STEW) || (!allowGolden && id.contains("golden_apple")) || id.contains("enchanted")) continue;
			FoodComponent fc = s.get(DataComponentTypes.FOOD);
			int n = fc == null ? 0 : fc.nutrition();
			if (n > bestN) {
				bestN = n;
				best = i;
			}
		}
		return best;
	}

	/** Throws away junk when the inventory is (almost) full, one stack every couple of seconds. */
	private void housekeeping(ClientPlayerEntity p) {
		if (++junkTimer < 40) return;
		junkTimer = 0;
		int empty = 0;
		for (int i = 0; i < 36; i++) if (p.getInventory().getStack(i).isEmpty()) empty++;
		if (empty > 2) return;
		boolean keptCobble = false;
		for (int i = 35; i >= 0; i--) {
			ItemStack s = p.getInventory().getStack(i);
			if (s.isEmpty()) continue;
			String id = net.minecraft.registry.Registries.ITEM.getId(s.getItem()).getPath();
			boolean junk = id.equals("dirt") || id.equals("gravel") || id.equals("andesite") || id.equals("diorite") || id.equals("granite")
				|| id.equals("tuff") || id.equals("rotten_flesh") || id.equals("cobbled_deepslate") || id.equals("netherrack") || id.equals("sand");
			if (id.equals("cobblestone")) {
				if (!keptCobble) {
					keptCobble = true;
					continue;
				}
				junk = true;
			}
			if (junk) {
				MinecraftClient.getInstance().interactionManager.clickSlot(p.playerScreenHandler.syncId, i < 9 ? 36 + i : i, 1, SlotActionType.THROW, p);
				return;
			}
		}
	}
}
