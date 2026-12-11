package dev.nexus.module.impl;

import dev.nexus.agent.AgentEngine;
import dev.nexus.agent.BlockBreaker;
import dev.nexus.agent.Controls;
import dev.nexus.agent.MineTask;
import dev.nexus.agent.Navigator;
import dev.nexus.agent.Smelter;
import dev.nexus.ai.NameResolver;
import dev.nexus.mixin.InteractionManagerAccessor;
import dev.nexus.module.Category;
import dev.nexus.module.Module;
import dev.nexus.render.Notifications;
import dev.nexus.setting.BoolSetting;
import dev.nexus.setting.NumberSetting;
import dev.nexus.setting.StringSetting;
import dev.nexus.util.Actions;
import dev.nexus.util.Lang;
import dev.nexus.util.Util;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.block.Fertilizable;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.SheepEntity;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** World interaction modules (mining, building, farming ...). */
public final class WorldModules {
	private WorldModules() {
	}

	public static List<Module> all() {
		return List.of(new AutoMiner(), new Nuker(), new Scaffold(), new Tower(), new AutoFarm(), new BoneMeal(), new TreeBot(), new Collector(),
			new AirPlace(), new AutoBreed(), new ChestStealer(), new AutoShear(), new FastBreak(), new AutoTunnel(), new VeinMiner(), new BuildRandom(),
			new AutoTorch(), new AutoLavaSeal(), new AutoSmelt());
	}

	// ------------------------------------------------------------------------------------------------
	/**
	 * Smart miner: you choose the blocks in settings. It scans nearby, walks to the closest match,
	 * looks at it first, mines it with the best tool (never a nearly-broken one) and picks up drops.
	 */
	public static final class AutoMiner extends Module {
		private final StringSetting blocks = str("Blocks", "diamond_ore, deepslate_diamond_ore");
		private final NumberSetting radius = num("Scan Radius", 32, 8, 64, 1);
		private final NumberSetting reach = num("Range", 4.5, 3, 5.5, 0.1);
		private final NumberSetting minDur = num("Min Durability %", 8, 0, 50, 1);
		private final BoolSetting walk = bool("Auto Walk", true);
		private final BoolSetting useInv = bool("Use Inventory", true);
		private final BoolSetting safe = bool("Safe Mode", true);
		private final BoolSetting drops = bool("Pick Up Drops", true);
		private final NumberSetting lookSpeed = num("Look Speed", 12, 4, 30, 1);
		private final MineTask task = new MineTask();
		private String lastBlocks;
		private long lastWarn;
		private boolean noneWarned;

		public AutoMiner() {
			super("AutoMiner", Category.WORLD, "Mines the blocks you list: finds them nearby, walks there, LOOKS at the block first, mines it with the best tool and stops using tools that are nearly broken");
		}

		@Override
		protected void onEnable() {
			if (AgentEngine.I.isActive()) AgentEngine.I.stop(false);
			task.reset();
			lastBlocks = null;
			noneWarned = false;
		}

