package dev.nexus.agent;

import dev.nexus.util.Lang;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.function.Predicate;

/** Concrete simple goals: mining (wood, ores, anything), walking, following and collecting items. */
public final class Goals {
	private Goals() {
	}

	/** Preferred mining height per resource (used for strip-mining when nothing is visible nearby). */
	public static Integer idealY(String label) {
		String l = label.toLowerCase();
		if (l.contains("diamond") || l.contains("الماس") || l.contains("redstone") || l.contains("ردستون")) return -58;
		if (l.contains("debris") || l.contains("netherite")) return 15;
		if (l.contains("iron") || l.contains("آهن")) return 16;
		if (l.contains("gold") || l.contains("طلا")) return -16;
		if (l.contains("lapis") || l.contains("لاجورد")) return 0;
		if (l.contains("coal") || l.contains("ذغال") || l.contains("copper") || l.contains("مس")) return 45;
		if (l.equals("ore") || l.contains("معدن")) return -16;
		return null;
	}

	// ======================================================================= MINE
	public static final class Mine implements Goal {
		private final String label;
		private final Predicate<BlockState> pred;
		private final int limit;
		private final boolean underground;
		private final Integer fixedY;
		private final MineTask mine = new MineTask();
		private final Explorer explorer = new Explorer();
		private BlockPos tunnelGoal;
		private int turns;
		private int unsafe;
		private int noTool;
		private String status = "";
		private boolean toolLow;

		public Mine(String label, Predicate<BlockState> pred, int limit, boolean underground, Integer idealY) {
			this.label = label;
			this.pred = pred;
			this.limit = limit;
			this.underground = underground;
			this.fixedY = idealY;
		}

		public int mined() {
			return mine.minedCount;
		}

		public boolean toolLow() {
			return toolLow;
		}

		@Override
		public String title() {
			return Lang.pick("Mining ", "استخراج ") + label + (limit > 0 ? " (" + mine.minedCount + "/" + limit + ")" : " (" + mine.minedCount + ")");
		}

		@Override
		public String status() {
			return status;
		}

		@Override
		public void start(AgentEngine e) {
			mine.targets = pred;
			mine.radius = underground ? 40 : 48;
			mine.reset();
			explorer.reset();
		}

		@Override
		public Result tick(AgentEngine e) {
			if (limit > 0 && mine.minedCount >= limit) return Result.DONE;
			MineTask.Status s = mine.tick();
			switch (s) {
				case SEARCHING -> status = Lang.pick("Searching blocks...", "در حال جستجوی بلوک...");
				case WALKING -> {
					status = Lang.pick("Walking to target", "رفتن به سمت هدف");
					explorer.reset();
				}
				case MINING -> {
					status = Lang.pick("Mining (looking at the block)", "در حال کندن (نگاه به بلوک)");
					noTool = 0;
				}
				case DIGGING -> status = Lang.pick("Digging through blocks", "حفر مسیر");
				case NONE_FOUND -> {
					if (underground) {
						status = Lang.pick("Strip-mining to find " + label, "حفر تونل برای پیدا کردن " + label);
						tunnel();
					} else {
						status = Lang.pick("Exploring to find " + label, "گشتن برای پیدا کردن " + label);
						explorer.tick();
					}
				}
				case NO_TOOL -> {
					status = Lang.pick("Right tool missing for some blocks", "ابزار مناسب برای بعضی بلوک‌ها نیست");
					if (++noTool > 12) {
						e.log(Lang.pick("I do not have a suitable tool for " + label + ". Stopping.", "ابزار مناسب برای " + label + " ندارم. متوقف شدم."));
						return Result.FAILED;
					}
				}
				case TOOL_LOW -> {
					toolLow = true;
					e.log(Lang.pick("My tool is almost broken (below the safe durability) - I stop to protect it.",
						"دوام ابزارم خیلی کم شده - برای حفظ آن متوقف می‌شوم."));
					return Result.FAILED;
				}
			}
			return Result.RUNNING;
		}

		private void tunnel() {
			ClientPlayerEntity p = MinecraftClient.getInstance().player;
			if (tunnelGoal == null) {
				Direction dir = Direction.fromHorizontal(((p.getHorizontalFacing().getHorizontal() + turns) & 3));
				int ty = fixedY != null ? fixedY : p.getBlockY() - 8;
				ty = Math.max(MinecraftClient.getInstance().world.getBottomY() + 2, ty);
				tunnelGoal = new BlockPos(p.getBlockX() + dir.getOffsetX() * 300, ty, p.getBlockZ() + dir.getOffsetZ() * 300);
			}
			MineTask.Status st = mine.digToward(tunnelGoal);
			if (st == MineTask.Status.SEARCHING || st == MineTask.Status.NO_TOOL) {
				if (++unsafe > 3) {
					unsafe = 0;
					turns++;
					tunnelGoal = null;
				}
			}
		}

