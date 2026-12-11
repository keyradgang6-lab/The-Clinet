package dev.nexus.agent;

import dev.nexus.util.Util;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Reusable "find a block, walk to it, look at it, mine it" behaviour. Used by the AutoMiner module and
 * by the autonomous agent (wood chopping, ore mining, progression).
 *
 * <p>Rules: the target is only mined while the camera really points at it (HumanLook), tools whose
 * durability is below the threshold are never used, dangerous blocks (next to lava) are skipped and
 * when no walking path exists the task tunnels towards the block.
 */
public final class MineTask {
	public enum Status { SEARCHING, WALKING, MINING, DIGGING, NONE_FOUND, TOOL_LOW, NO_TOOL }

	public Predicate<BlockState> targets = s -> false;
	public int radius = 32;
	public double reach = 4.5;
	public double minDurability = 0.08;
	public boolean useInventory = true;
	public boolean walk = true;
	public boolean safe = true;
	public boolean collectDrops = true;
	public float lookSpeed = 12f;

	public int minedCount;
	public BlockPos target;

	private final NearestFinder finder = new NearestFinder();
	private final Navigator nav = new Navigator();
	private final Map<Long, Long> blacklist = new HashMap<>();
	private int breakTicks;
	private int searchCooldown;
	private int navFailTicks;
	private int collectTicks;
	private ItemEntity dropTarget;

	public void reset() {
		target = null;
		dropTarget = null;
		nav.cancel();
		BlockBreaker.stop();
		Controls.release();
		HumanLook.reset();
		searchCooldown = 0;
		navFailTicks = 0;
	}

	public void blacklist(BlockPos p, int ticks) {
		blacklist.put(p.asLong(), MinecraftClient.getInstance().world.getTime() + ticks);
	}

	public Status tick() {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		long now = mc.world.getTime();
		blacklist.values().removeIf(t -> t < now);
		nav.lookSpeed = lookSpeed;

		// ---- finished block? count it
		if (target != null && !targets.test(mc.world.getBlockState(target))) {
			target = null;
			breakTicks = 0;
			minedCount++;
			BlockBreaker.stop();
			collectTicks = 0;
		}

		// ---- pick up the dropped items first
		if (target == null && collectDrops) {
			if (dropTarget == null || dropTarget.isRemoved()) dropTarget = findDrop(p);
			if (dropTarget != null && collectTicks < 140) {
				collectTicks++;
				if (!nav.busy()) nav.goTo(dropTarget.getBlockPos());
				Navigator.State st = nav.tick();
				if (st == Navigator.State.ARRIVED || st == Navigator.State.FAILED) collectTicks += 25;
				return Status.WALKING;
			}
			dropTarget = null;
			if (nav.busy()) nav.cancel();
		}

		// ---- search a target
		if (target == null) {
			if (searchCooldown > 0) {
				searchCooldown--;
				return Status.NONE_FOUND;
			}
			if (!finder.isRunning()) finder.start(targets, radius, bp -> !blacklist.containsKey(bp.asLong()));
			if (!finder.tick(1_500_000L)) return Status.SEARCHING;
			target = finder.result();
			breakTicks = 0;
			navFailTicks = 0;
			nav.cancel();
			if (target == null) {
				searchCooldown = 40;
				return Status.NONE_FOUND;
			}
		}

		// ---- work on the target
		BlockBreaker.Result r = BlockBreaker.step(target, reach, minDurability, useInventory, safe, lookSpeed);
		switch (r) {
			case BREAKING:
				nav.cancel();
				if (++breakTicks > 300) {
					blacklist(target, 3000); // probably protected area / server refuses
					target = null;
					BlockBreaker.stop();
				}
				return Status.MINING;
			case AIMING:
				return Status.MINING;
			case DONE:
				return Status.MINING;
			case NO_TOOL:
				blacklist(target, 2400);
				target = null;
				return Status.NO_TOOL;
			case LOW_TOOL:
				return Status.TOOL_LOW;
			case UNSAFE:
				blacklist(target, 6000);
				target = null;
				return Status.SEARCHING;
			case OBSTRUCTED: {
				BlockPos ob = BlockBreaker.obstruction;
				if (ob == null || ob.equals(target)) {
					blacklist(target, 1200);
					target = null;
					return Status.SEARCHING;
				}
				BlockBreaker.Result r2 = BlockBreaker.step(ob, reach, minDurability, useInventory, safe, lookSpeed);
				if (r2 == BlockBreaker.Result.UNSAFE || r2 == BlockBreaker.Result.NO_TOOL) {
					blacklist(target, 3000);
					target = null;
				} else if (r2 == BlockBreaker.Result.LOW_TOOL) {
					return Status.TOOL_LOW;
				}
				return Status.DIGGING;
			}
			case TOO_FAR:
			default:
				if (!walk) {
					blacklist(target, 600);
					target = null;
					return Status.SEARCHING;
				}
				if (navFailTicks > 0) {
					navFailTicks++;
					if (navFailTicks > 1200) navFailTicks = 0; // try normal walking again later
					return digToward(target);
				}
				if (!nav.busy()) nav.goNear(target, reach - 0.7);
				Navigator.State st = nav.tick();
				if (st == Navigator.State.FAILED) navFailTicks = 1;
				return Status.WALKING;
		}
	}