		@Override
		public void onTick() {
			if (!blocks.get().equals(lastBlocks)) {
				lastBlocks = blocks.get();
				task.targets = NameResolver.resolveList(blocks.list());
				task.reset();
				if (blocks.list().isEmpty()) {
					Notifications.push("AutoMiner", Lang.pick("Type block names in the Blocks setting (e.g. diamond_ore, iron_ore).", "اسم بلوک‌ها را در تنظیم Blocks بنویس (مثلاً diamond_ore, iron_ore)."), Notifications.WARN);
				}
			}
			task.radius = radius.i();
			task.reach = reach.d();
			task.minDurability = minDur.d() / 100.0;
			task.walk = walk.on();
			task.useInventory = useInv.on();
			task.safe = safe.on();
			task.collectDrops = drops.on();
			task.lookSpeed = lookSpeed.f();

			Controls.begin();
			MineTask.Status st = task.tick();
			Controls.apply();
			long now = System.currentTimeMillis();
			switch (st) {
				case TOOL_LOW -> {
					Notifications.push("AutoMiner", Lang.pick("Tool durability is below the safe limit - AutoMiner stopped to protect it.", "دوام ابزار زیر حد امن است - AutoMiner برای حفظ ابزار متوقف شد."), Notifications.WARN);
					setEnabled(false);
				}
				case NO_TOOL -> {
					if (now - lastWarn > 10000) {
						lastWarn = now;
						Notifications.push("AutoMiner", Lang.pick("No suitable tool for some of these blocks (skipping them).", "برای بعضی از این بلوک‌ها ابزار مناسب نیست (ردشان می‌کنم)."), Notifications.WARN);
					}
				}
				case NONE_FOUND -> {
					if (!noneWarned) {
						noneWarned = true;
						Notifications.push("AutoMiner", Lang.pick("No matching block within " + radius.i() + " blocks. Move closer / explore.", "در " + radius.i() + " بلوک اطراف چیزی پیدا نشد. حرکت کن."), Notifications.INFO);
					}
				}
				default -> noneWarned = false;
			}
		}

		@Override
		public String hudInfo() {
			return String.valueOf(task.minedCount);
		}

		@Override
		protected void onDisable() {
			task.reset();
		}
	}

	public static final class Nuker extends Module {
		private final NumberSetting range = num("Range", 4.5, 2, 5.5, 0.1);
		private final StringSetting blocks = str("Blocks", "");
		private final BoolSetting keepFloor = bool("Safe Mode", true);
		private BlockPos target;

		public Nuker() {
			super("Nuker", Category.WORLD, "Breaks all (or only the listed) blocks around you");
		}

		@Override
		public void onTick() {
			var filter = blocks.list().isEmpty() ? null : NameResolver.resolveList(blocks.list());
			BlockPos feet = mc.player.getBlockPos();
			int r = (int) Math.ceil(range.d());
			if (mc.player.isCreative()) {
				int n = 0;
				for (BlockPos p : BlockPos.iterate(feet.add(-r, -r, -r), feet.add(r, r, r))) {
					BlockState s = mc.world.getBlockState(p);
					if (s.isAir() || !s.getFluidState().isEmpty() || (filter != null && !filter.test(s))) continue;
					if (keepFloor.on() && p.equals(feet.down())) continue;
					if (BlockBreaker.inReach(p, range.d()) && n++ < 8) mc.interactionManager.attackBlock(p.toImmutable(), Direction.UP);
				}
				return;
			}
			if (target != null && (mc.world.getBlockState(target).isAir() || !BlockBreaker.inReach(target, range.d()))) target = null;
			if (target == null) {
				double best = Double.MAX_VALUE;
				for (BlockPos p : BlockPos.iterate(feet.add(-r, -r, -r), feet.add(r, r, r))) {
					BlockState s = mc.world.getBlockState(p);
					if (s.isAir() || !s.getFluidState().isEmpty() || s.getHardness(mc.world, p) < 0 || (filter != null && !filter.test(s))) continue;
					if (keepFloor.on() && (p.equals(feet.down()) || p.equals(feet))) continue;
					if (!BlockBreaker.inReach(p, range.d())) continue;
					double d = mc.player.squaredDistanceTo(Vec3d.ofCenter(p));
					if (d < best) {
						best = d;
						target = p.toImmutable();
					}
				}
			}
			if (target != null) {
				BlockBreaker.Result res = BlockBreaker.step(target, range.d(), 0.05, true, keepFloor.on(), 16f);
				if (res == BlockBreaker.Result.UNSAFE || res == BlockBreaker.Result.NO_TOOL || res == BlockBreaker.Result.OBSTRUCTED || res == BlockBreaker.Result.DONE) target = null;
			}
		}

		@Override
		protected void onDisable() {
			target = null;
			BlockBreaker.stop();
		}
	}

	public static final class Scaffold extends Module {
		private final BoolSetting ahead = bool("Look First", true);