		@Override
		public void stop() {
			mine.reset();
			explorer.reset();
		}
	}

	// ======================================================================= GOTO
	public static final class GoTo implements Goal {
		private final BlockPos target;
		private final Navigator nav = new Navigator();
		private String status = "";

		public GoTo(BlockPos target) {
			this.target = target;
		}

		@Override
		public String title() {
			return Lang.pick("Walking to ", "رفتن به ") + target.getX() + " " + target.getY() + " " + target.getZ();
		}

		@Override
		public String status() {
			return status;
		}

		@Override
		public void start(AgentEngine e) {
			nav.cancel();
			nav.goNearPoint(Vec3d.ofCenter(target), 2.2);
		}

		@Override
		public Result tick(AgentEngine e) {
			Navigator.State s = nav.tick();
			status = Lang.pick("State: ", "وضعیت: ") + s;
			if (s == Navigator.State.ARRIVED) {
				e.log(Lang.pick("Arrived.", "رسیدم."));
				return Result.DONE;
			}
			if (s == Navigator.State.FAILED) {
				e.log(Lang.pick("No walkable path to that position.", "مسیر قابل رفتن به آن نقطه پیدا نشد."));
				return Result.FAILED;
			}
			return Result.RUNNING;
		}

		@Override
		public void stop() {
			nav.cancel();
		}
	}

	// ===================================================================== FOLLOW
	public static final class Follow implements Goal {
		private final String name;
		private final Navigator nav = new Navigator();
		private String status = "";

		public Follow(String name) {
			this.name = name;
		}

		@Override
		public String title() {
			return Lang.pick("Following ", "دنبال کردن ") + (name.isEmpty() ? Lang.pick("nearest player", "نزدیک‌ترین بازیکن") : name);
		}

		@Override
		public String status() {
			return status;
		}

		@Override
		public void start(AgentEngine e) {
			nav.cancel();
		}

		@Override
		public Result tick(AgentEngine e) {
			ClientPlayerEntity me = MinecraftClient.getInstance().player;
			PlayerEntity who = null;
			double best = Double.MAX_VALUE;
			for (PlayerEntity pl : MinecraftClient.getInstance().world.getPlayers()) {
				if (pl == me) continue;
				if (!name.isEmpty() && !pl.getName().getString().equalsIgnoreCase(name)) continue;
				double d = me.squaredDistanceTo(pl);
				if (d < best) {
					best = d;
					who = pl;
				}
			}
			if (who == null) {
				status = Lang.pick("Nobody to follow in range", "کسی برای دنبال کردن نیست");
				return Result.RUNNING;
			}
			status = who.getName().getString();
			if (best > 16) {
				if (!nav.busy() || nav.state() == Navigator.State.ARRIVED) nav.goNearPoint(who.getPos(), 3.0);
				nav.tick();
			} else {
				nav.cancel();
				HumanLook.lookAt(who.getEyePos(), 8f);
			}
			return Result.RUNNING;
		}

		@Override
		public void stop() {
			nav.cancel();
		}
	}

	// ==================================================================== COLLECT
	public static final class Collect implements Goal {
		private final Navigator nav = new Navigator();
		private int idle;
		private String status = "";

		@Override
		public String title() {
			return Lang.pick("Collecting dropped items", "جمع کردن آیتم‌های روی زمین");
		}

		@Override
		public String status() {
			return status;
		}

		@Override
		public void start(AgentEngine e) {
			nav.cancel();
		}

		@Override
		public Result tick(AgentEngine e) {
			ClientPlayerEntity p = MinecraftClient.getInstance().player;
			List<ItemEntity> items = MinecraftClient.getInstance().world.getEntitiesByClass(ItemEntity.class, p.getBoundingBox().expand(24, 8, 24), i -> !i.isRemoved());
			if (items.isEmpty()) {
				if (++idle > 60) {
					e.log(Lang.pick("No more items around.", "آیتم دیگری اطراف نیست."));
					return Result.DONE;
				}
				return Result.RUNNING;
			}
			idle = 0;
			items.sort((a, b) -> Double.compare(p.squaredDistanceTo(a), p.squaredDistanceTo(b)));
			ItemEntity it = items.get(0);
			status = it.getStack().getName().getString() + " x" + it.getStack().getCount();
			if (!nav.busy()) nav.goTo(it.getBlockPos());
			nav.tick();
			return Result.RUNNING;
		}

		@Override
		public void stop() {
			nav.cancel();
		}
	}
}
