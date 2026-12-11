package dev.nexus.agent;

import dev.nexus.util.Util;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * Breaks blocks the way a player does: it must be within reach, the right tool is equipped
 * (never a nearly broken one), the camera smoothly turns to the block and mining only starts once the
 * crosshair really is on the block.
 */
public final class BlockBreaker {
	public enum Result { BREAKING, DONE, TOO_FAR, NO_TOOL, LOW_TOOL, OBSTRUCTED, AIMING, UNSAFE }

	/** Block that blocks the line of sight to the requested block (valid after OBSTRUCTED). */
	public static BlockPos obstruction;

	private static long controlTick = -100;
	private static BlockPos current;
	private static Vec3d aim;
	private static BlockPos aimFor;

	private BlockBreaker() {
	}

	/** Used by the MinecraftClient mixin: while true vanilla must not cancel our breaking progress. */
	public static boolean isControlling() {
		MinecraftClient mc = MinecraftClient.getInstance();
		return mc.world != null && mc.world.getTime() - controlTick <= 2;
	}

	public static void stop() {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (current != null && mc.interactionManager != null) mc.interactionManager.cancelBlockBreaking();
		current = null;
		controlTick = -100;
		aim = null;
		aimFor = null;
	}

	public static boolean inReach(BlockPos pos, double reach) {
		Vec3d eye = Util.eye();
		double x = clamp(eye.x, pos.getX(), pos.getX() + 1);
		double y = clamp(eye.y, pos.getY(), pos.getY() + 1);
		double z = clamp(eye.z, pos.getZ(), pos.getZ() + 1);
		return eye.squaredDistanceTo(x, y, z) <= reach * reach;
	}

	private static double clamp(double v, double lo, double hi) {
		return Math.max(lo, Math.min(hi, v));
	}

	public static boolean dangerous(BlockPos pos) {
		MinecraftClient mc = MinecraftClient.getInstance();
		for (Direction d : Direction.values()) {
			if (mc.world.getFluidState(pos.offset(d)).isIn(FluidTags.LAVA)) return true;
		}
		BlockPos feet = mc.player.getBlockPos();
		if (pos.equals(feet.down())) {
			for (int i = 1; i <= 4; i++) {
				BlockState below = mc.world.getBlockState(pos.down(i));
				if (mc.world.getFluidState(pos.down(i)).isIn(FluidTags.LAVA)) return true;
				if (!below.getCollisionShape(mc.world, pos.down(i)).isEmpty()) return false;
			}
			return true; // would drop more than 4 blocks
		}
		return false;
	}

	/**
	 * Performs one tick of breaking work on {@code pos}.
	 *
	 * @param minDurability tools below this fraction (0..1) of durability are not used
	 */
	public static Result step(BlockPos pos, double reach, double minDurability, boolean useInventory, boolean safe, float lookSpeed) {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		BlockState state = mc.world.getBlockState(pos);
		if (state.isAir() || !state.getFluidState().isEmpty() && state.getCollisionShape(mc.world, pos).isEmpty()) {
			if (pos.equals(current)) current = null;
			return Result.DONE;
		}
		if (state.getHardness(mc.world, pos) < 0) return Result.UNSAFE;
		if (!inReach(pos, reach)) return Result.TOO_FAR;
		if (safe && dangerous(pos)) return Result.UNSAFE;

		ToolUtil.Choice choice = ToolUtil.choose(state, minDurability, useInventory);
		if (choice.pick() == ToolUtil.Pick.NO_TOOL) return Result.NO_TOOL;
		if (choice.pick() == ToolUtil.Pick.LOW) return Result.LOW_TOOL;
		ToolUtil.equip(choice);

		// ---- find a visible point on the block
		if (!pos.equals(aimFor) || aim == null || !visible(pos, aim)) {
			aim = findAim(pos);
			aimFor = pos;
		}
		if (aim == null) {
			BlockHitResult hit = mc.world.raycast(new RaycastContext(Util.eye(), Vec3d.ofCenter(pos), RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
			obstruction = hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : null;
			return Result.OBSTRUCTED;
		}

		// ---- smoothly look at it; only mine once we really look at the block
		boolean aligned = HumanLook.lookAt(aim, lookSpeed);
		HitResult hr = p.raycast(reach + 0.5, 0f, false);
		if (!aligned || !(hr instanceof BlockHitResult bhr) || !bhr.getBlockPos().equals(pos)) {
			return Result.AIMING;
		}

		controlTick = mc.world.getTime();
		current = pos;
		Direction side = bhr.getSide();
		if (mc.interactionManager.updateBlockBreakingProgress(pos, side)) {
			mc.particleManager.addBlockBreakingParticles(pos, side);
		}
		p.swingHand(Hand.MAIN_HAND);
		return Result.BREAKING;
	}

	private static boolean visible(BlockPos pos, Vec3d point) {
		MinecraftClient mc = MinecraftClient.getInstance();
		BlockHitResult hit = mc.world.raycast(new RaycastContext(Util.eye(), point, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player));
		return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
	}

	private static Vec3d findAim(BlockPos pos) {
		Vec3d c = Vec3d.ofCenter(pos);
		Vec3d eye = Util.eye();
		if (visible(pos, c)) return c;
		Vec3d best = null;
		double bestD = Double.MAX_VALUE;
		for (Direction d : Direction.values()) {
			Vec3d pt = c.add(d.getOffsetX() * 0.45, d.getOffsetY() * 0.45, d.getOffsetZ() * 0.45);
			if (visible(pos, pt)) {
				double dist = eye.squaredDistanceTo(pt);
				if (dist < bestD) {
					bestD = dist;
					best = pt;
				}
			}
		}
		return best;
	}
}