		public Scaffold() {
			super("Scaffold", Category.WORLD, "Places blocks under your feet while you walk");
		}

		@Override
		public void onTick() {
			BlockPos below = mc.player.getBlockPos().down();
			if (ahead.on() && mc.player.getVelocity().horizontalLengthSquared() > 0.002) {
				Vec3d v = mc.player.getVelocity();
				BlockPos next = BlockPos.ofFloored(mc.player.getX() + v.x * 3, mc.player.getY() - 1, mc.player.getZ() + v.z * 3);
				if (mc.world.getBlockState(next).isReplaceable() && mc.world.getBlockState(next.down()).isReplaceable() == false) below = next;
			}
			if (!mc.world.getBlockState(below).isReplaceable()) return;
			int prev = mc.player.getInventory().selectedSlot;
			if (Actions.selectBlock()) Actions.placeAt(below);
			else Util.select(prev);
		}
	}

	public static final class Tower extends Module {
		public Tower() {
			super("Tower", Category.WORLD, "Hold Space to build a pillar straight up");
		}

		@Override
		public void onTick() {
			if (!mc.options.jumpKey.isPressed() || mc.currentScreen != null) return;
			if (!Actions.selectBlock()) return;
			if (mc.player.isOnGround()) {
				Vec3d v = mc.player.getVelocity();
				mc.player.setVelocity(v.x, 0.42, v.z);
			}
			BlockPos feet = mc.player.getBlockPos();
			if (mc.world.getBlockState(feet).isReplaceable() && mc.player.getVelocity().y < 0.2) Actions.placeAt(feet);
		}
	}

	public static final class AutoFarm extends Module {
		private final NumberSetting range = num("Range", 4, 1, 5, 1);
		private int cooldown;

		public AutoFarm() {
			super("AutoFarm", Category.WORLD, "Harvests ripe crops around you and replants them");
		}

