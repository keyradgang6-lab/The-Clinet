package dev.nexus.agent;

import dev.nexus.util.Util;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;

/**
 * Incremental A* path finder + path follower. The search is spread over many ticks (never blocks the
 * game thread for long) and the follower walks the path with human-like smooth turning.
 */
public final class Navigator {
	public enum State { IDLE, SEARCHING, MOVING, ARRIVED, FAILED }

	private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
	private static final int MAX_EXPANSIONS = 9000;
	private static final int PER_TICK = 350;

	private static final class Node {
		final BlockPos pos;
		double g;
		double f;
		Node parent;
		boolean closed;

		Node(BlockPos pos) {
			this.pos = pos;
		}
	}

	private Predicate<BlockPos> goalTest;
	private Vec3d hint;
	private double hintReach;
	private PriorityQueue<Node> open;
	private final Map<Long, Node> seen = new HashMap<>();
	private Node bestNode;
	private int expansions;
	private List<BlockPos> path = new ArrayList<>();
	private int idx;
	private State state = State.IDLE;
	private int stuckTicks;
	private int replans;
	private int walkTicks;
	private Vec3d lastPos = Vec3d.ZERO;
	public float lookSpeed = 11f;
	public boolean allowSprint = true;

	public State state() {
		return state;
	}

	public boolean busy() {
		return state == State.SEARCHING || state == State.MOVING;
	}

	public void cancel() {
		state = State.IDLE;
		path = new ArrayList<>();
		goalTest = null;
		open = null;
		seen.clear();
	}

	/** Walk to a standing position next to / on the block. */
	public void goTo(BlockPos target) {
		start(p -> p.equals(target), Vec3d.ofCenter(target), 0);
	}

	/** Walk until the block centre is within {@code reach} of the eyes. */
	public void goNear(BlockPos target, double reach) {
		Vec3d c = Vec3d.ofCenter(target);
		start(p -> new Vec3d(p.getX() + 0.5, p.getY() + 1.62, p.getZ() + 0.5).squaredDistanceTo(c) <= reach * reach, c, reach);
	}

	public void goNearPoint(Vec3d point, double reach) {
		start(p -> new Vec3d(p.getX() + 0.5, p.getY() + 1.62, p.getZ() + 0.5).squaredDistanceTo(point) <= reach * reach, point, reach);
	}

	private void start(Predicate<BlockPos> goal, Vec3d hint, double reach) {
		this.goalTest = goal;
		this.hint = hint;
		this.hintReach = reach;
		this.replans = 0;
		beginSearch();
	}

	private void beginSearch() {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		seen.clear();
		open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
		Node s = new Node(p.getBlockPos());
		s.g = 0;
		s.f = h(s.pos);
		seen.put(s.pos.asLong(), s);
		open.add(s);
		bestNode = s;
		expansions = 0;
		path = new ArrayList<>();
		idx = 0;
		stuckTicks = 0;
		state = State.SEARCHING;
	}

	private double h(BlockPos p) {
		if (hint == null) return 0;
		double d = Math.sqrt(hint.squaredDistanceTo(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5));
		return Math.max(0, d - hintReach);
	}