	private ItemEntity findDrop(ClientPlayerEntity p) {
		MinecraftClient mc = MinecraftClient.getInstance();
		List<ItemEntity> items = mc.world.getEntitiesByClass(ItemEntity.class, p.getBoundingBox().expand(7, 3, 7), e -> e.age > 6 && !e.isRemoved());
		ItemEntity best = null;
		double bd = Double.MAX_VALUE;
		for (ItemEntity e : items) {
			double d = p.squaredDistanceTo(e);
			if (d < bd) {
				bd = d;
				best = e;
			}
		}
		return best;
	}

	/** Tunnels (2 high) in the direction of {@code goal} when no walkable path exists. */
	public Status digToward(BlockPos goal) {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		BlockPos feet = p.getBlockPos();
		int dx = goal.getX() - feet.getX();
		int dz = goal.getZ() - feet.getZ();
		int dy = goal.getY() - feet.getY();
		Direction d;
		if (Math.abs(dx) >= Math.abs(dz) && dx != 0) d = dx > 0 ? Direction.EAST : Direction.WEST;
		else if (dz != 0) d = dz > 0 ? Direction.SOUTH : Direction.NORTH;
		else d = p.getHorizontalFacing();

		BlockPos ahead = feet.offset(d);
		BlockPos n;
		BlockPos[] clear;
		if (dy < -1) {
			n = ahead.down();
			clear = new BlockPos[] {ahead.up(), ahead, n};
		} else if (dy > 1) {
			n = ahead.up();
			clear = new BlockPos[] {feet.up(2), n.up(), n};
		} else {
			n = ahead;
			clear = new BlockPos[] {n.up(), n};
		}
		for (BlockPos c : clear) {
			if (Navigator.passable(c)) continue;
			BlockBreaker.Result r = BlockBreaker.step(c, reach, minDurability, useInventory, safe, lookSpeed);
			if (r == BlockBreaker.Result.UNSAFE || r == BlockBreaker.Result.NO_TOOL) {
				if (target != null) blacklist(target, 3000);
				target = null;
				navFailTicks = 0;
				return r == BlockBreaker.Result.NO_TOOL ? Status.NO_TOOL : Status.SEARCHING;
			}
			if (r == BlockBreaker.Result.LOW_TOOL) return Status.TOOL_LOW;
			return Status.DIGGING;
		}
		if (safe) {
			for (int k = 1; k <= 4; k++) {
				if (mc.world.getFluidState(n.down(k)).isIn(FluidTags.LAVA)) {
					if (target != null) blacklist(target, 6000);
					target = null;
					navFailTicks = 0;
					return Status.SEARCHING;
				}
				if (!Navigator.passable(n.down(k))) break;
			}
		}
		Vec3d c = Vec3d.ofBottomCenter(n);
		float[] rot = Util.rotationsTo(p.getEyePos(), new Vec3d(c.x, p.getEyeY(), c.z));
		HumanLook.smoothTo(rot[0], 10f, lookSpeed);
		Controls.forward(true);
		Controls.jump(n.getY() > feet.getY() && p.isOnGround());
		return Status.DIGGING;
	}
}