		private static boolean seed(net.minecraft.item.ItemStack s) {
			return s.isOf(Items.WHEAT_SEEDS) || s.isOf(Items.CARROT) || s.isOf(Items.POTATO) || s.isOf(Items.BEETROOT_SEEDS);
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0) return;
			int r = range.i();
			BlockPos c = mc.player.getBlockPos();
			for (BlockPos p : BlockPos.iterate(c.add(-r, -2, -r), c.add(r, 2, r))) {
				BlockState s = mc.world.getBlockState(p);
				if (s.getBlock() instanceof CropBlock crop && crop.isMature(s)) {
					mc.interactionManager.attackBlock(p.toImmutable(), Direction.UP);
					mc.player.swingHand(Hand.MAIN_HAND);
					cooldown = 3;
					return;
				}
			}
			int slot = Util.hotbar(AutoFarm::seed);
			if (slot < 0) return;
			for (BlockPos p : BlockPos.iterate(c.add(-r, -2, -r), c.add(r, 2, r))) {
				if (mc.world.getBlockState(p).isOf(Blocks.FARMLAND) && mc.world.getBlockState(p.up()).isAir()) {
					Util.select(slot);
					Actions.interact(p.toImmutable());
					cooldown = 3;
					return;
				}
			}
		}
	}

	public static final class BoneMeal extends Module {
		private final NumberSetting range = num("Range", 4, 1, 5, 1);
		private int cooldown;

		public BoneMeal() {
			super("BoneMeal", Category.WORLD, "Uses bone meal on growing crops and saplings around you");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0) return;
			int slot = Util.hotbar(s -> s.isOf(Items.BONE_MEAL));
			if (slot < 0) return;
			int r = range.i();
			BlockPos c = mc.player.getBlockPos();
			for (BlockPos p : BlockPos.iterate(c.add(-r, -2, -r), c.add(r, 2, r))) {
				BlockState s = mc.world.getBlockState(p);
				if (s.getBlock() instanceof Fertilizable f && !(s.isOf(Blocks.GRASS_BLOCK)) && f.isFertilizable(mc.world, p, s)) {
					Util.select(slot);
					Actions.interact(p.toImmutable());
					cooldown = 5;
					return;
				}
			}
		}
	}

	public static final class TreeBot extends Module {
		private final MineTask task = new MineTask();
		private final NumberSetting radius = num("Scan Radius", 32, 8, 64, 1);

		public TreeBot() {
			super("TreeBot", Category.WORLD, "Finds the nearest tree, walks to it and chops all its logs (looks at each log first)");
		}

		@Override
		protected void onEnable() {
			if (AgentEngine.I.isActive()) AgentEngine.I.stop(false);
			task.targets = s -> s.isIn(BlockTags.LOGS);
			task.reset();
		}

		@Override
		public void onTick() {
			task.radius = radius.i();
			Controls.begin();
			MineTask.Status st = task.tick();
			Controls.apply();
			if (st == MineTask.Status.TOOL_LOW) setEnabled(false);
		}

		@Override
		protected void onDisable() {
			task.reset();
		}
	}

	public static final class Collector extends Module {
		private final NumberSetting radius = num("Radius", 16, 4, 48, 1);
		private final Navigator nav = new Navigator();

		public Collector() {
			super("Collector", Category.WORLD, "Walks to dropped items and picks them up");
		}

		@Override
		public void onTick() {
			Controls.begin();
			if (!nav.busy()) {
				ItemEntity best = null;
				double bd = Double.MAX_VALUE;
				for (ItemEntity e : mc.world.getEntitiesByClass(ItemEntity.class, mc.player.getBoundingBox().expand(radius.d()), i -> i.age > 6)) {
					double d = mc.player.squaredDistanceTo(e);
					if (d < bd) {
						bd = d;
						best = e;
					}
				}
				if (best != null) nav.goTo(best.getBlockPos());
			}
			nav.tick();
			Controls.apply();
		}

		@Override
		protected void onDisable() {
			nav.cancel();
			Controls.release();
		}
	}

	public static final class AirPlace extends Module {
		private final NumberSetting reach = num("Range", 4.5, 2, 6, 0.5);
		private int cooldown;

		public AirPlace() {
			super("AirPlace", Category.WORLD, "Right-click to place blocks in mid-air along your view (attached to any nearby block)");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0 || !mc.options.useKey.isPressed() || mc.currentScreen != null) return;
			if (!Actions.isPlaceable(mc.player.getMainHandStack())) return;
			Vec3d eye = mc.player.getEyePos(), look = mc.player.getRotationVec(1f);
			for (double d = 1.0; d <= reach.d(); d += 0.5) {
				BlockPos p = BlockPos.ofFloored(eye.add(look.multiply(d)));
				if (mc.world.getBlockState(p).isReplaceable() && Actions.placeAt(p)) {
					cooldown = 4;
					return;
				}
			}
		}
	}

	public static final class AutoBreed extends Module {
		private final Map<UUID, Long> done = new HashMap<>();
		private int cooldown;

		public AutoBreed() {
			super("AutoBreed", Category.WORLD, "Feeds nearby animals with the food you hold in your hotbar so they breed");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0) return;
			long now = mc.world.getTime();
			for (Entity e : mc.world.getEntities()) {
				if (!(e instanceof AnimalEntity a) || mc.player.squaredDistanceTo(a) > 16 || a.isBaby() || a.isInLove() || a.getBreedingAge() != 0) continue;
				if (done.getOrDefault(a.getUuid(), 0L) > now) continue;
				int slot = Util.hotbar(a::isBreedingItem);
				if (slot < 0) continue;
				Util.select(slot);
				mc.interactionManager.interactEntity(mc.player, a, Hand.MAIN_HAND);
				done.put(a.getUuid(), now + 6000);
				cooldown = 8;
				return;
			}
		}
	}

	public static final class ChestStealer extends Module {
		private final NumberSetting delay = num("Delay", 2, 0, 10, 1);
		private final BoolSetting autoClose = bool("Auto Close", true);
		private int t;

		public ChestStealer() {
			super("ChestStealer", Category.WORLD, "Moves every item out of an opened chest into your inventory");
		}

		@Override
		public void onTick() {
			if (!(mc.currentScreen instanceof GenericContainerScreen gs)) {
				t = 0;
				return;
			}
			if (t++ < delay.i()) return;
			t = 0;
			GenericContainerScreenHandler h = gs.getScreenHandler();
			int size = h.getRows() * 9;
			for (int i = 0; i < size; i++) {
				if (!h.getSlot(i).getStack().isEmpty()) {
					mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
					return;
				}
			}
			if (autoClose.on()) mc.player.closeHandledScreen();
		}
	}

	public static final class AutoShear extends Module {
		private int cooldown;

		public AutoShear() {
			super("AutoShear", Category.WORLD, "Shears nearby sheep when you hold shears");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0) return;
			int slot = Util.hotbar(s -> s.isOf(Items.SHEARS));
			if (slot < 0) return;
			for (Entity e : mc.world.getEntities()) {
				if (e instanceof SheepEntity sheep && sheep.isShearable() && mc.player.squaredDistanceTo(sheep) < 16) {
					Util.select(slot);
					mc.interactionManager.interactEntity(mc.player, sheep, Hand.MAIN_HAND);
					cooldown = 10;
					return;
				}
			}
		}
	}

	public static final class FastBreak extends Module {
		public FastBreak() {
			super("FastBreak", Category.WORLD, "Removes the delay between breaking two blocks");
		}

		@Override
		public void onTick() {
			if (mc.interactionManager != null) ((InteractionManagerAccessor) mc.interactionManager).nexus$setBlockBreakingCooldown(0);
		}
	}

	public static final class AutoTunnel extends Module {
		private final MineTask task = new MineTask();
		private BlockPos goal;

		public AutoTunnel() {
			super("AutoTunnel", Category.WORLD, "Digs a safe 1x2 tunnel straight ahead in the direction you are facing");
		}

		@Override
		protected void onEnable() {
			if (AgentEngine.I.isActive()) AgentEngine.I.stop(false);
			task.reset();
			Direction d = mc.player.getHorizontalFacing();
			goal = new BlockPos(mc.player.getBlockX() + d.getOffsetX() * 400, mc.player.getBlockY(), mc.player.getBlockZ() + d.getOffsetZ() * 400);
		}

		@Override
		public void onTick() {
			Controls.begin();
			MineTask.Status st = task.digToward(goal);
			Controls.apply();
			if (st == MineTask.Status.TOOL_LOW || st == MineTask.Status.NO_TOOL) {
				Notifications.push("AutoTunnel", Lang.pick("Stopped: no safe tool / blocked.", "متوقف شد: ابزار امن نیست یا مسیر بسته است."), Notifications.WARN);
				setEnabled(false);
			}
		}

		@Override
		protected void onDisable() {
			task.reset();
		}
	}

	public static final class VeinMiner extends Module {
		private final MineTask task = new MineTask();
		private boolean active;
		private net.minecraft.block.Block type;

		public VeinMiner() {
			super("VeinMiner", Category.WORLD, "Hold attack on an ore: the whole connected vein is mined automatically");
		}

		@Override
		public void onTick() {
			if (!active) {
				if (mc.options.attackKey.isPressed() && mc.crosshairTarget instanceof net.minecraft.util.hit.BlockHitResult h
					&& h.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK) {
					BlockState s = mc.world.getBlockState(h.getBlockPos());
					String id = net.minecraft.registry.Registries.BLOCK.getId(s.getBlock()).getPath();
					if (id.endsWith("_ore") || id.equals("ancient_debris") || s.isIn(BlockTags.LOGS)) {
						type = s.getBlock();
						task.targets = st -> st.isOf(type);
						task.radius = 7;
						task.walk = false;
						task.collectDrops = false;
						task.reset();
						active = true;
					}
				}
				return;
			}
			Controls.begin();
			MineTask.Status st = task.tick();
			Controls.apply();
			if (st == MineTask.Status.NONE_FOUND || st == MineTask.Status.TOOL_LOW || st == MineTask.Status.NO_TOOL) {
				active = false;
				task.reset();
			}
		}

		@Override
		protected void onDisable() {
			active = false;
			task.reset();
		}
	}

	public static final class BuildRandom extends Module {
		private final Random rnd = new Random();
		private final NumberSetting range = num("Range", 4, 1, 5, 1);

		public BuildRandom() {
			super("BuildRandom", Category.WORLD, "Places blocks at random spots around you (creative building fun)");
		}

		@Override
		public void onTick() {
			if (!Actions.isPlaceable(mc.player.getMainHandStack()) && !Actions.selectBlock()) return;
			int r = range.i();
			BlockPos c = mc.player.getBlockPos().add(rnd.nextInt(2 * r + 1) - r, rnd.nextInt(2 * r + 1) - r, rnd.nextInt(2 * r + 1) - r);
			if (c.equals(mc.player.getBlockPos()) || c.equals(mc.player.getBlockPos().up())) return;
			Actions.placeAt(c);
		}
	}

	public static final class AutoTorch extends Module {
		private final NumberSetting level = num("Threshold", 6, 1, 14, 1);
		private int cooldown;

		public AutoTorch() {
			super("AutoTorch", Category.WORLD, "Places torches on the floor when the light level around you is low");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0) return;
			BlockPos feet = mc.player.getBlockPos();
			if (mc.world.getLightLevel(LightType.BLOCK, feet) >= level.i() || !mc.world.getBlockState(feet).isAir()) return;
			if (!mc.world.getBlockState(feet.down()).isSideSolidFullSquare(mc.world, feet.down(), Direction.UP)) return;
			int slot = Util.hotbar(s -> s.isOf(Items.TORCH));
			if (slot < 0) return;
			int prev = mc.player.getInventory().selectedSlot;
			Util.select(slot);
			Actions.interact(feet.down());
			Util.select(prev);
			cooldown = 30;
		}
	}

	public static final class AutoLavaSeal extends Module {
		private int cooldown;

		public AutoLavaSeal() {
			super("AutoLavaSeal", Category.WORLD, "Covers lava within reach with a block from your hotbar");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0) return;
			BlockPos c = mc.player.getBlockPos();
			for (BlockPos p : BlockPos.iterate(c.add(-4, -3, -4), c.add(4, 3, 4))) {
				if (mc.world.getFluidState(p).isIn(FluidTags.LAVA)) {
					int prev = mc.player.getInventory().selectedSlot;
					if (Actions.selectBlock() && Actions.placeAt(p.toImmutable())) {
						cooldown = 3;
						return;
					}
					Util.select(prev);
				}
			}
		}
	}

	public static final class AutoSmelt extends Module {
		private final Smelter smelter = new Smelter();
		private boolean running;
		private int cooldown;

		public AutoSmelt() {
			super("AutoSmelt", Category.WORLD, "Smelts raw iron / copper / gold in a nearby (or placed) furnace using coal or wood as fuel");
		}

		@Override
		public void onTick() {
			if (!running) {
				if (cooldown-- > 0) return;
				if (Util.inventory(s -> s.isOf(Items.RAW_IRON) || s.isOf(Items.RAW_COPPER) || s.isOf(Items.RAW_GOLD)) < 0) return;
				smelter.start();
				running = true;
				return;
			}
			Smelter.Status st = smelter.tick();
			if (st != Smelter.Status.WORKING) {
				running = false;
				cooldown = 600;
				if (st == Smelter.Status.FAILED) Notifications.push("AutoSmelt", smelter.error, Notifications.WARN);
				else Notifications.push("AutoSmelt", Lang.pick("Smelting done.", "ذوب کردن تمام شد."), Notifications.OK);
			}
		}

		@Override
		protected void onDisable() {
			running = false;
		}
	}
}