	/** Advances search / movement for one tick. Controls are written to {@link Controls}. */
	public State tick() {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.world == null) return state;
		if (state == State.SEARCHING) search(mc.world);
		if (state == State.MOVING) follow(mc);
		return state;
	}

	// ------------------------------------------------------------------ search
	private void search(ClientWorld w) {
		int budget = PER_TICK;
		while (budget-- > 0 && !open.isEmpty()) {
			Node n = open.poll();
			if (n.closed) continue;
			n.closed = true;
			expansions++;
			if (goalTest.test(n.pos)) {
				finish(n);
				return;
			}
			if (h(n.pos) < h(bestNode.pos)) bestNode = n;
			expand(n);
			if (expansions >= MAX_EXPANSIONS) break;
		}
		if (open.isEmpty() || expansions >= MAX_EXPANSIONS) {
			// no complete path: walk to the most promising node and search again from there
			if (bestNode != null && !bestNode.pos.equals(MinecraftClient.getInstance().player.getBlockPos()) && replans < 5) {
				replans++;
				finish(bestNode);
				return;
			}
			state = State.FAILED;
		}
	}

	private void finish(Node end) {
		List<BlockPos> rev = new ArrayList<>();
		for (Node n = end; n != null; n = n.parent) rev.add(n.pos);
		Collections.reverse(rev);
		path = rev;
		idx = Math.min(1, path.size() - 1);
		state = path.size() <= 1 && goalTest.test(end.pos) ? State.ARRIVED : State.MOVING;
		stuckTicks = 0;
		walkTicks = 0;
	}

	private void add(Node from, BlockPos pos, double cost) {
		long key = pos.asLong();
		Node n = seen.get(key);
		double g = from.g + cost;
		if (n == null) {
			n = new Node(pos);
			seen.put(key, n);
		} else if (n.closed || n.g <= g) {
			return;
		}
		n.g = g;
		n.parent = from;
		n.f = g + h(pos) * 1.15;
		open.add(n);
	}

	private void expand(Node n) {
		BlockPos p = n.pos;
		for (Direction d : HORIZONTAL) {
			BlockPos f = p.offset(d);
			if (canStand(f)) {
				add(n, f, inWater(f) ? 2.2 : 1.0);
			} else if (!passable(f)) {
				// jump up one block
				BlockPos up = f.up();
				if (passable(p.up(2)) && canStand(up)) add(n, up, 2.4);
			} else if (passable(f.up())) {
				// walk off an edge: drop up to 3 blocks
				for (int k = 1; k <= 3; k++) {
					BlockPos lower = f.down(k);
					if (canStand(lower)) {
						add(n, lower, 1.4 + 0.5 * k);
						break;
					}
					if (!passable(lower)) break;
				}
			}
		}
	}

	// ------------------------------------------------------------- world model
	private static boolean loaded(ClientWorld w, BlockPos p) {
		return w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4);
	}

	public static boolean passable(BlockPos p) {
		ClientWorld w = MinecraftClient.getInstance().world;
		if (!loaded(w, p) || p.getY() < w.getBottomY() || p.getY() > w.getTopY()) return false;
		BlockState s = w.getBlockState(p);
		if (s.getFluidState().isIn(FluidTags.LAVA)) return false;
		Block b = s.getBlock();
		if (b == Blocks.COBWEB || b == Blocks.SWEET_BERRY_BUSH || b == Blocks.FIRE || b == Blocks.SOUL_FIRE
			|| b == Blocks.CACTUS || b == Blocks.WITHER_ROSE || b == Blocks.POWDER_SNOW || b == Blocks.MAGMA_BLOCK) return false;
		return s.getCollisionShape(w, p).isEmpty();
	}

	private static boolean inWater(BlockPos p) {
		return MinecraftClient.getInstance().world.getFluidState(p).isIn(FluidTags.WATER);
	}

	private static boolean floorSolid(BlockPos p) {
		ClientWorld w = MinecraftClient.getInstance().world;
		BlockState s = w.getBlockState(p);
		Block b = s.getBlock();
		if (b == Blocks.MAGMA_BLOCK || b == Blocks.CACTUS || b == Blocks.CAMPFIRE || b == Blocks.SOUL_CAMPFIRE) return false;
		return s.isSideSolidFullSquare(w, p, Direction.UP);
	}

	public static boolean canStand(BlockPos p) {
		if (!passable(p) || !passable(p.up())) return false;
		return floorSolid(p.down()) || inWater(p);
	}

	// --------------------------------------------------------------- following
	private void follow(MinecraftClient mc) {
		ClientPlayerEntity pl = mc.player;
		if (idx >= path.size()) {
			arrive();
			return;
		}
		// keep going while the goal is satisfied
		BlockPos feet = pl.getBlockPos();
		if (goalTest.test(feet) && idx >= path.size() - 1) {
			arrive();
			return;
		}
		// advance waypoints
		while (idx < path.size()) {
			BlockPos wp = path.get(idx);
			double dx = pl.getX() - (wp.getX() + 0.5), dz = pl.getZ() - (wp.getZ() + 0.5);
			boolean sameLevel = Math.abs(pl.getY() - wp.getY()) < 1.2;
			if (dx * dx + dz * dz < 0.16 && sameLevel) idx++;
			else break;
		}
		if (idx >= path.size()) {
			if (goalTest.test(pl.getBlockPos())) arrive();
			else beginSearch(); // partial path walked: continue searching from here
			return;
		}
		BlockPos wp = path.get(idx);
		if (!passable(wp) || !passable(wp.up())) {
			beginSearch();
			return;
		}

		Vec3d target = new Vec3d(wp.getX() + 0.5, pl.getEyeY(), wp.getZ() + 0.5);
		float[] rot = Util.rotationsTo(pl.getEyePos(), target);
		float yawDiff = Math.abs(MathHelper.wrapDegrees(rot[0] - pl.getYaw()));
		HumanLook.smoothTo(rot[0], 8f, lookSpeed);

		boolean forward = yawDiff < 38f;
		Controls.forward(forward);
		walkTicks = forward ? walkTicks + 1 : 0;
		boolean straight = yawDiff < 12f && idx + 2 < path.size();
		Controls.sprint(allowSprint && walkTicks > 12 && straight && pl.getHungerManager().getFoodLevel() > 6 && !pl.isTouchingWater());

		boolean needJump = wp.getY() > pl.getBlockY() || (pl.horizontalCollision && pl.isOnGround());
		if (pl.isTouchingWater()) needJump = wp.getY() >= pl.getBlockY() || pl.getY() < wp.getY() + 0.2;
		Controls.jump(needJump && (pl.isOnGround() || pl.isTouchingWater()));

		// stuck detection
		Vec3d now = pl.getPos();
		if (now.squaredDistanceTo(lastPos) < 0.0009 && forward) stuckTicks++;
		else stuckTicks = Math.max(0, stuckTicks - 2);
		lastPos = now;
		if (stuckTicks == 25) Controls.jump(true);
		if (stuckTicks > 55) {
			replans++;
			if (replans > 6) {
				state = State.FAILED;
				Controls.release();
			} else beginSearch();
		}
	}

	private void arrive() {
		state = State.ARRIVED;
		Controls.release();
	}

	public List<BlockPos> currentPath() {
		return path;
	}
}
